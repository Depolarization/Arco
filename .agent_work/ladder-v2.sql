-- ============================================================================
-- Arco · 端外天梯云侧 **v2**（ladder-v2）：boolean visible → 01 状态码 + updated_at 语义改写
-- ----------------------------------------------------------------------------
-- 环境   ：Supabase 项目 auvlvmmvelfdovwbhlvv（PG）
-- 前身   ：.agent_work/ladder.sql（v1，2026-10-18 已上线：表 + RLS + 3 RPC）
--          🔴 v1 是**线上定稿**，本文件是它的增量迁移，**不回改 v1、不 DROP 表**。
-- 用途   ：① visible：boolean → smallint 01 状态码（省空间，默认全部上榜 = 1）
--          ② updated_at：语义由「分数最后更新时间」改为
--             「该玩家**最后一局对局记录上传的时间**」
--          ③ 段位分数的**手动初始化**在姊妹文件 .agent_work/ladder-init.sql
--
-- 🔴 执行纪律
--   · 本文件由 L4-SQL 子代理编写，**未经任何线上执行**；正式应用必须由主代理审阅后，
--     在**单事务**内执行。
--   · §1–§3（DDL 正片）= 可提交；§4（自测段）内含写入与末尾 ROLLBACK，
--     **只用于试跑，不得随正片一起提交**。试跑法：整文件单事务执行到底，末尾
--     ROLLBACK 生效 ⇒ 零污染。
--   · 执行角色应为 arco_ladder_scores 的表属主（属主默认绕过 RLS，否则 §4 造数被 42501 拒）。
--   · 本文件不含任何密钥。
--
-- 幂等   ：可重复执行。
--         · 类型迁移：DO 块查 information_schema.columns.data_type，已是 smallint 即整段跳过
--         · 约束：DO 块查 pg_constraint 存在性（PG 无 ADD CONSTRAINT IF NOT EXISTS）
--         · 索引：DROP INDEX IF EXISTS + CREATE（重建，结果唯一）
--         · 函数：CREATE OR REPLACE 即可（本次**无函数签名增删**：smallint 版是新签名、
--           boolean 版与线上同签名被就地替换 ⇒ 不需要 DROP，也不留无授权的孤儿函数）
--         · 权限：REVOKE / GRANT 均可重复
--
-- ── 与 v1（ladder.sql）的差异清单 ──────────────────────────────────────────
--   [1] §1 visible：boolean NOT NULL DEFAULT true
--                  → smallint NOT NULL DEFAULT 1 + CHECK (visible IN (0,1))
--   [2] §1 部分索引：WHERE visible  →  WHERE visible = 1
--   [3] §2.1 arco_submit_ladder_score：updated_at 不再写 now()，
--                  改写为「本人最后一局对局的**游玩时间**」= max(arco_matches.play_at)
--                  （单一口径，无回退链；用户 2026-10-18 19:12 定稿），见 §2.1 长注释
--                  连带：ON CONFLICT 的单调闸由「拒更新」改为「分数总覆盖 + updated_at 取 GREATEST」
--   [4] §2.2 arco_set_ladder_visibility：签名 boolean → smallint（新增 0/1 CHECK 校验）
--                  + **新增 boolean 兼容重载**（转发用，防止线上旧 App 直接 500）
--   [5] §2.3 arco_ladder_ranking：WHERE s.visible → WHERE s.visible = 1（两处）
--   [6] §3 权限：新增/更新签名（小写 smallint 版本 + boolean 兼容版）逐个 REVOKE/GRANT
--   [7] §4 自测段整体重写：新增类型/默认值/索引谓词/updated_at 口径/CHECK 越界断言
--   ── 未变：表结构其余部分、RLS 策略 arco_ladder_scores_read、配额 A/B、
--           claims 判据（current_setting('request.jwt.claims',true)::json->>'sub'）、
--           search_path = public, pg_temp、SECURITY DEFINER、keyset 分页、limit 钳制
--
-- 🔴 上线次序纪律（务必照做）
--   1) 先跑「只读预检」：文末 §6 预检段（纯 SELECT），确认 visible 当前类型、
--      行数、索引定义；
--   2) 试跑：整文件单事务执行（末尾 ROLLBACK ⇒ 净零），看 NOTICE 里有没有 FAIL-xx；
--   3) 正式应用：**只取 §1–§3**，单事务 COMMIT；
--   4) 另一会话跑 §6 复核；
--   5) 手动初始化段位分数另跑 .agent_work/ladder-init.sql（先只读预演段）。
--
-- 回滚   ：见文件末尾「§5 回滚段」（逐条取消注释执行；§5.1 精确回滚到 v1 语义）。
-- ============================================================================


-- ============================================================================
-- §1 visible：boolean → smallint(0/1)
--
-- 🔴 PG 里 boolean → int **没有隐式转换**：
--      ALTER COLUMN visible TYPE smallint USING (visible::int)   -- ❌ 42703 / cannot cast
--      ALTER COLUMN visible TYPE smallint USING (CASE WHEN visible THEN 1 ELSE 0 END)  -- ✅
--    本文件用后者。
--
-- 🔴 默认值也必须先摘：DEFAULT true 无法自动转 smallint
--      （实测 ERROR 42804: default for column "visible" cannot be cast automatically to type smallint）
--
-- 🔴🔴 **partial index 必须先 DROP，顺序不可调**（2026-10-18 主代理实证）：
--    旧索引谓词是 `WHERE visible`（boolean 表达式）。ALTER COLUMN TYPE 会重建依赖该列的所有索引，
--    重建时要重新解析谓词 ⇒ 列已是 smallint 时 `WHERE visible` 非法：
--      实测 ERROR 42804: argument of WHERE must be type boolean, not type smallint
--    因此本文件把「DROP INDEX」提到类型迁移**之前**，索引在 §1.4 重建为 `WHERE visible = 1`。
--    ⚠️ 若把 §1.4 挪回类型迁移之后，在**有该索引**的库上必然失败（0 行也照样失败，与数据量无关）。
--
-- 幂等：整段包在 DO 块里，先查 information_schema.columns.data_type；
--       已经是 smallint（含 int2/int4 归一后的 smallint）就整段跳过。
-- ============================================================================

-- ---- §1.0 🔴 先删旧索引（必须在类型迁移之前，理由见上）----
DROP INDEX IF EXISTS public.arco_ladder_scores_season_score_idx;

DO $mig$
DECLARE
  v_type text;
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = 'arco_ladder_scores'
       AND column_name = 'visible'
  ) THEN
    RAISE EXCEPTION 'ladder-v2: public.arco_ladder_scores.visible 不存在：请先应用 .agent_work/ladder.sql（v1）';
  END IF;

  SELECT data_type INTO v_type
    FROM information_schema.columns
   WHERE table_schema = 'public' AND table_name = 'arco_ladder_scores'
     AND column_name = 'visible';

  IF v_type <> 'smallint' THEN
    RAISE NOTICE 'LADDER-MIG-01: visible 当前类型 % → 迁移为 smallint（true→1 / false→0）', v_type;
    -- 先摘默认值：DEFAULT true 会在类型改完后残留为不可用的表达式
    ALTER TABLE public.arco_ladder_scores ALTER COLUMN visible DROP DEFAULT;
    ALTER TABLE public.arco_ladder_scores ALTER COLUMN visible DROP NOT NULL;
    ALTER TABLE public.arco_ladder_scores
      ALTER COLUMN visible TYPE smallint USING (CASE WHEN visible THEN 1 ELSE 0 END);
  ELSE
    RAISE NOTICE 'LADDER-MIG-01: visible 已是 smallint，跳过类型迁移段（幂等）';
  END IF;
END $mig$;

-- ---- §1.2 NULL 兜底 + NOT NULL + DEFAULT 1（幂等；每次执行都收敛到目标形态） ----
DO $nn$
DECLARE
  v_null bigint;
BEGIN
  SELECT count(*) INTO v_null
    FROM public.arco_ladder_scores s WHERE s.visible IS NULL;
  IF v_null > 0 THEN
    -- 语义：默认**全部上榜** ⇒ 历史 NULL 一律回填为 1
    UPDATE public.arco_ladder_scores SET visible = 1 WHERE visible IS NULL;
    RAISE NOTICE 'LADDER-MIG-02: 回填 % 行 visible NULL → 1', v_null;
  END IF;
END $nn$;

ALTER TABLE public.arco_ladder_scores ALTER COLUMN visible SET DEFAULT 1;
ALTER TABLE public.arco_ladder_scores ALTER COLUMN visible SET NOT NULL;

-- ---- §1.3 CHECK (visible IN (0,1))：PG 无 ADD CONSTRAINT IF NOT EXISTS ⇒ DO 块判存在 ----
DO $chk$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
     WHERE conname = 'arco_ladder_scores_visible_chk'
       AND conrelid = 'public.arco_ladder_scores'::regclass
  ) THEN
    ALTER TABLE public.arco_ladder_scores
      ADD CONSTRAINT arco_ladder_scores_visible_chk CHECK (visible IN (0, 1));
    RAISE NOTICE 'LADDER-MIG-03: 新增 CHECK (visible IN (0,1))';
  ELSE
    RAISE NOTICE 'LADDER-MIG-03: CHECK (visible IN (0,1)) 已存在，跳过（幂等）';
  END IF;
END $chk$;

-- ---- §1.4 重建部分索引：下榜行（visible=0）不进榜、不占索引 ----
-- 🔴 必须在 §1.1 之后（类型已是 smallint，谓词才能写 `visible = 1`）；
--    旧索引已在 §1.0 删除，所以类型迁移不会被指数谓词卡住。
-- 反复执行结果唯一（幂等）；CONCURRENTLY 不可用（须在事务内）。
DROP INDEX IF EXISTS public.arco_ladder_scores_season_score_idx;
CREATE INDEX arco_ladder_scores_season_score_idx
  ON public.arco_ladder_scores (season_key, score DESC, game_uid)
  WHERE visible = 1;


-- ============================================================================
-- §2 三个 RPC（全部 CREATE OR REPLACE + SECURITY DEFINER + search_path = public, pg_temp）
--   · 配额、claims 校验、归属反查（防冒名）、limit 钳制、keyset 分页 **全部照 v1 保留**，
--     本次只按四项改动要求改 visible 类型与 updated_at 语义。
-- ============================================================================

-- ----------------------------------------------------------------------------
-- §2.1 arco_submit_ladder_score（签名不变：text, bigint）
--
-- 🔴 updated_at 语义改写（本次改动的第 2 项要求，**用户 2026-10-18 19:12 明示定稿**）：
--    旧：now()（= 本次 RPC 的事务时间戳，语义是「分数最后更新时间」）
--    新：**该玩家最后一局对局记录的游玩时间** = max(arco_matches.play_at)（epoch 秒）
--
--    🔴 用户原话：「由于玩家最后上传时间缺失，所以将其上传的对局数据中，最后一局对局
--       记录的游玩时间用于填充最后更新时间，应用内判断同玩者的机制依赖的就是时间戳，
--       所以每一场对局必定是有对应的时间的，按这个时间即可。」
--
--    为什么不是「上传时间」：
--      · 客户端自 2026-10-14 起**不再上传 synced_at**，线上 arco_matches 根本没有该列
--        （实测列 = cloud_uid,game_uid,play_at,kill,death,assist,result_raw,schema_version,arco_added_at）；
--      · 云侧 arco_added_at 是**服务端入库时刻**（毫秒，DEFAULT now()），同一 10 分钟上行
--        批次里所有行共享同一值 ⇒ 它衡量「上传批次」，不是「最后一场对局」。
--        实测与 play_at 的差从 6 分钟到 18 小时不等（见 .task/progress/L4-SQL-ADJUDICATION.md）。
--      · play_at 是对局的**真实游玩时刻**，同玩者匹配就依赖它，必然存在且唯一可信。
--
--    口径（单一口径，无回退链）：
--        有对局 ⇒ updated_at = to_timestamp(max(play_at))
--        无对局（该玩家尚无任何对局行） ⇒ updated_at = now()（此时也没有分数可言，仅兜底）
--
--    🔴 单调性改写（必须与上面口径一起改，否则会丢分数更新）：
--       v1 的 `WHERE s.updated_at <= EXCLUDED.updated_at` 在新语义下**有害**——
--       updated_at 现在是 play_at（过去时刻），新上报的 max(play_at) 可能**小于**库里旧值
--       （例如云端回收/去重后最大 play_at 变小），那会连分数一起拒绝更新。
--       新写法：**分数总是覆盖**，updated_at 取 GREATEST(旧值, 新值)，时间戳只前进不后退。
--       `ON CONFLICT ... DO UPDATE SET score = EXCLUDED.score,
--                                     updated_at = GREATEST(s.updated_at, EXCLUDED.updated_at)`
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
  v_last_play bigint;    -- arco_matches.max(play_at)：本人最后一局对局的游玩时刻（epoch 秒）
  v_upd     timestamptz; -- 落到 updated_at 的最终值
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

  -- ---- updated_at 新语义：本人最后一局对局的**游玩时间**（max play_at，单一口径） ----
  --   无对局 ⇒ now() 兜底（此时也不存在有意义的分数）
  SELECT max(m.play_at) INTO v_last_play
    FROM public.arco_matches m
   WHERE m.game_uid = v_uid;
  IF v_last_play IS NOT NULL AND v_last_play > 0 THEN
    v_upd := to_timestamp(v_last_play::double precision);
  ELSE
    v_upd := now();
  END IF;

  INSERT INTO public.arco_ladder_scores AS s (game_uid, season_key, score, updated_at)
  VALUES (v_uid, p_season, p_score, v_upd)
  ON CONFLICT (game_uid, season_key) DO UPDATE
     SET score      = EXCLUDED.score,
         -- 分数总是覆盖；时间戳只前进不后退（play_at 可能因云端回收而变小，不许回退）
         updated_at = GREATEST(s.updated_at, EXCLUDED.updated_at);
  -- visible **不动**：上报只改分数，上榜/下榜只走 arco_set_ladder_visibility（§2.5）
END $$;

-- ----------------------------------------------------------------------------
-- §2.2 arco_set_ladder_visibility（签名 boolean → smallint）
--   · 主版本 p_visible smallint，只接受 0 / 1；非法值 RAISE EXCEPTION（消息带实际值）
--   · **兼容重载 p_visible boolean**：只做 boolean→smallint 转发。
--     🔴 为什么必须有：线上 App 当前调用点（CloudBaseGateway.setLadderVisibility →
--        `put("p_visible", visible)`，visible: Boolean）传的是 **JSON boolean**。
--        PostgREST 按 JSON 值类型挑重载，若只留 smallint 版，未升级的线上包
--        会「找不到候选函数」直接 500，上榜开关全线崩。
--     🔴 下线条件（满足**全部**三条方可删除本重载）：
--        1) 线上 App 全量升级到「p_visible 传 0/1 数字」的版本（灰度 100% 且老版本
--           自然淘汰，版本分布核对无 boolean 调用方）；
--        2) 客户端 CloudBaseGateway 的 setLadderVisibility 签名改为 Int；
--        3) 应用后连跑一个完整赛季周期，PostgREST 日志无 boolean 形态的
--           arco_set_ladder_visibility 调用（判据：函数选择失败 42883/PGRST202 无新增）。
--        删除语句见 §5.2。
--   · 开关**只改 visible**，不碰 updated_at / score（沿用 v1 主代理修正）。
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.arco_set_ladder_visibility(p_visible smallint)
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
  IF p_visible IS NULL OR p_visible NOT IN (0, 1) THEN
    RAISE EXCEPTION 'ladder: p_visible must be 0 (unlisted) or 1 (listed), got %',
      coalesce(p_visible::text, 'NULL') USING ERRCODE = 'check_violation';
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

-- 🔴 兼容重载（DeprecationNotice）：App 全量升级后删除，见上方「下线条件」与 §5.2
CREATE OR REPLACE FUNCTION public.arco_set_ladder_visibility(p_visible boolean)
RETURNS void
LANGUAGE sql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
  -- 🔴 显式 ::smallint：PG 的 int4 → int2 是**赋值级**转换（非隐式），函数解析不吃它，
  --    不写这个转换会 42883「function arco_set_ladder_visibility(integer) does not exist」。
  SELECT public.arco_set_ladder_visibility((CASE WHEN p_visible THEN 1 ELSE 0 END)::smallint);
$$;

-- ----------------------------------------------------------------------------
-- §2.3 arco_ladder_ranking（签名不变：text, int, bigint, text, text）
--   🔴 本次仅一处改动：WHERE s.visible → WHERE s.visible = 1（分页段与追加段各一处）。
--      限 100 / keyset 分页 / p_include_uid 追加段 / SECURITY DEFINER 全部照 v1 保留。
-- ----------------------------------------------------------------------------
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
       AND s.visible = 1
       AND (p_before_score IS NULL
            OR (s.score, s.game_uid) < (p_before_score, coalesce(p_before_uid, '')))
     ORDER BY s.score DESC, s.game_uid ASC
     LIMIT least(greatest(coalesce(p_limit, 100), 1), 100)
  )
  SELECT p.game_uid, p.score, p.updated_at
    FROM rank_page p
  UNION ALL
  -- 追加段：仅 p_include_uid 非空、visible=1、且不在本页时命中一行；
  -- p_include_uid 为 NULL 时 `game_uid = NULL` 恒不真 ⇒ 天然退化成纯分页。
  SELECT e.game_uid, e.score, e.updated_at
    FROM public.arco_ladder_scores e
   WHERE e.season_key = p_season
     AND e.visible = 1
     AND e.game_uid = p_include_uid
     AND NOT EXISTS (SELECT 1 FROM rank_page q WHERE q.game_uid = e.game_uid);
$$;


-- ============================================================================
-- §3 权限（纪律照 v1 / p0-hardening：先 REVOKE FROM PUBLIC，再从具体角色撤/授）
--   · 公榜可读：anon + authenticated 的 SELECT 保留
--   · 写路径：表级 INSERT/UPDATE/DELETE/TRUNCATE 对 anon/authenticated 全关（只走 RPC）
--   · RPC：写路只给 authenticated；读榜给 anon + authenticated + service_role
--   · 🔴 本次 arco_set_ladder_visibility 变成**两个签名**，四条权限语句都要写全，
--     漏一条 = 留一条无授权（或旧授权残留）的函数。
-- ============================================================================

REVOKE ALL ON public.arco_ladder_scores FROM PUBLIC;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE
  ON public.arco_ladder_scores FROM anon, authenticated;
GRANT SELECT ON public.arco_ladder_scores TO anon, authenticated;

REVOKE EXECUTE ON FUNCTION public.arco_submit_ladder_score(text, bigint)  FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_set_ladder_visibility(smallint)   FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_set_ladder_visibility(boolean)    FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_ladder_ranking(text, int, bigint, text, text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION public.arco_submit_ladder_score(text, bigint)  TO authenticated;
GRANT EXECUTE ON FUNCTION public.arco_set_ladder_visibility(smallint)   TO authenticated;
-- 兼容重载同样授给 authenticated（否则老 App 拿到 401/403 而不是被 PostgREST 选错函数）
GRANT EXECUTE ON FUNCTION public.arco_set_ladder_visibility(boolean)    TO authenticated;

GRANT EXECUTE ON FUNCTION public.arco_ladder_ranking(text, int, bigint, text, text)
  TO anon, authenticated, service_role;


-- ============================================================================
-- §4 自测段（DO 块；任一断言失败即 RAISE EXCEPTION ⇒ 整事务回滚 = 零污染）
--
--   🔴 本段会写数据并在末尾 **ROLLBACK**：试跑法 = 整文件单事务执行到底 ⇒ 净零。
--      正式应用**只取 §1–§3**。判读：只有 NOTICE（LADDER-PASS-xx）无 LADDER-FAIL-xx。
--
--   覆盖：§4.1 类型/默认值 · §4.2 CHECK 约束 · §4.3 索引谓词 · §4.4 A 上报 + updated_at 口径
--        §4.5 B（无映射）被拒 · §4.6 角色直写被拒 · §4.7 权限矩阵 · §4.8 visible=0 不上榜
--        §4.9 limit 钳制 + keyset 连续性 · §4.10 开关 smallint/boolean 双入口
-- ============================================================================

DO $t$
DECLARE
  v_a        text;
  v_gu_a     text;
  v_b        text := '__ladder_nomap_b__';
  v_season   text;
  v_nseason  bigint := 0;
  v_n        bigint := 0;
  v_i        int;
  v_max      bigint;
  v_need     bigint;
  v_msg      text;
  v_ok       boolean := false;
  v_type     text;
  v_default  text;
  v_nullable text;
  v_idxdef   text;
  v_score1   bigint := 0;
  v_rows_a   bigint := 0;
  v_rows_a2  bigint := 0;
  v_last_uid text := '';
  v_last_sc  bigint := 0;
  v_first_uid text := '';
  v_first_sc  bigint := 0;
  v_last_play bigint;
  v_upd      timestamptz;
  v_expected timestamptz;
  PGSEASON   constant text := '__ladder_v2_pgtest__';
BEGIN
  ---------------------------------------------------------------------------
  -- 4.1 类型 / 默认值 / NOT NULL
  ---------------------------------------------------------------------------
  SELECT c.data_type, c.column_default, c.is_nullable
    INTO v_type, v_default, v_nullable
    FROM information_schema.columns c
   WHERE c.table_schema = 'public' AND c.table_name = 'arco_ladder_scores'
     AND c.column_name = 'visible';
  IF v_type IS NULL THEN
    RAISE EXCEPTION 'LADDER-FAIL-01a: 列 public.arco_ladder_scores.visible 不存在（期望 smallint）';
  END IF;
  IF v_type <> 'smallint' THEN
    RAISE EXCEPTION 'LADDER-FAIL-01b: visible.data_type = %，期望 smallint', v_type;
  END IF;
  IF v_default IS DISTINCT FROM '1'::text THEN
    RAISE EXCEPTION 'LADDER-FAIL-01c: visible 默认值 = %，期望 1（默认全部上榜）',
      coalesce(v_default, 'NULL');
  END IF;
  IF v_nullable <> 'NO' THEN
    RAISE EXCEPTION 'LADDER-FAIL-01d: visible.is_nullable = %，期望 NO', v_nullable;
  END IF;
  RAISE NOTICE 'LADDER-PASS-01: visible = smallint / DEFAULT 1 / NOT NULL（类型 %, 默认 %）', v_type, v_default;

  ---------------------------------------------------------------------------
  -- 4.2 CHECK (visible IN (0,1))：约束在 + 越界写入被拒
  ---------------------------------------------------------------------------
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
     WHERE conname = 'arco_ladder_scores_visible_chk'
       AND conrelid = 'public.arco_ladder_scores'::regclass
  ) THEN
    RAISE EXCEPTION 'LADDER-FAIL-02a: 约束 arco_ladder_scores_visible_chk 不存在（期望 CHECK visible IN (0,1)）';
  END IF;
  v_ok := false;
  BEGIN
    INSERT INTO public.arco_ladder_scores (game_uid, season_key, score, visible)
    VALUES ('__ladder_badvis__', PGSEASON, 1, 7);
    RAISE EXCEPTION 'LADDER-FAIL-02b: visible=7（越界）竟然被写入表';
  EXCEPTION WHEN check_violation THEN
    v_ok := true;
  END;
  IF NOT v_ok THEN
    RAISE EXCEPTION 'LADDER-FAIL-02b: visible=7（越界）未被 CHECK 拒绝';
  END IF;
  RAISE NOTICE 'LADDER-PASS-02: CHECK (visible IN (0,1)) 生效，visible=7 被拒';

  ---------------------------------------------------------------------------
  -- 4.3 部分索引谓词必须是 visible = 1（不是裸 visible）
  ---------------------------------------------------------------------------
  SELECT pg_get_indexdef(i.indexrelid) INTO v_idxdef
    FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
   WHERE c.relname = 'arco_ladder_scores_season_score_idx'
     AND i.indrelid = 'public.arco_ladder_scores'::regclass;
  IF v_idxdef IS NULL THEN
    RAISE EXCEPTION 'LADDER-FAIL-03a: 索引 arco_ladder_scores_season_score_idx 不存在';
  END IF;
  IF v_idxdef !~ 'visible = 1' THEN
    RAISE EXCEPTION 'LADDER-FAIL-03b: 部分索引谓词不含 "visible = 1"，实际定义 = %', v_idxdef;
  END IF;
  RAISE NOTICE 'LADDER-PASS-03: 部分索引谓词含 visible = 1（% )', v_idxdef;

  ---------------------------------------------------------------------------
  -- 4.4 A（有映射）上报：落库 + updated_at 走「最后一局对局上传时间」口径
  ---------------------------------------------------------------------------
  SELECT a.cloud_uid, a.game_uid INTO v_a, v_gu_a
    FROM public.arco_accounts a
   WHERE a.cloud_uid IS NOT NULL AND a.game_uid IS NOT NULL
   ORDER BY a.cloud_uid
   LIMIT 1;
  IF v_a IS NULL THEN
    RAISE EXCEPTION 'LADDER-FAIL-04a: arco_accounts 里没有可用映射（cloud_uid/game_uid 均非空），无法做对照测试';
  END IF;
  PERFORM set_config('request.jwt.claims', json_build_object('sub', v_a)::text, true);
  SELECT count(*) INTO v_nseason FROM public.arco_seasons;
  SELECT coalesce(max(s.season_key), '__ladder_noseason__')
    INTO v_season FROM public.arco_seasons s;

  -- 期望值：与 RPC 同一口径（max(play_at)），独立算一遍（不共用代码，防「同源错误互相印证」）
  SELECT max(m.play_at) INTO v_last_play
    FROM public.arco_matches m WHERE m.game_uid = v_gu_a;
  IF v_last_play IS NOT NULL AND v_last_play > 0 THEN
    v_expected := to_timestamp(v_last_play::double precision);
  ELSE
    v_expected := NULL;   -- 无对局 ⇒ RPC 走 now() 兜底
  END IF;

  PERFORM public.arco_submit_ladder_score(v_season, 1000);
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_scores s
   WHERE s.game_uid = v_gu_a AND s.season_key = v_season
     AND s.score = 1000 AND s.visible = 1;
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-04b: A 上报后命中行数 %（期望 1；映射 game_uid=% / season=%）',
      v_n, v_gu_a, v_season;
  END IF;

  SELECT s.updated_at INTO v_upd
    FROM public.arco_ladder_scores s
   WHERE s.game_uid = v_gu_a AND s.season_key = v_season;
  IF v_upd IS NULL THEN
    RAISE EXCEPTION 'LADDER-FAIL-04c: A 上报后 updated_at 为 NULL（期望非 NULL）';
  END IF;
  IF v_expected IS NULL THEN
    -- 该玩家无对局 ⇒ RPC 走 now() 兜底：断言「非 NULL 且接近 now()」
    IF abs(extract(epoch FROM (v_upd - now()))) > 60 THEN
      RAISE EXCEPTION 'LADDER-FAIL-04d: 无对局走 now() 兜底时 updated_at 偏离 now() 过大（实际 %，now() %，容差 60s）',
        v_upd, now();
    END IF;
    RAISE NOTICE 'LADDER-PASS-04d: 该玩家无对局 ⇒ updated_at 回退 now()（%），仅断言非 NULL', v_upd;
  ELSE
    IF abs(extract(epoch FROM (v_upd - v_expected))) > 0.001 THEN
      RAISE EXCEPTION 'LADDER-FAIL-04e: updated_at = %，期望 %（max(play_at)=%）',
        v_upd, v_expected, v_last_play;
    END IF;
    RAISE NOTICE 'LADDER-PASS-04e: updated_at = % 与 max(play_at)=% 口径一致', v_upd, v_last_play;
  END IF;

  -- 二次上报：分数必须被覆盖（updated_at 等值时仍允许更新 ⇒ <= 闸不误伤）
  PERFORM public.arco_submit_ladder_score(v_season, 2000);
  SELECT s.score INTO v_score1
    FROM public.arco_ladder_scores s
   WHERE s.game_uid = v_gu_a AND s.season_key = v_season;
  IF v_score1 <> 2000 THEN
    RAISE EXCEPTION 'LADDER-FAIL-04f: 二次上报未覆盖分数（实际 %，期望 2000）', v_score1;
  END IF;
  RAISE NOTICE 'LADDER-PASS-04f: 二次上报覆盖成功（score=2000），updated_at 单调闸未误伤';

  ---------------------------------------------------------------------------
  -- 4.5 B（无映射）上报必须被拒 —— 防冒名核心闸
  ---------------------------------------------------------------------------
  PERFORM set_config('request.jwt.claims', json_build_object('sub', v_b)::text, true);
  v_ok := false;
  BEGIN
    PERFORM public.arco_submit_ladder_score(v_season, 9999);
  EXCEPTION WHEN insufficient_privilege THEN
    v_ok := true;
    GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
  END;
  IF NOT v_ok THEN
    RAISE EXCEPTION 'LADDER-FAIL-05: 无映射的 B 上报竟然成功（冒名防线失效），SQLERRM=%', coalesce(v_msg, '(无异常)');
  END IF;
  RAISE NOTICE 'LADDER-PASS-05: 无映射 B 被拒 -> %', v_msg;
  PERFORM set_config('request.jwt.claims', json_build_object('sub', v_a)::text, true);

  ---------------------------------------------------------------------------
  -- 4.6 角色模拟直写必须被拒（RLS 无写策略 + 特权回收，双重阻断）
  ---------------------------------------------------------------------------
  IF NOT pg_has_role(current_user, 'authenticated', 'MEMBER') THEN
    RAISE NOTICE 'LADDER-SKIP-06: current_user=% 不是 authenticated 成员，跳过角色模拟（4.7 权限矩阵断言仍执行）', current_user;
  ELSE
    v_ok := false;
    BEGIN
      SET LOCAL ROLE authenticated;
      INSERT INTO public.arco_ladder_scores (game_uid, season_key, score, visible)
      VALUES ('__ladder_direct__', v_season, 1, 1);
    EXCEPTION WHEN OTHERS THEN
      GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
      IF SQLSTATE <> '42501' THEN
        RAISE EXCEPTION 'LADDER-FAIL-06a: 直写 INSERT 失败原因不是权限不足（SQLSTATE=%），实际: %', SQLSTATE, v_msg;
      END IF;
      v_ok := true;
    END;
    RESET ROLE;
    IF NOT v_ok THEN
      RAISE EXCEPTION 'LADDER-FAIL-06a: 直写 INSERT 竟然被接受（期望 42501）';
    END IF;

    v_ok := false;
    BEGIN
      SET LOCAL ROLE authenticated;
      UPDATE public.arco_ladder_scores SET score = 1 WHERE game_uid = v_gu_a;
    EXCEPTION WHEN OTHERS THEN
      GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
      IF SQLSTATE <> '42501' THEN
        RAISE EXCEPTION 'LADDER-FAIL-06b: 直写 UPDATE 失败原因不是权限不足（SQLSTATE=%），实际: %', SQLSTATE, v_msg;
      END IF;
      v_ok := true;
    END;
    RESET ROLE;
    IF NOT v_ok THEN
      RAISE EXCEPTION 'LADDER-FAIL-06b: 直写 UPDATE 竟然被接受（期望 42501）';
    END IF;

    v_ok := false;
    BEGIN
      SET LOCAL ROLE authenticated;
      DELETE FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
    EXCEPTION WHEN OTHERS THEN
      GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
      IF SQLSTATE <> '42501' THEN
        RAISE EXCEPTION 'LADDER-FAIL-06c: 直写 DELETE 失败原因不是权限不足（SQLSTATE=%），实际: %', SQLSTATE, v_msg;
      END IF;
      v_ok := true;
    END;
    RESET ROLE;
    IF NOT v_ok THEN
      RAISE EXCEPTION 'LADDER-FAIL-06c: 直写 DELETE 竟然被接受（期望 42501）';
    END IF;
    RAISE NOTICE 'LADDER-PASS-06: authenticated 直写 INSERT/UPDATE/DELETE 全部被拒（42501）';
  END IF;

  ---------------------------------------------------------------------------
  -- 4.7 权限矩阵（has_table_privilege；派单写的 has_function_privilege 是笔误，
  --     对表名只能查 has_table_privilege）
  ---------------------------------------------------------------------------
  IF has_table_privilege('authenticated', 'public.arco_ladder_scores', 'INSERT') THEN
    RAISE EXCEPTION 'LADDER-FAIL-07a: authenticated 仍持 INSERT 特权（期望 false）';
  END IF;
  IF has_table_privilege('anon', 'public.arco_ladder_scores', 'INSERT') THEN
    RAISE EXCEPTION 'LADDER-FAIL-07b: anon 仍持 INSERT 特权（期望 false）';
  END IF;
  IF has_table_privilege('authenticated', 'public.arco_ladder_scores', 'UPDATE')
     OR has_table_privilege('anon', 'public.arco_ladder_scores', 'UPDATE') THEN
    RAISE EXCEPTION 'LADDER-FAIL-07c: authenticated/anon 仍持 UPDATE 特权（期望 false）';
  END IF;
  IF has_table_privilege('authenticated', 'public.arco_ladder_scores', 'DELETE')
     OR has_table_privilege('anon', 'public.arco_ladder_scores', 'DELETE') THEN
    RAISE EXCEPTION 'LADDER-FAIL-07d: authenticated/anon 仍持 DELETE 特权（期望 false）';
  END IF;
  IF NOT has_table_privilege('authenticated', 'public.arco_ladder_scores', 'SELECT')
     OR NOT has_table_privilege('anon', 'public.arco_ladder_scores', 'SELECT') THEN
    RAISE EXCEPTION 'LADDER-FAIL-07e: 公榜读权限缺失（期望 authenticated/anon 均可 SELECT）';
  END IF;
  IF NOT has_function_privilege('authenticated', 'public.arco_set_ladder_visibility(smallint)', 'EXECUTE') THEN
    RAISE EXCEPTION 'LADDER-FAIL-07f: authenticated 无 smallint 版 set_ladder_visibility 执行权（期望 true）';
  END IF;
  IF NOT has_function_privilege('authenticated', 'public.arco_set_ladder_visibility(boolean)', 'EXECUTE') THEN
    RAISE EXCEPTION 'LADDER-FAIL-07g: authenticated 无 boolean 兼容版 set_ladder_visibility 执行权（期望 true）';
  END IF;
  IF has_function_privilege('anon', 'public.arco_submit_ladder_score(text,bigint)', 'EXECUTE') THEN
    RAISE EXCEPTION 'LADDER-FAIL-07h: anon 持有 submit_ladder_score 执行权（期望 false）';
  END IF;
  RAISE NOTICE 'LADDER-PASS-07: 权限矩阵正确（表读=anon+auth / 表写=全关 / RPC 写路=auth / 兼容重载已授）';

  ---------------------------------------------------------------------------
  -- 4.8 visible=0 的行不出现于 ranking（造数：5 可见 + 1 下榜，分数最高那个下榜）
  ---------------------------------------------------------------------------
  INSERT INTO public.arco_ladder_scores (game_uid, season_key, score, visible) VALUES
    ('pgtest-1', PGSEASON, 500, 1),
    ('pgtest-2', PGSEASON, 400, 1),
    ('pgtest-3', PGSEASON, 300, 1),
    ('pgtest-4', PGSEASON, 200, 1),
    ('pgtest-5', PGSEASON, 100, 1),
    ('pgtest-6', PGSEASON, 999, 0);   -- 下榜行：不进榜、不参与分页、不被 include 追加

  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, 9999);
  IF v_n <> 5 THEN
    RAISE EXCEPTION 'LADDER-FAIL-08a: ranking 返回 % 行（期望 5：5 行 visible=1 + 1 行 visible=0 被排除）', v_n;
  END IF;
  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, 9999) s WHERE s.game_uid = 'pgtest-6';
  IF v_n <> 0 THEN
    RAISE EXCEPTION 'LADDER-FAIL-08b: visible=0 的 pgtest-6 出现在 ranking（命中 % 行，期望 0）', v_n;
  END IF;

  ---------------------------------------------------------------------------
  -- 4.9 limit 钳制 + keyset 分页连续性
  ---------------------------------------------------------------------------
  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, 0);
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-09a: limit=0 返回 % 行（期望 1，钳到下限 1）', v_n;
  END IF;
  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, -7);
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-09b: limit=-7 返回 % 行（期望 1，钳到下限 1）', v_n;
  END IF;
  SELECT s.game_uid, s.score INTO v_last_uid, v_last_sc
    FROM public.arco_ladder_ranking(PGSEASON, 2) s
   ORDER BY s.score ASC, s.game_uid DESC
   LIMIT 1;
  IF v_last_uid <> 'pgtest-2' OR v_last_sc <> 400 THEN
    RAISE EXCEPTION 'LADDER-FAIL-09c: 第 1 页末行 = (%, %)，期望 (pgtest-2, 400)', v_last_uid, v_last_sc;
  END IF;
  SELECT count(*) INTO v_n FROM public.arco_ladder_ranking(PGSEASON, 2, v_last_sc, v_last_uid);
  IF v_n <> 2 THEN
    RAISE EXCEPTION 'LADDER-FAIL-09d: 第 2 页返回 % 行（期望 2）', v_n;
  END IF;
  SELECT s.game_uid, s.score INTO v_first_uid, v_first_sc
    FROM public.arco_ladder_ranking(PGSEASON, 2, v_last_sc, v_last_uid) s;
  IF v_first_uid <> 'pgtest-3' OR v_first_sc <> 300 THEN
    RAISE EXCEPTION 'LADDER-FAIL-09e: 第 2 页首行 = (%, %)，期望 (pgtest-3, 300) → 分页不连续', v_first_uid, v_first_sc;
  END IF;
  RAISE NOTICE 'LADDER-PASS-09: limit 钳制（9999→5 行 / 0→1 / -7→1）+ keyset 连续（第1页末=(400,pgtest-2) < 第2页首=(300,pgtest-3)）';

  ---------------------------------------------------------------------------
  -- 4.10 上榜开关：smallint 主版本 + boolean 兼容重载 双入口都要能用
  ---------------------------------------------------------------------------
  SELECT count(*) INTO v_rows_a FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
  -- 🔴 字面量显式 ::smallint（int4→int2 是赋值级转换，函数解析不吃）
  PERFORM public.arco_set_ladder_visibility(0::smallint);
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(v_season) s WHERE s.game_uid = v_gu_a;
  IF v_n <> 0 THEN
    RAISE EXCEPTION 'LADDER-FAIL-10a: set_ladder_visibility(0) 后 A 仍在榜（命中 % 行，期望 0）', v_n;
  END IF;
  SELECT count(*) INTO v_rows_a2 FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
  IF v_rows_a2 <> v_rows_a THEN
    RAISE EXCEPTION 'LADDER-FAIL-10b: 下榜改变了行数（% → %，期望不变）', v_rows_a, v_rows_a2;
  END IF;
  PERFORM public.arco_set_ladder_visibility(1::smallint);
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(v_season) s WHERE s.game_uid = v_gu_a;
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-10c: set_ladder_visibility(1) 后 A 不在榜（命中 % 行，期望 1）', v_n;
  END IF;

  -- boolean 兼容重载：false 等价 0、true 等价 1（老 App 路径）
  PERFORM public.arco_set_ladder_visibility(false);
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(v_season) s WHERE s.game_uid = v_gu_a;
  IF v_n <> 0 THEN
    RAISE EXCEPTION 'LADDER-FAIL-10d: boolean 重载 false 未生效（A 仍在榜，命中 % 行，期望 0）', v_n;
  END IF;
  PERFORM public.arco_set_ladder_visibility(true);
  SELECT count(*) INTO v_n
    FROM public.arco_ladder_ranking(v_season) s WHERE s.game_uid = v_gu_a;
  IF v_n <> 1 THEN
    RAISE EXCEPTION 'LADDER-FAIL-10e: boolean 重载 true 未生效（A 不在榜，命中 % 行，期望 1）', v_n;
  END IF;

  -- 非法值必须被拒且消息带实际值
  v_ok := false;
  BEGIN
    PERFORM public.arco_set_ladder_visibility(7::smallint);
  EXCEPTION WHEN check_violation THEN
    v_ok := true;
    GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
    IF v_msg NOT LIKE '%7%' THEN
      RAISE EXCEPTION 'LADDER-FAIL-10f: 越界值 7 的异常消息未带实际值，实际: %', v_msg;
    END IF;
  END;
  IF NOT v_ok THEN
    RAISE EXCEPTION 'LADDER-FAIL-10f: p_visible=7（越界）竟然被接受';
  END IF;
  RAISE NOTICE 'LADDER-PASS-10: 上榜开关正确（smallint 0/1 + boolean 兼容重载 + 越界 7 被拒: %）', v_msg;

  ---------------------------------------------------------------------------
  -- 4.11 配额：本人行数 ≤ seasons + 4（沿用 v1）
  ---------------------------------------------------------------------------
  v_max := v_nseason + 4;
  SELECT count(*) INTO v_rows_a FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
  v_need := v_max - v_rows_a;
  IF v_need > 0 THEN
    FOR v_i IN 1..v_need LOOP
      PERFORM public.arco_submit_ladder_score('__ladder_q_' || v_i, 100 + v_i);
    END LOOP;
  END IF;
  SELECT count(*) INTO v_n FROM public.arco_ladder_scores s WHERE s.game_uid = v_gu_a;
  IF v_n <> v_max THEN
    RAISE EXCEPTION 'LADDER-FAIL-11a: 配额边界前 A 有 % 行（期望恰好 % = seasons % + 4）', v_n, v_max, v_nseason;
  END IF;
  v_ok := false;
  BEGIN
    PERFORM public.arco_submit_ladder_score('__ladder_q_over', 777);
  EXCEPTION WHEN check_violation THEN
    v_ok := true;
    GET STACKED DIAGNOSTICS v_msg = MESSAGE_TEXT;
  END;
  IF NOT v_ok THEN
    RAISE EXCEPTION 'LADDER-FAIL-11b: A 超过 % 行（= seasons % + 4）仍被接受', v_max;
  END IF;
  RAISE NOTICE 'LADDER-PASS-11: 配额闸生效（seasons % + 4 = %，第 % 行被拒）', v_nseason, v_max, v_max + 1;
END $t$;


-- ----------------------------------------------------------------------------
-- §4.99 试跑收尾
--   🔴 试跑（整文件单事务执行）到此为止：**ROLLBACK** ⇒ §1–§4 全部净零。
--   🔴 正式应用时：**不要执行本行**（只取 §1–§3，提交）。
-- ----------------------------------------------------------------------------
ROLLBACK;


-- ============================================================================
-- §5 回滚段（逐条取消注释执行）
--
-- §5.1 精确回滚到 v1 语义（保留数据，只把 visible 变回 boolean）
--   ⚠️ 会把 CHECK 约束先摘掉再转类型；转回 boolean 后 visible 的 0/1 值原样保留
--      （PG 自动把 smallint 值转 boolean，非 0 即 true —— 由于 CHECK 保证只有 0/1，
--       转换是无损的）。
--   ⚠️ §2.2 的 boolean 重载在回滚后与 v1 的主版本语义重复，**保留即可**（回滚不摘）。
-- ============================================================================
-- DROP CONSTRAINT IF EXISTS public.arco_ladder_scores_visible_chk;
-- DROP INDEX IF EXISTS public.arco_ladder_scores_season_score_idx;
-- ALTER TABLE public.arco_ladder_scores ALTER COLUMN visible DROP DEFAULT;
-- ALTER TABLE public.arco_ladder_scores ALTER COLUMN visible DROP NOT NULL;
-- ALTER TABLE public.arco_ladder_scores
--   ALTER COLUMN visible TYPE boolean USING (visible <> 0);
-- ALTER TABLE public.arco_ladder_scores ALTER COLUMN visible SET DEFAULT true;
-- ALTER TABLE public.arco_ladder_scores ALTER COLUMN visible SET NOT NULL;
-- CREATE INDEX arco_ladder_scores_season_score_idx
--   ON public.arco_ladder_scores (season_key, score DESC, game_uid) WHERE visible;
-- -- 恢复 v1 的三个 RPC 定义：直接把 .agent_work/ladder.sql 的 §3 段（CREATE OR REPLACE 三段）
-- --   逐条重跑一遍即可（签名一致，无需 DROP）。

-- ============================================================================
-- §5.2 兼容重载下线（App 全量升级后，见 §2.2「下线条件」三条全满足时）
-- ============================================================================
-- REVOKE EXECUTE ON FUNCTION public.arco_set_ladder_visibility(boolean) FROM PUBLIC;
-- REVOKE EXECUTE ON FUNCTION public.arco_set_ladder_visibility(boolean) FROM authenticated;
-- DROP FUNCTION IF EXISTS public.arco_set_ladder_visibility(boolean);

-- ============================================================================
-- §6 只读核对段（可在 §4 的 ROLLBACK 之后单独执行；纯 SELECT，不写任何东西）
--   期望：visible=smallint / default=1 / idx_pred 含 visible = 1 / func=4（3 RPC + 1 兼容重载）
--         policy_all=1 / policy_write=0
-- ============================================================================
SELECT c.data_type AS visible_type,
       c.column_default AS visible_default,
       c.is_nullable AS visible_nullable
  FROM information_schema.columns c
 WHERE c.table_schema = 'public' AND c.table_name = 'arco_ladder_scores'
   AND c.column_name = 'visible';

SELECT pg_get_indexdef(i.indexrelid) AS index_def
  FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
 WHERE c.relname = 'arco_ladder_scores_season_score_idx'
   AND i.indrelid = 'public.arco_ladder_scores'::regclass;

SELECT conname, pg_get_constraintdef(oid) AS def
  FROM pg_constraint
 WHERE conrelid = 'public.arco_ladder_scores'::regclass
 ORDER BY conname;

SELECT 'table' AS what, count(*) AS n FROM pg_class WHERE relname = 'arco_ladder_scores'
UNION ALL SELECT 'index', count(*) FROM pg_indexes WHERE indexname = 'arco_ladder_scores_season_score_idx'
UNION ALL SELECT 'policy_all', count(*) FROM pg_policies WHERE tablename = 'arco_ladder_scores'
UNION ALL SELECT 'policy_write', count(*) FROM pg_policies
             WHERE tablename = 'arco_ladder_scores' AND policyname <> 'arco_ladder_scores_read'
UNION ALL SELECT 'func', count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
             WHERE n.nspname = 'public' AND p.proname IN
               ('arco_submit_ladder_score','arco_set_ladder_visibility','arco_ladder_ranking');

SELECT p.proname,
       pg_get_function_identity_arguments(p.oid) AS args
  FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
 WHERE n.nspname = 'public' AND p.proname LIKE 'arco%ladder%'
 ORDER BY 1, 2;

SELECT count(*) AS rows_ladder, min(visible) AS min_visible, max(visible) AS max_visible
  FROM public.arco_ladder_scores;
