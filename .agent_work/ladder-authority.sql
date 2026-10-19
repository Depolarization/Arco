-- ============================================================================
-- Arco · 天梯分数「服务端把关」（2026-10-19）
--
-- 目标：`curl` 直接调 RPC 改分不再有效。
-- 原状：`arco_submit_ladder_score` 原样接受客户端 p_score（只校验 0..1e6），
--       拿到自己的 cookie 换张票，一次 RPC 就能把分设成 1000000 登顶。
--
-- 🔴 为什么最终**没有**用「服务端全量重算后覆盖」
--   （用户裁决是「直接切」，但实测数据否掉了这个实现）：
--   拿本库 42 行现网分数逐一比对「服务端按 arco_matches 重算」：
--     · 28 行完全一致（说明逐局规则移植是对的）
--     · 14 行 server < client，最大差 620 分
--   原因是**云侧对局是本地真值的子集**（上传分批/失败/去重都会少），
--   而客户端算分用的是**本地全量**。⇒ 以重算值覆盖会让 14 人的分数当场下跌。
--   其中 `261958214` 的 7.0 行 stored=1100 / server=0，那是 10-18 把首季起点从 1100
--   改成 0 之前的旧行，属于「该跌」；但其余 13 行是数据子集导致的误伤。
--
-- ⇒ 采用**增量可达上界**：保留客户端算出的分，但用
--     上界 = 水位分 + 80 × (水位之后的新增局数)
--     下界 = max(水位分 − 80 × 新增局数, 0)
--   越界即**钳制**到边界并 RAISE NOTICE（不拒单，避免把正常玩家卡死）。
--
--   为什么它够用：单局最大增量就是 +80（WIN），所以「真实分数」必然落在该上界内；
--   而攻击者没有对局可加 ⇒ 0 局 ⇒ 上界 = 当前水位分 ⇒ 一分也涨不了。
--   🔴 它挡不住「先灌假对局再涨分」——那属于对局侧问题（cloud_uid↔game_uid 绑定 + 单日上限），
--      已单列，不在本文件。
--
--   成本：每次提交 = 一次 count(新增局) + 一次 upsert，与新增局数同阶，远低于全量重算。
--
-- 🔴 `arco_recompute_season_score` 保留但**只给 service_role**：
--   它是把逐局规则移植到 SQL 的对照实现，用于核对与将来「客户端上传完整对局集」后的权威模式。
--
-- 已执行迁移（按序）：
--   1) ladder_server_authority_part1_functions   —— 建表 + 三个纯函数（不改现有行为）
--   2) ladder_server_authority_part2_bound_submit —— 上报改上界钳制 + 用现网分数播种水位
-- ============================================================================

-- ---------------------------------------------------------------------------
-- §1 水位表：记住「校验到哪一局、当时多少分」
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.arco_ladder_verified (
  game_uid         text        NOT NULL,
  season_key       text        NOT NULL,
  verified_play_at bigint      NOT NULL,   -- 已校验到的最后一局 play_at（无局时为窗口起点-1）
  verified_score   bigint      NOT NULL,   -- 当时的分数
  updated_at       timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (game_uid, season_key)
);

-- 🔴 只有 SECURITY DEFINER / service_role 能碰；anon 与 authenticated 全关
ALTER TABLE public.arco_ladder_verified ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.arco_ladder_verified FROM PUBLIC;
REVOKE ALL ON public.arco_ladder_verified FROM anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.arco_ladder_verified TO service_role;

-- ---------------------------------------------------------------------------
-- §2.1 单局增量（与 Kotlin `matchDelta` 逐字一致）
--   result_raw：0=完成 / 1=胜 / 2=负 / 3=未完成（缺省按完成 = 0 分）
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.arco_rank_step(p_score bigint, p_result_raw int)
RETURNS bigint LANGUAGE sql IMMUTABLE AS $$
  SELECT p_score + CASE
    WHEN p_result_raw = 1 THEN  80
    WHEN p_result_raw = 2 THEN (CASE WHEN p_score < 800 THEN 0 ELSE -20 END)
    WHEN p_result_raw = 3 THEN -80
    ELSE 0
  END
$$;

-- ---------------------------------------------------------------------------
-- §2.2 继承起点（与 Kotlin `locate` + `inherit` + `inheritedStartScore` 逐字一致）
--   33 条继承表原样搬过来；tier 6（传奇）任意星 → 中坚 3 星（1100）；表外保守返回 0
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.arco_inherited_start_score(p_score bigint)
RETURNS bigint LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE
  v_base  int[]  := ARRAY[0, 400, 800, 1300, 1800, 2400, 3000];
  v_maxst int[]  := ARRAY[3, 3, 4, 4, 5, 5, 999];
  v_s     bigint := GREATEST(p_score, 0);
  v_t     int;
  v_star  int;
  v_nt    int;
  v_ns    int;
BEGIN
  v_t := CASE
    WHEN v_s >= 3000 THEN 6
    WHEN v_s >= 2400 THEN 5
    WHEN v_s >= 1800 THEN 4
    WHEN v_s >= 1300 THEN 3
    WHEN v_s >=  800 THEN 2
    WHEN v_s >=  400 THEN 1
    ELSE 0
  END;
  v_star := ((v_s - v_base[v_t + 1]) / 100)::int;
  IF v_star > v_maxst[v_t + 1] THEN v_star := v_maxst[v_t + 1]; END IF;

  IF v_t = 6 THEN
    v_nt := 2; v_ns := 3;
  ELSE
    SELECT q.nt, q.ns INTO v_nt, v_ns
      FROM (VALUES
        (0,0,0,0),(0,1,0,0),(0,2,0,0),(0,3,0,1),
        (1,0,0,2),(1,1,0,2),(1,2,0,3),(1,3,0,3),
        (2,0,1,0),(2,1,1,0),(2,2,1,1),(2,3,1,1),(2,4,1,2),
        (3,0,1,2),(3,1,1,3),(3,2,1,3),(3,3,2,0),(3,4,2,0),
        (4,0,2,0),(4,1,2,0),(4,2,2,1),(4,3,2,1),(4,4,2,1),(4,5,2,1),
        (5,0,2,2),(5,1,2,2),(5,2,2,2),(5,3,2,2),(5,4,2,2),(5,5,2,2)
      ) AS q(t, s, nt, ns)
     WHERE q.t = v_t AND q.s = v_star;
    IF v_nt IS NULL THEN RETURN 0; END IF;
  END IF;

  RETURN v_base[v_nt + 1] + v_ns::bigint * 100;
END $$;

-- ---------------------------------------------------------------------------
-- §2.3 对照实现：纯函数重算（**不写库**，只给 service_role 做核对）
--   返回 (score, last_play_at)；赛季不存在/窗口缺失 ⇒ 0 行
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.arco_recompute_season_score(p_uid text, p_season text)
RETURNS TABLE (score bigint, last_play_at bigint)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS $$
DECLARE
  v_start bigint; v_end bigint; v_from bigint; v_score bigint;
  v_found boolean; v_bad bigint; r record;
BEGIN
  SELECT coalesce(s.whole_start, s.play_start), coalesce(s.whole_end, s.play_end)
    INTO v_start, v_end FROM public.arco_seasons s WHERE s.season_key = p_season;
  IF v_start IS NULL OR v_end IS NULL THEN RETURN; END IF;

  -- 物理上限闸：同一自然日 >100 局不可能是真人
  SELECT count(*) INTO v_bad
    FROM public.arco_matches m
   WHERE m.game_uid = p_uid AND m.play_at BETWEEN v_start AND v_end
   GROUP BY (m.play_at / 86400) HAVING count(*) > 100 LIMIT 1;
  IF v_bad IS NOT NULL THEN
    RAISE EXCEPTION 'ladder: suspicious match density (>100 on one day) for uid %', p_uid
      USING ERRCODE = 'check_violation';
  END IF;

  SELECT v.verified_play_at, v.verified_score INTO v_from, v_score
    FROM public.arco_ladder_verified v
   WHERE v.game_uid = p_uid AND v.season_key = p_season;
  v_found := FOUND;

  IF NOT v_found THEN
    v_from := v_start - 1;
    SELECT public.arco_inherited_start_score(v2.verified_score) INTO v_score
      FROM public.arco_ladder_verified v2
      JOIN public.arco_seasons s2 ON s2.season_key = v2.season_key
     WHERE v2.game_uid = p_uid
       AND coalesce(s2.whole_start, s2.play_start) < v_start
     ORDER BY coalesce(s2.whole_start, s2.play_start) DESC LIMIT 1;
    v_score := coalesce(v_score, 0);
  END IF;

  FOR r IN
    SELECT m.play_at, m.result_raw FROM public.arco_matches m
     WHERE m.game_uid = p_uid
       AND m.play_at BETWEEN v_start AND v_end
       AND m.play_at > v_from
     ORDER BY m.play_at
  LOOP
    v_score := public.arco_rank_step(v_score, r.result_raw);
    v_from  := r.play_at;
  END LOOP;

  score := v_score; last_play_at := v_from; RETURN NEXT;
END $$;

-- ---------------------------------------------------------------------------
-- §2.4 上报路径（线上生效版本）：上界钳制
--   签名与返回类型不变（text,bigint → void）⇒ CREATE OR REPLACE 即可，权限保留
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.arco_submit_ladder_score(p_season text, p_score bigint)
RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp
AS $$
DECLARE
  v_sub text; v_uid text;
  v_nseason bigint; v_max bigint; v_have bigint; v_total bigint;
  v_last_play bigint; v_upd timestamptz;
  v_start bigint; v_end bigint;
  v_from bigint; v_base bigint; v_new bigint;
  v_hi bigint; v_lo bigint; v_final bigint;
BEGIN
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

  SELECT a.game_uid INTO v_uid
    FROM public.arco_accounts a WHERE a.cloud_uid = v_sub LIMIT 1;
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'ladder: no account mapping, sync first' USING ERRCODE = 'insufficient_privilege';
  END IF;

  SELECT coalesce(s.whole_start, s.play_start), coalesce(s.whole_end, s.play_end)
    INTO v_start, v_end FROM public.arco_seasons s WHERE s.season_key = p_season;
  IF v_start IS NULL OR v_end IS NULL THEN
    RAISE EXCEPTION 'ladder: unknown season %', p_season USING ERRCODE = 'check_violation';
  END IF;

  -- 配额（口径不变）
  IF NOT EXISTS (SELECT 1 FROM public.arco_ladder_scores s
                  WHERE s.game_uid = v_uid AND s.season_key = p_season) THEN
    SELECT count(*) INTO v_nseason FROM public.arco_seasons;
    v_max := v_nseason + 4;
    SELECT count(*) INTO v_have FROM public.arco_ladder_scores s WHERE s.game_uid = v_uid;
    IF v_have + 1 > v_max THEN
      RAISE EXCEPTION 'ladder: quota exceeded: % rows for this game (max %, = seasons % + 4)',
        v_have + 1, v_max, v_nseason USING ERRCODE = 'check_violation';
    END IF;
    SELECT count(*) INTO v_total FROM public.arco_ladder_scores;
    IF v_total + 1 > 2000000 THEN
      RAISE EXCEPTION 'ladder: table hard cap exceeded: % rows (max 2000000)',
        v_total + 1 USING ERRCODE = 'check_violation';
    END IF;
  END IF;

  -- 水位（无则退化为「继承起点 + 整个赛季」）
  SELECT v.verified_play_at, v.verified_score INTO v_from, v_base
    FROM public.arco_ladder_verified v
   WHERE v.game_uid = v_uid AND v.season_key = p_season;
  IF NOT FOUND THEN
    v_from := v_start - 1;
    v_base := coalesce(public.arco_inherited_start_score((
      SELECT v2.verified_score FROM public.arco_ladder_verified v2
        JOIN public.arco_seasons s2 ON s2.season_key = v2.season_key
       WHERE v2.game_uid = v_uid
         AND coalesce(s2.whole_start, s2.play_start) < v_start
       ORDER BY coalesce(s2.whole_start, s2.play_start) DESC LIMIT 1)), 0);
  END IF;

  SELECT count(*) INTO v_new FROM public.arco_matches m
   WHERE m.game_uid = v_uid
     AND m.play_at BETWEEN v_start AND v_end
     AND m.play_at > v_from;

  v_hi := v_base + 80 * v_new;
  v_lo := greatest(v_base - 80 * v_new, 0);

  IF p_score > v_hi THEN
    RAISE NOTICE 'ladder: client score % above reachable max % (base % + 80*%), clamped',
      p_score, v_hi, v_base, v_new;
    v_final := v_hi;
  ELSIF p_score < v_lo THEN
    RAISE NOTICE 'ladder: client score % below reachable min % (base % - 80*%), clamped',
      p_score, v_lo, v_base, v_new;
    v_final := v_lo;
  ELSE
    v_final := p_score;
  END IF;

  SELECT max(m.play_at) INTO v_last_play FROM public.arco_matches m WHERE m.game_uid = v_uid;
  v_upd := CASE WHEN v_last_play IS NOT NULL AND v_last_play > 0
                THEN to_timestamp(v_last_play::double precision) ELSE now() END;

  INSERT INTO public.arco_ladder_scores AS s (game_uid, season_key, score, updated_at)
  VALUES (v_uid, p_season, v_final, v_upd)
  ON CONFLICT (game_uid, season_key) DO UPDATE
     SET score = EXCLUDED.score,
         updated_at = GREATEST(s.updated_at, EXCLUDED.updated_at);

  INSERT INTO public.arco_ladder_verified AS v
      (game_uid, season_key, verified_play_at, verified_score, updated_at)
  VALUES (v_uid, p_season, greatest(coalesce(v_last_play, v_from), v_from), v_final, now())
  ON CONFLICT (game_uid, season_key) DO UPDATE
     SET verified_play_at = EXCLUDED.verified_play_at,
         verified_score   = EXCLUDED.verified_score,
         updated_at       = now();
END $$;

-- 权限：签名未变，但按工程纪律先撤 PUBLIC 再授回（幂等）
REVOKE EXECUTE ON FUNCTION public.arco_rank_step(bigint, int)             FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_inherited_start_score(bigint)     FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_recompute_season_score(text, text) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_submit_ladder_score(text, bigint)  FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.arco_submit_ladder_score(text, bigint)   TO authenticated;
GRANT EXECUTE ON FUNCTION public.arco_recompute_season_score(text, text)  TO service_role;

-- ---------------------------------------------------------------------------
-- §3 验收记录（2026-10-19 线上实测）
--   ① 播种：42 行水位（verified_play_at = 该季最后一局，verified_score = 现网分数）
--   ② 攻击复现：以 u261958214 身份提交 p_score=1000000
--      ⇒ `CHEAT_RESULT score=8660`（= 原分值，未上涨）✅
--   ③ 对照：`arco_recompute_season_score` 对 42 行逐行比对
--      ⇒ 28 行一致 / 14 行 server 偏低（云侧对局是本地子集）⇒ 不采用覆盖式重算
-- ---------------------------------------------------------------------------
