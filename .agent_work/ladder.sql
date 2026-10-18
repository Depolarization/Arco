-- ============================================================================
-- Arco · 端外天梯云侧（ladder）：新表 + RLS + 3 个 RPC + 自带测试
-- ----------------------------------------------------------------------------
-- 环境   ：Supabase 项目 auvlvmmvelfdovwbhlvv（PG）
-- 设计权威：ARCO-跨窗口同步与端外天梯-设计方案-2026-10-18.md §2.1（云侧）、§2.5（上榜开关）
-- 用途   ：① 存每玩家每赛季的段位分数（客户端自算上报）
--          ② 上榜开关 visible（§2.5：关 = 主动下榜，可见性专线，与分数上报解耦）
--          ③ 读榜（含 keyset 分页 + 服务端 limit 钳制）
--
-- 🔴 执行纪律
--   · 本文件由 L1-CLOUD 子代理编写，**未经任何线上执行**；正式应用必须
--     由主代理审阅后，在**单事务**内执行。
--   · §1–§3（DDL 部分）= 可提交的正片；§4（自测段）内含写入与末尾 ROLLBACK，
--     **只用于试跑，不得随正片一起提交**。试跑法：整文件单事务执行，末尾
--     ROLLBACK 生效 ⇒ 零污染。
--   · 🔴 本文件不含任何密钥（无 service_role key、无 anon key、无 JWT）。
--     anon key / SUPABASE_URL 是 App 内公开常量，只读校验可用，**不得**用于写操作。
--   · 执行角色应为「将成为 arco_ladder_scores 表属主的角色」：属主默认绕过 RLS，
--     否则 §4 自测段的自测数据插入会被 RLS 拒（42501）。
--
-- 幂等   ：可重复执行。
--         · 表 / 索引 / 函数：IF NOT EXISTS / CREATE OR REPLACE
--         · RLS 策略：PG 各版本**都没有** CREATE POLICY IF NOT EXISTS
--           ⇒ 用 DO 块 + pg_policies 存在性判断（见 §2.2），全文无裸 CREATE POLICY
--         · 回滚语句一律 IF EXISTS
--         重复执行不会报错、不会重复建对象、不会改动既有分数。
--
-- 与 .agent_work/p0-hardening.sql 的关系
--   · 沿用其纪律：头部注释 + 幂等 + 尾部回滚段 + DO 块 RAISE EXCEPTION 自带测试
--     （断言失败即整事务回滚 = 零污染）+ 「先 REVOKE ... FROM PUBLIC，再从具体角色撤/授」
--   · **不重复实现** p0-hardening 已上线的三档闸（arco_guard_stmt 触发器）：
--     那套闸按 cloud_uid 列计数，而本表按设计**没有 cloud_uid 列**（§2.1 原文），
--     归属只能靠 arco_accounts 反查 ⇒ 配额内联在 RPC 内做（见 §3.1 注释）。
--   · 若某个执行控制台对裸 DDL 报 InternalError，照 p0-hardening.sql §8 的
--     $w$/$s$ 双 dollar-tag 包装模板逐条包起来（本文件面向 Supabase SQL 编辑器，
--     一般不需要）。
--
-- 回滚   ：见文件末尾「§5 回滚段」。
--
-- 变更记录
--   · 2026-10-18（p_include_uid）：方案 §2.1「我的排名」要求同一 RPC 带上调用者自己的行，
--     省一次额外往返 ⇒ `arco_ladder_ranking` 加第 5 参 `p_include_uid text DEFAULT NULL`
--     （页外可见行追加到结果尾部、不改排序、不受 limit 约束；已在页内不重复；下榜行不追加）。
--     连带改动：§3 的 ranking 授权签名（4 参→5 参，漏改会留下无授权函数）、§4.7b 自测、§5b 回滚签名。
--     **§1 / §2 / §3.1 / §3.2 一行未动。**
-- ============================================================================


-- ============================================================================
-- §1 表 + 索引（§2.1 L85-97 原文）
--   · game_uid 是玩家对外标识（与 arco_public_games 已暴露的同源，不新增泄露面）
--   · visible = 上榜开关（§2.5）
--   · score  0..1000000 由 CHECK 兜住（客户端自报，不信）
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.arco_ladder_scores (
  game_uid    text        NOT NULL,
  season_key  text        NOT NULL,
  score       bigint      NOT NULL CHECK (score >= 0 AND score <= 1000000),
  visible     boolean     NOT NULL DEFAULT true,
  updated_at  timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT arco_ladder_scores_pkey PRIMARY KEY (game_uid, season_key)
);

-- 部分索引：下榜行不进榜，也不占索引（§2.1 L93-96）
CREATE INDEX IF NOT EXISTS arco_ladder_scores_season_score_idx
  ON public.arco_ladder_scores (season_key, score DESC, game_uid)
  WHERE visible;


-- ============================================================================
-- §2 RLS + 权限
--
-- §2.1 的写入路径设计（with check (cloud_uid = sub) / updated_at 单调策略）
-- 在本文件**收敛为 3 个 SECURITY DEFINER RPC**（§3），因此：
--   · 表上**不建任何 insert/update/delete 策略** ⇒ 直写在 RLS 层即默认拒绝
--   · 再对 anon / authenticated **回收 INSERT/UPDATE/DELETE/TRUNCATE 特权**
--     ⇒ 直写在权限层再被拒一次（双重阻断，客户端的 PostgREST upsert 彻底不可用）
--   · 表上没有 cloud_uid 列也无妨：唯一写入口是 RPC，RPC 内用
--     arco_accounts(cloud_uid → game_uid) 反查归属，**客户端无法冒名写他人行**。
-- ============================================================================

ALTER TABLE public.arco_ladder_scores ENABLE ROW LEVEL SECURITY;

-- ---- §2.1 公榜可读：anon + authenticated 全体可读（§2.1 L101-103） ----
DO $pol$ BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_policies
     WHERE schemaname = 'public' AND tablename = 'arco_ladder_scores'
       AND policyname = 'arco_ladder_scores_read'
  ) THEN
    EXECUTE 'CREATE POLICY arco_ladder_scores_read ON public.arco_ladder_scores
             FOR SELECT TO anon, authenticated USING (true)';
  END IF;
END $pol$;

-- ---- §2.2 权限（revoke 纪律：先 from public，再从具体角色） ----
-- 先撤 PUBLIC：新建表的默认 ACL 不含表级特权，这一步是纪律性防御
-- （幂等、可重复），同时也保证下面的 GRANT 是「唯一来源」。
REVOKE ALL ON public.arco_ladder_scores FROM PUBLIC;

-- 再从具体角色撤掉一切写路（TRUNCATE 一并撤：它是绕过 RLS 的写操作）。
REVOKE INSERT, UPDATE, DELETE, TRUNCATE
  ON public.arco_ladder_scores FROM anon, authenticated;

-- 公榜读：只给 SELECT。service_role 默认带 BYPASSRLS，不需要也不该在这里授。
GRANT SELECT ON public.arco_ladder_scores TO anon, authenticated;


-- ============================================================================
-- §3 三个 RPC（全部 SECURITY DEFINER + set search_path = public, pg_temp，
--     照 ARCO-热度采样与详情页-方案报告-2026-10-15.md L107-131 的 arco_sample_heat 范式）
--
--   arco_submit_ladder_score   : 上报本人分数（唯一写入口）
--   arco_set_ladder_visibility : 上榜开关（§2.5，可见性专线，不受同步门控）
--   arco_ladder_ranking        : 读榜（强制分页 + 服务端 limit 钳制）
--
-- 客户端调用形态（CloudBaseGateway 既有链路）：
--   POST {SUPABASE_URL}/rest/v1/rpc/arco_submit_ladder_score
--   🔴 void RPC 成功 = **HTTP 204**（也有 200）——判据必须 200|204 都收
--      （2026-10-18 热度 workflow 踩过「只认 200」的坑）。
--
-- ⚠️ 若将来要撤销本文件的 RPC 权限，同样先 FROM PUBLIC 再 FROM 具体角色：
--      REVOKE EXECUTE ON FUNCTION ... FROM PUBLIC;
--      REVOKE EXECUTE ON FUNCTION ... FROM anon, authenticated;
-- ============================================================================

-- ----------------------------------------------------------------------------
-- §3.1 上报
--   🔴 game_uid **不接受客户端入参**：从 arco_accounts(cloud_uid → game_uid) 反查。
--      查不到 ⇒ 拒（未同步过的账号不许上榜，杜绝冒名写他人行）。
--
--   🔴 **归属闸的真实语义（2026-10-18 用户质疑后核实，务必按此理解）**
--      反查对象是 `arco_accounts`，**不是 `arco_matches`**：本函数**不校验该玩家是否已有战绩**。
--      但客户端侧 `CloudBaseGateway.uploadNew()` 里 `arco_accounts` 与 `arco_matches`
--      是**同一个方法、同一个成功单元**（account 行甚至排在 matches 之后写），
--      上行失败就整批不成功、下一轮重试会重写两条 ⇒ 实际不存在「账号已落库、战绩没落库」的中间态。
--      所以「数据没到云端也能上榜」只在**极端竞态**下才可能（accounts 写成功那一瞬、matches
--      批次失败）：此时会短暂出现一条「有分数、无战绩」的榜行，下一轮同步成功后自动被覆盖为正确值
--      （本函数是幂等 upsert）⇒ **可自愈，不需额外校验**。
--      ⇒ 结论：用户说的「数据没抵达云端那也没办法上榜啊」在**结果上成立**，
--        因为归属反查已经把「完全没同步过的账号」挡在门外；差别只在**时序**，
--        而这个时序差是自愈的。
--
--   配额（§2.1 L106）内联在此，**不做触发器**——表无 cloud_uid 列，
--      语句级触发器拿不到归属；且写路径已收敛到本函数，触发器是重复闸。
--   updated_at 单调：ON CONFLICT ... DO UPDATE ... WHERE updated_at <= now()
--      （now() 是事务时间戳，天然不早于旧值；旧值来自未来时钟时拒更新 = 防回刷）
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.arco_submit_ladder_score(p_season text, p_score bigint)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_sub     text;
  v_uid     text;
  v_nseason bigint;
  v_max     bigint;
  v_have    bigint;
  v_total   bigint;
BEGIN
  -- claims 判据：工程惯例用 current_setting('request.jwt.claims')（不是 auth.uid()，
  -- 后者返回 uuid，与 text 型的 cloud_uid 不符）。非 PostgREST 上下文 / 空 sub 一律拒。
  v_sub := current_setting('request.jwt.claims', true)::json->>'sub';
  IF v_sub IS NULL OR v_sub = '' THEN
    RAISE EXCEPTION 'ladder: no jwt claims' USING ERRCODE = 'insufficient_privilege';
  END IF;

  IF p_season IS NULL OR length(p_season) = 0 OR length(p_season) > 64 THEN
    RAISE EXCEPTION 'ladder: bad season key (len %, must be 1..64)',
      length(coalesce(p_season, '')) USING ERRCODE = 'check_violation';
  END IF;

  IF p_score IS NULL OR p_score < 0 OR p_score > 1000000 THEN
    RAISE EXCEPTION 'ladder: score out of range: % (must be 0..1000000)',
      p_score USING ERRCODE = 'check_violation';
  END IF;

  -- 归属反查（防冒名）：cloud_uid 形如 u261958214，game_uid 形如 261958214
  SELECT a.game_uid INTO v_uid
    FROM public.arco_accounts a
   WHERE a.cloud_uid = v_sub
   LIMIT 1;
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'ladder: no account mapping, sync first' USING ERRCODE = 'insufficient_privilege';
  END IF;

  -- 配额 A：本人行数 ≤ 赛季数 + 4 冗余（§2.1 L106）
  --   仅在「这是新的一行」时才计（upsert 老行不占额度）。
  IF NOT EXISTS (
    SELECT 1 FROM public.arco_ladder_scores s
     WHERE s.game_uid = v_uid AND s.season_key = p_season
  ) THEN
    SELECT count(*) INTO v_nseason FROM public.arco_seasons;
    v_max := v_nseason + 4;
    SELECT count(*) INTO v_have FROM public.arco_ladder_scores s WHERE s.game_uid = v_uid;
    IF v_have + 1 > v_max THEN
      RAISE EXCEPTION 'ladder: quota exceeded: % rows for this game (max %, = seasons % + 4)',
        v_have + 1, v_max, v_nseason USING ERRCODE = 'check_violation';
    END IF;

    -- 配额 B：单表总行数 ≤ 2,000,000（§2.1 L106）
    SELECT count(*) INTO v_total FROM public.arco_ladder_scores;
    IF v_total + 1 > 2000000 THEN
      RAISE EXCEPTION 'ladder: table hard cap exceeded: % rows (max 2000000)',
        v_total + 1 USING ERRCODE = 'check_violation';
    END IF;
  END IF;

  INSERT INTO public.arco_ladder_scores AS s (game_uid, season_key, score, updated_at)
  VALUES (v_uid, p_season, p_score, now())
  ON CONFLICT (game_uid, season_key) DO UPDATE
     SET score      = EXCLUDED.score,
         updated_at = now()
   WHERE s.updated_at <= now();
  -- visible **不动**：上报只改分数，上榜/下榜只走 arco_set_ladder_visibility（§2.5）
END $$;

-- ----------------------------------------------------------------------------
-- §3.2 上榜开关（§2.5）
--   一键改写本人**全部**行的 visible；与分数上报同表不同路，随时可调。
--   🔴 2026-10-18 主代理复审修正：**不碰 updated_at**——它是「分数最后更新时间」，
--      开关行为不该让榜单上的时间戳看起来刚刷新过（只改 visible）。
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.arco_set_ladder_visibility(p_visible boolean)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_sub text;
  v_uid text;
BEGIN
  v_sub := current_setting('request.jwt.claims', true)::json->>'sub';
  IF v_sub IS NULL OR v_sub = '' THEN
    RAISE EXCEPTION 'ladder: no jwt claims' USING ERRCODE = 'insufficient_privilege';
  END IF;
  IF p_visible IS NULL THEN
    RAISE EXCEPTION 'ladder: p_visible must not be null' USING ERRCODE = 'check_violation';
  END IF;

  SELECT a.game_uid INTO v_uid
    FROM public.arco_accounts a
   WHERE a.cloud_uid = v_sub
   LIMIT 1;
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'ladder: no account mapping, sync first' USING ERRCODE = 'insufficient_privilege';
  END IF;

  UPDATE public.arco_ladder_scores s
     SET visible = p_visible
   WHERE s.game_uid = v_uid;
END $$;

-- ----------------------------------------------------------------------------
-- §3.3 读榜（§2.1 L119-127）
--   · 只返回 visible 行（下榜即不出现在榜上）
--   · p_limit 服务端钳 [1,100]，客户端传什么都没用
--   · keyset 分页：(score, game_uid) < (p_before_score, p_before_uid)
--     —— score DESC / game_uid ASC 是全序，分页游标无歧义、无重复、无漏行
--   · p_before_uid 为 NULL 时按 '' 处理（否则行比较得 NULL → 误返空页）
--   · p_include_uid（2026-10-18 新增，方案 §2.1「我的排名」）：非空时若该 uid 的可见行
--     **不在本页**则追加到结果尾部——不改排序、不受 p_limit 约束（追加行不占 limit 额度），
--     省掉 UI 第二次往返。已在页内则不重复追加；visible=false 一律不追加。
-- ----------------------------------------------------------------------------
-- 🔴 2026-10-18 主代理修正（应用前）：本函数签名 4 参 → 5 参（加 p_include_uid）。
--    `CREATE OR REPLACE` **不会**替换旧签名的函数，只会新增一个 5 参重载，旧 4 参函数残留在库里
--    ⇒ PostgREST 按参数名解析 RPC 时，省略 p_include_uid 的请求会同时匹配两个候选 ⇒ 可能报
--    「Could not choose the best candidate function」。**必须先 DROP 旧签名**（同事务内，避免窗口期缺函数）。
DROP FUNCTION IF EXISTS public.arco_ladder_ranking(text, int, bigint, text);

CREATE OR REPLACE FUNCTION public.arco_ladder_ranking(
  p_season       text,
  p_limit        int      DEFAULT 100,
  p_before_score bigint  DEFAULT NULL,
  p_before_uid   text    DEFAULT NULL,
  p_include_uid  text    DEFAULT NULL
)
RETURNS TABLE (game_uid text, score bigint, updated_at timestamptz)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
  WITH rank_page AS (
    SELECT s.game_uid, s.score, s.updated_at
      FROM public.arco_ladder_scores s
     WHERE s.season_key = p_season
       AND s.visible
       AND (p_before_score IS NULL
            OR (s.score, s.game_uid) < (p_before_score, coalesce(p_before_uid, '')))
     ORDER BY s.score DESC, s.game_uid ASC
     LIMIT least(greatest(coalesce(p_limit, 100), 1), 100)
  )
  SELECT p.game_uid, p.score, p.updated_at
    FROM rank_page p
  UNION ALL
  -- 追加段：仅 p_include_uid 非空、visible、且不在本页时命中一行；p_include_uid 为 NULL 时
  -- `game_uid = NULL` 恒不真 ⇒ 天然退化成纯分页（旧调用方零改动）。
  SELECT e.game_uid, e.score, e.updated_at
    FROM public.arco_ladder_scores e
   WHERE e.season_key = p_season
     AND e.visible
     AND e.game_uid = p_include_uid
     AND NOT EXISTS (SELECT 1 FROM rank_page q WHERE q.game_uid = e.game_uid);
$$;

-- ---- RPC 权限：先 REVOKE FROM PUBLIC，再 GRANT 具体角色（照 p0-hardening 纪律） ----
-- 🔴 2026-10-18：ranking 加了 p_include_uid ⇒ 签名变 5 参，下面四处签名必须同步改，
--    否则 CREATE OR REPLACE 会换出一条**无授权**的新函数（同名旧签名仍在，直接死）。
REVOKE EXECUTE ON FUNCTION public.arco_submit_ladder_score(text, bigint)   FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_set_ladder_visibility(boolean)     FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_ladder_ranking(text, int, bigint, text, text) FROM PUBLIC;

-- 写路只给登录用户（RPC 内仍要过 claims + arco_accounts 映射双判据）
GRANT EXECUTE ON FUNCTION public.arco_submit_ladder_score(text, bigint) TO authenticated;
GRANT EXECUTE ON FUNCTION public.arco_set_ladder_visibility(boolean)     TO authenticated;

-- 读榜：anon（未登录也能看公榜）+ authenticated + service_role（运维/排障）
GRANT EXECUTE ON FUNCTION public.arco_ladder_ranking(text, int, bigint, text, text)
  TO anon, authenticated, service_role;


-- ============================================================================
-- §4 自测段（DO 块；断言失败即 RAISE EXCEPTION ⇒ 整事务回滚 = 零污染）
--
--   🔴 本段会写数据（A 的分数 + 5 行造数）并在末尾 **ROLLBACK**：
--      试跑法 = 整文件单事务执行到底 ⇒ 净零。正式应用**只取 §1–§3**。
--
--   判读：DO 块只输出 NOTICE（LADDER-PASS-xx）；只要出现 LADDER-FAIL-xx 就是没生效，
--         **不要继续**。
-- ============================================================================

DO $t$
DECLARE
  v_a        text;              -- A：有映射的真实 cloud_uid
  v_gu_a     text;              -- A 在 arco_accounts 里对应的 game_uid
  v_b        text := '__ladder_nomap_b__';   -- B：故意无映射
  v_season   text;
  v_nseason  bigint := 0;
  v_n        bigint := 0;
  v_i        int;
  v_max      bigint;
  v_need     bigint;
  v_prev     timestamptz;
  v_t0       timestamptz;
  v_rows_a   bigint := 0;
  v_rows_a2  bigint := 0;
  v_score1   bigint := 0;
  v_ok       boolean := false;
  v_msg      text;
  v_last_uid text := '';
  v_last_sc  bigint := 0;
  v_first_uid text := '';
  v_first_sc  bigint := 0;
  PGSEASON   constant text := '__ladder_pgtest__';
BEGIN
  ---------------------------------------------------------------------------
  -- 4.0 取真实账号做 A（有映射），B 固定为无映射
  ---------------------------------------------------------------------------
  SELECT a.cloud_uid, a.game_uid INTO v_a, v_gu_a
    FROM public.arco_accounts a
   WHERE a.cloud_uid IS NOT NULL AND a.game_uid IS NOT NULL
   ORDER BY a.cloud_uid
   LIMIT 1;
  IF v_a IS NULL THEN
    RAISE EXCEPTION 'LADDER-FAIL-00: arco_accounts 里没有可用映射（cloud_uid/game_uid 均非空），无法做「有映射 / 无映射」对照测试';
  END IF;
  PERFORM set_config('request.jwt.claims',
                     json_build_object('sub', v_a)::text, true);
  SELECT count(*) INTO v_nseason FROM public.arco_seasons;
  SELECT coalesce(max(s.season_key), '__ladder_noseason__')
    INTO v_season FROM public.arco_seasons s;

  ---------------------------------------------------------------------------
  -- 4.1 A 上报 ⇒ 落库行 game_uid **严格等于**映射值（RPC 无 game_uid 入参，无从冒名）
  ---------------------------------------------------------------------------
  PERFORM public.arco_submit_ladder_score(v_season, 1000);
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_scores s
   WHERE s.game_uid = v_gu_a AND s.season_key = v_season
     AND s.score = 1000 AND s.visible;
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-01: A 上报后命中行数 %（期望 1；映射值 game_uid=% / season=%）',
      v_n, v_gu_a, v_season;
  END IF;
  RAISE NOTICE 'LADDER-PASS-01: A 上报成功且 game_uid 与 arco_accounts 映射一致（% ← %）', v_gu_a, v_a;

  ---------------------------------------------------------------------------
  -- 4.2 updated_at 单调不减（RPC 路径；直写已被回收，无法以更早时钟插桩）
  ---------------------------------------------------------------------------
  SELECT s.updated_at INTO v_prev
    FROM public.arco_ladder_scores s
   WHERE s.game_uid = v_gu_a AND s.season_key = v_season;
  PERFORM public.arco_submit_ladder_score(v_season, 2000);
  SELECT s.updated_at, s.score INTO v_t0, v_score1
    FROM public.arco_ladder_scores s
   WHERE s.game_uid = v_gu_a AND s.season_key = v_season;
  IF v_score1 <> 2000 THEN
    RAISE EXCEPTION 'LADDER-FAIL-02a: 二次上报未覆盖分数（实际 %，期望 2000）', v_score1;
  END IF;
  IF v_t0 < v_prev THEN
    RAISE EXCEPTION 'LADDER-FAIL-02b: updated_at 回退了（首次 %，二次 %）', v_prev, v_t0;
  END IF;
  RAISE NOTICE 'LADDER-PASS-02: updated_at 单调不减 + upsert 覆盖成功（% → %，score=2000）', v_prev, v_t0;

  ---------------------------------------------------------------------------
  -- 4.3 B（无映射）上报必须被拒 —— 防冒名的核心闸
  ---------------------------------------------------------------------------
  PERFORM set_config('request.jwt.claims',
                     json_build_object('sub', v_b)::text, true);
  BEGIN
    PERFORM public.arco_submit_ladder_score(v_season, 9999);
    RAISE EXCEPTION 'LADDER-FAIL-03: 无映射的 B 上报竟然成功（冒名防线失效）';
  EXCEPTION WHEN insufficient_privilege THEN
    RAISE NOTICE 'LADDER-PASS-03: 无映射 B 被拒 -> %', SQLERRM;
  END;
  PERFORM set_config('request.jwt.claims',
                     json_build_object('sub', v_a)::text, true);

  ---------------------------------------------------------------------------
  -- 4.4 claims 为空（非 PostgREST 上下文）必须被拒
  ---------------------------------------------------------------------------
  PERFORM set_config('request.jwt.claims', '{"sub":""}', true);
  BEGIN
    PERFORM public.arco_submit_ladder_score(v_season, 8888);
    RAISE EXCEPTION 'LADDER-FAIL-04: 空 claims 上报竟然成功';
  EXCEPTION WHEN insufficient_privilege THEN
    RAISE NOTICE 'LADDER-PASS-04: 空 claims 被拒 -> %', SQLERRM;
  END;
  PERFORM set_config('request.jwt.claims',
                     json_build_object('sub', v_a)::text, true);

  ---------------------------------------------------------------------------
  -- 4.5 直写路径必须被拒（RLS 无策略 + 特权回收，双重阻断）
  --     需当前角色是 authenticated 的成员才能 SET ROLE；否则跳过并在 NOTICE 里说明。
  ---------------------------------------------------------------------------
  IF NOT pg_has_role(current_user, 'authenticated', 'MEMBER') THEN
    RAISE NOTICE 'LADDER-SKIP-05: current_user=% 不是 authenticated 的成员，跳过「角色模拟直写」测试（4.8 的 has_table_privilege 断言仍会执行）', current_user;
  ELSE
    BEGIN
      SET LOCAL ROLE authenticated;
      INSERT INTO public.arco_ladder_scores (game_uid, season_key, score)
      VALUES ('__ladder_direct__', v_season, 1);
      RAISE EXCEPTION 'LADDER-FAIL-05a: 直写 INSERT 竟然被接受';
    EXCEPTION WHEN OTHERS THEN
      GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
      IF SQLSTATE <> '42501' THEN
        RAISE EXCEPTION 'LADDER-FAIL-05a: 直写 INSERT 失败原因不是权限不足（SQLSTATE=%），实际: %', SQLSTATE, v_msg;
      END IF;
      RAISE NOTICE 'LADDER-PASS-05a: 直写 INSERT 被拒（42501）';
    END;
    BEGIN
      SET LOCAL ROLE authenticated;
      UPDATE public.arco_ladder_scores SET score = 1 WHERE game_uid = v_gu_a;
      RAISE EXCEPTION 'LADDER-FAIL-05b: 直写 UPDATE 竟然被接受';
    EXCEPTION WHEN OTHERS THEN
      GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
      IF SQLSTATE <> '42501' THEN
        RAISE EXCEPTION 'LADDER-FAIL-05b: 直写 UPDATE 失败原因不是权限不足（SQLSTATE=%），实际: %', SQLSTATE, v_msg;
      END IF;
      RAISE NOTICE 'LADDER-PASS-05b: 直写 UPDATE 被拒（42501）';
    END;
    BEGIN
      SET LOCAL ROLE authenticated;
      DELETE FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
      RAISE EXCEPTION 'LADDER-FAIL-05c: 直写 DELETE 竟然被接受';
    EXCEPTION WHEN OTHERS THEN
      GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
      IF SQLSTATE <> '42501' THEN
        RAISE EXCEPTION 'LADDER-FAIL-05c: 直写 DELETE 失败原因不是权限不足（SQLSTATE=%），实际: %', SQLSTATE, v_msg;
      END IF;
      RAISE NOTICE 'LADDER-PASS-05c: 直写 DELETE 被拒（42501）';
    END;
  END IF;
  RESET ROLE;

  ---------------------------------------------------------------------------
  -- 4.6 特权断言：写路对 anon/authenticated 关闭，读路对两者开放
  ---------------------------------------------------------------------------
  IF has_table_privilege('authenticated', 'public.arco_ladder_scores', 'INSERT')
     OR has_table_privilege('anon', 'public.arco_ladder_scores', 'INSERT') THEN
    RAISE EXCEPTION 'LADDER-FAIL-06: authenticated/anon 仍持有 INSERT 特权';
  END IF;
  IF has_table_privilege('authenticated', 'public.arco_ladder_scores', 'UPDATE')
     OR has_table_privilege('anon', 'public.arco_ladder_scores', 'UPDATE') THEN
    RAISE EXCEPTION 'LADDER-FAIL-06: authenticated/anon 仍持有 UPDATE 特权';
  END IF;
  IF has_table_privilege('authenticated', 'public.arco_ladder_scores', 'DELETE')
     OR has_table_privilege('anon', 'public.arco_ladder_scores', 'DELETE') THEN
    RAISE EXCEPTION 'LADDER-FAIL-06: authenticated/anon 仍持有 DELETE 特权';
  END IF;
  IF NOT has_table_privilege('authenticated', 'public.arco_ladder_scores', 'SELECT')
     OR NOT has_table_privilege('anon', 'public.arco_ladder_scores', 'SELECT') THEN
    RAISE EXCEPTION 'LADDER-FAIL-06: 公榜读权限缺失（authenticated/anon 应可 SELECT）';
  END IF;
  RAISE NOTICE 'LADDER-PASS-06: 特权矩阵正确（读=anon+auth，写=全关）';

  ---------------------------------------------------------------------------
  -- 4.7 limit 钳制 + keyset 分页连续性（5 行造数，赛季 __ladder_pgtest__）
  --     造数由本事务的属主身份直插（不走 RPC、不经 RPC 校验），仅存在于本事务内。
  ---------------------------------------------------------------------------
  INSERT INTO public.arco_ladder_scores (game_uid, season_key, score, visible) VALUES
    ('pgtest-1', PGSEASON, 500, true),
    ('pgtest-2', PGSEASON, 400, true),
    ('pgtest-3', PGSEASON, 300, true),
    ('pgtest-4', PGSEASON, 200, true),
    ('pgtest-5', PGSEASON, 100, true),
    ('pgtest-6', PGSEASON, 999, false);   -- 下榜行：不进榜、不参与分页

  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, 9999);
  IF v_n <> 5 THEN
    RAISE EXCEPTION 'LADDER-FAIL-07a: limit=9999 返回 % 行（期望 5：5 行可见 + 钳到 ≤100）', v_n;
  END IF;
  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, 0);
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-07b: limit=0 返回 % 行（期望 1，钳到下限 1）', v_n;
  END IF;
  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, -7);
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-07c: limit=-7 返回 % 行（期望 1，钳到下限 1）', v_n;
  END IF;
  RAISE NOTICE 'LADDER-PASS-07: limit 钳制正确（9999→5 行 / 0→1 / -7→1；下榜行已排除）';

  -- 第 1 页（2 行）末行 = (400, pgtest-2)
  --   🔴 SELECT INTO 只取结果集第一行 ⇒ 先在页内按榜序的逆序（score ASC, game_uid DESC）取 1 行
  SELECT s.game_uid, s.score INTO v_last_uid, v_last_sc
    FROM public.arco_ladder_ranking(PGSEASON, 2) s
   ORDER BY s.score ASC, s.game_uid DESC
   LIMIT 1;
  IF v_last_uid <> 'pgtest-2' OR v_last_sc <> 400 THEN
    RAISE EXCEPTION 'LADDER-FAIL-07d: 第 1 页末行 = (%, %)，期望 (pgtest-2, 400)', v_last_uid, v_last_sc;
  END IF;
  -- 第 2 页：从 (400, pgtest-2) 之后取，首行必须是 (300, pgtest-3)
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(PGSEASON, 2, v_last_sc, v_last_uid) s;
  IF v_n <> 2 THEN
    RAISE EXCEPTION 'LADDER-FAIL-07e: 第 2 页返回 % 行（期望 2）', v_n;
  END IF;
  SELECT s.game_uid, s.score INTO v_first_uid, v_first_sc
    FROM public.arco_ladder_ranking(PGSEASON, 2, v_last_sc, v_last_uid) s;
  IF NOT (v_first_sc < v_last_sc) THEN
    RAISE EXCEPTION 'LADDER-FAIL-07f: 分页不连续：第 2 页首行 (%, %) 未小于第 1 页末行 (%, %)',
      v_first_uid, v_first_sc, v_last_uid, v_last_sc;
  END IF;
  IF v_first_uid <> 'pgtest-3' OR v_first_sc <> 300 THEN
    RAISE EXCEPTION 'LADDER-FAIL-07g: 第 2 页首行 = (%, %)，期望 (pgtest-3, 300)', v_first_uid, v_first_sc;
  END IF;
  RAISE NOTICE 'LADDER-PASS-08: keyset 分页连续（第1页末=(400,pgtest-2) < 第2页首=(300,pgtest-3)）';

  ---------------------------------------------------------------------------
  -- 4.7b p_include_uid（2026-10-18 新增）：「我的排名」尾部追加
  --     复用 4.7 造的数：pgtest-1..5 可见（500/400/300/200/100）、pgtest-6 不可见（999）。
  ---------------------------------------------------------------------------
  -- a) 追加页外的可见行：本页 3 行 (500,400,300) + 尾部追加 pgtest-5(100) = 4 行
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(PGSEASON, 3, NULL, NULL, 'pgtest-5') s;
  IF v_n <> 4 THEN
    RAISE EXCEPTION 'LADDER-FAIL-11a: include 页外可见行返回 % 行（期望 3+1=4）', v_n;
  END IF;
  -- 追加行必须在**尾部**：本页末行 = (300,pgtest-3) 之后才是 pgtest-5(100)
  SELECT s.game_uid, s.score INTO v_last_uid, v_last_sc
    FROM public.arco_ladder_ranking(PGSEASON, 3, NULL, NULL, 'pgtest-5') s
   ORDER BY s.score DESC, s.game_uid ASC OFFSET 3 LIMIT 1;
  IF v_last_uid <> 'pgtest-5' OR v_last_sc <> 100 THEN
    RAISE EXCEPTION 'LADDER-FAIL-11b: 追加行不在尾部（尾部 = (%, %)，期望 (pgtest-5, 100)）',
      v_last_uid, v_last_sc;
  END IF;
  -- b) include 页**内**的行 ⇒ 不得重复追加（仍是 3 行）
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(PGSEASON, 3, NULL, NULL, 'pgtest-2') s;
  IF v_n <> 3 THEN
    RAISE EXCEPTION 'LADDER-FAIL-11c: include 页内行返回 % 行（期望 3：已在页内，不得重复追加）', v_n;
  END IF;
  -- c) include 不可见行（pgtest-6, score=999，全表最高）⇒ 绝不返回
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(PGSEASON, 3, NULL, NULL, 'pgtest-6') s;
  IF v_n <> 3 THEN
    RAISE EXCEPTION 'LADDER-FAIL-11d: include 下榜行返回 % 行（期望 3：visible=false 一律不追加）', v_n;
  END IF;
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(PGSEASON, 3, NULL, NULL, 'pgtest-6') s
   WHERE s.game_uid = 'pgtest-6';
  IF v_n <> 0 THEN
    RAISE EXCEPTION 'LADDER-FAIL-11e: 下榜行 pgtest-6 被 include 泄了出来';
  END IF;
  -- d) p_include_uid 缺省（NULL）⇒ 纯分页，行为与加参数前一致
  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, 3) s;
  IF v_n <> 3 THEN
    RAISE EXCEPTION 'LADDER-FAIL-11f: p_include_uid=NULL 返回 % 行（期望 3，缺省须退化成纯分页）', v_n;
  END IF;
  RAISE NOTICE 'LADDER-PASS-11: p_include_uid 正确（页外+1/页内不重/下榜不泄/NULL 退化）';

  ---------------------------------------------------------------------------
  -- 4.8 上榜开关（§2.5）：关榜 ⇒ 榜上消失，但行仍在表内（count 不变）
  ---------------------------------------------------------------------------
  SELECT count(*) INTO v_rows_a FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
  PERFORM public.arco_set_ladder_visibility(false);
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(v_season) s WHERE s.game_uid = v_gu_a;
  IF v_n <> 0 THEN
    RAISE EXCEPTION 'LADDER-FAIL-09a: 关闭上榜后 A 仍在榜上（命中 % 行，期望 0）', v_n;
  END IF;
  SELECT count(*) INTO v_rows_a2 FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
  IF v_rows_a2 <> v_rows_a THEN
    RAISE EXCEPTION 'LADDER-FAIL-09b: 关榜改变了行数（% → %，期望不变）', v_rows_a, v_rows_a2;
  END IF;
  PERFORM public.arco_set_ladder_visibility(true);
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(v_season) s WHERE s.game_uid = v_gu_a;
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-09c: 重新开榜后 A 不在榜上（命中 % 行，期望 1）', v_n;
  END IF;
  RAISE NOTICE 'LADDER-PASS-09: 上榜开关正确（关→榜上 0 行 / 表内仍 % 行，开→恢复 1 行）', v_rows_a2;

  ---------------------------------------------------------------------------
  -- 4.9 配额：本人行数 ≤ seasons + 4；第 (max+1) 行必须被拒
  --     本测试会让 A 多出若干行 —— 整段末尾 ROLLBACK ⇒ 净零。
  ---------------------------------------------------------------------------
  v_max := v_nseason + 4;
  SELECT count(*) INTO v_rows_a FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
  v_need := v_max - v_rows_a;               -- 还能成功写入多少个新赛季
  IF v_need > 0 THEN
    FOR v_i IN 1..v_need LOOP
      PERFORM public.arco_submit_ladder_score('__ladder_q_' || v_i, 100 + v_i);
    END LOOP;
  END IF;
  SELECT count(*) INTO v_n FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
  IF v_n <> v_max THEN
    RAISE EXCEPTION 'LADDER-FAIL-10a: 配额边界前 A 有 % 行（期望恰好 % = seasons % + 4）', v_n, v_max, v_nseason;
  END IF;
  v_ok := false;
  BEGIN
    PERFORM public.arco_submit_ladder_score('__ladder_q_over', 777);
  EXCEPTION WHEN check_violation THEN
    v_ok := true;
    GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
    RAISE NOTICE 'LADDER-PASS-10: 配额闸生效（seasons % + 4 = %，第 % 行被拒）-> %',
      v_nseason, v_max, v_max + 1, v_msg;
  END;
  IF NOT v_ok THEN
    RAISE EXCEPTION 'LADDER-FAIL-10b: A 超过 % 行（= seasons % + 4）仍被接受', v_max, v_nseason;
  END IF;
END $t$;


-- ----------------------------------------------------------------------------
-- §4.99 试跑收尾
--   🔴 试跑（整文件单事务执行）到此为止：**ROLLBACK** ⇒ §1–§4 全部净零，
--      线上库保持原样。打完这一行后请检查 §5 的核对查询（需另开会话查）。
--   🔴 正式应用时：**不要执行本行**（只取 §1–§3，提交）。
-- ----------------------------------------------------------------------------
ROLLBACK;


-- ============================================================================
-- §5 核对（另开会话执行；期望：表 1、索引 1、策略 1、函数 3，且无 write policy）
-- ============================================================================
SELECT 'table'  AS what, count(*) AS n FROM pg_class  WHERE relname = 'arco_ladder_scores'
UNION ALL SELECT 'index',      count(*) FROM pg_indexes WHERE indexname = 'arco_ladder_scores_season_score_idx'
UNION ALL SELECT 'policy_all', count(*) FROM pg_policies WHERE tablename = 'arco_ladder_scores'
UNION ALL SELECT 'policy_write', count(*) FROM pg_policies
             WHERE tablename = 'arco_ladder_scores' AND policyname <> 'arco_ladder_scores_read'
UNION ALL SELECT 'func', count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
             WHERE n.nspname = 'public' AND p.proname IN
               ('arco_submit_ladder_score','arco_set_ladder_visibility','arco_ladder_ranking');


-- ============================================================================
-- §5b 回滚段（把本文件建的东西全部摘掉；逐条取消注释执行）
--   顺序：函数 → 表（表带走索引与策略）→ 若只想撤权限而不删表，走下面的「仅撤权限」。
-- ============================================================================
-- DROP FUNCTION IF EXISTS public.arco_submit_ladder_score(text, bigint);
-- DROP FUNCTION IF EXISTS public.arco_set_ladder_visibility(boolean);
-- DROP FUNCTION IF EXISTS public.arco_ladder_ranking(text, int, bigint, text, text);
-- DROP INDEX  IF EXISTS public.arco_ladder_scores_season_score_idx;
-- DROP TABLE  IF EXISTS public.arco_ladder_scores;   -- 连带 DROP 策略 arco_ladder_scores_read
--
-- ---- 仅撤权限、不删表（人工兜底；先 FROM PUBLIC 再从具体角色，照 p0-hardening 纪律）----
-- REVOKE EXECUTE ON FUNCTION public.arco_submit_ladder_score(text, bigint) FROM PUBLIC;
-- REVOKE EXECUTE ON FUNCTION public.arco_set_ladder_visibility(boolean)   FROM PUBLIC;
-- REVOKE EXECUTE ON FUNCTION public.arco_ladder_ranking(text, int, bigint, text, text) FROM PUBLIC;
-- REVOKE EXECUTE ON FUNCTION public.arco_submit_ladder_score(text, bigint) FROM anon, authenticated;
-- REVOKE EXECUTE ON FUNCTION public.arco_set_ladder_visibility(boolean)   FROM anon, authenticated;
-- REVOKE EXECUTE ON FUNCTION public.arco_ladder_ranking(text, int, bigint, text, text) FROM authenticated, service_role;
-- -- 删只读策略（若有更细的只读策略需求，勿删）： DROP POLICY IF EXISTS arco_ladder_scores_read ON public.arco_ladder_scores;
-- -- 恢复直写（**不建议**，仅当确认要废弃「只走 RPC」纪律时）：
-- -- GRANT INSERT, UPDATE, DELETE ON public.arco_ladder_scores TO authenticated;
-- ============================================================================