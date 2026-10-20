-- 2026-10-20 · 提交分数的上界口径修正（水位增量 → 该赛季全量对局）
--
-- 背景（实测事故）：161220382 客户端算出 9860，但云端永久停在 880。
-- 原因：旧实现的上界 = 水位分 + 80 × 「水位之后的对局数」。
--       重算把水位推到最后一局后，增量恒为 0 ⇒ 上界=下界=880，
--       客户端补传历史对局、重算出正确分数后**仍会被钳回 880**（静默成功、数值不变）。
--
-- 修法：上界/下界改为按「该赛季全部对局数」计算：
--       hi = inherited_base + 80 × n_all，lo = max(inherited_base − 80 × n_all, 0)
-- 安全性不降：仍然是「每局最多 +80」，只是不再把历史对局排除在外；
--             没有对应对局支撑的分数依然写不进来。
--
-- 实测：
--   161220382（云端 54 局）提交 9860 ⇒ 落在 4320（上界），不再是 880；
--   要真正达到 9860 需云端至少 124 局（9860/80），等其客户端补传后自动成立。
--   261958214（417 局）提交 8660 ⇒ 原值接受（上界 34260）。
--
-- 说明：`verified_play_at` / `verified_score` 仍照常写入，作为观测字段保留，
--       但**不再参与上界计算**——它一旦推到最新一局就会锁死分数，这正是本 bug 的根源。

CREATE OR REPLACE FUNCTION public.arco_submit_ladder_score(p_season text, p_score bigint)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path TO 'public','pg_temp' AS $fn$
DECLARE
  v_sub text; v_uid text; v_nseason bigint; v_max bigint; v_have bigint; v_total bigint;
  v_last_play bigint; v_upd timestamptz; v_start bigint; v_end bigint;
  v_base bigint; v_n bigint; v_hi bigint; v_lo bigint; v_final bigint;
BEGIN
  v_sub := current_setting('request.jwt.claims', true)::json->>'sub';
  IF v_sub IS NULL OR v_sub = '' THEN
    RAISE EXCEPTION 'ladder: no jwt claims' USING ERRCODE = 'insufficient_privilege';
  END IF;
  IF p_season IS NULL OR p_season !~ '^[0-9]+\.[0-9]{1,3}$' THEN
    RAISE EXCEPTION 'ladder: bad season key %', coalesce(p_season,'NULL') USING ERRCODE = 'check_violation';
  END IF;
  IF p_score IS NULL OR p_score < 0 OR p_score > 1000000 THEN
    RAISE EXCEPTION 'ladder: score out of range: %', p_score USING ERRCODE = 'check_violation';
  END IF;

  SELECT a.game_uid INTO v_uid FROM public.arco_accounts a WHERE a.cloud_uid = v_sub LIMIT 1;
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'ladder: no account mapping, sync first' USING ERRCODE = 'insufficient_privilege';
  END IF;

  SELECT coalesce(s.whole_start, s.play_start), coalesce(s.whole_end, s.play_end)
    INTO v_start, v_end FROM public.arco_seasons s WHERE s.season_key = p_season;
  IF v_start IS NULL OR v_end IS NULL THEN
    RAISE EXCEPTION 'ladder: unknown season %', p_season USING ERRCODE = 'check_violation';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM public.arco_ladder_scores s WHERE s.game_uid = v_uid AND s.season_key = p_season) THEN
    SELECT count(*) INTO v_nseason FROM public.arco_seasons;
    v_max := v_nseason + 4;
    SELECT count(*) INTO v_have FROM public.arco_ladder_scores s WHERE s.game_uid = v_uid;
    IF v_have + 1 > v_max THEN
      RAISE EXCEPTION 'ladder: quota exceeded: % rows (max %)', v_have + 1, v_max USING ERRCODE = 'check_violation';
    END IF;
    SELECT count(*) INTO v_total FROM public.arco_ladder_scores;
    IF v_total + 1 > 2000000 THEN
      RAISE EXCEPTION 'ladder: table hard cap exceeded: %', v_total + 1 USING ERRCODE = 'check_violation';
    END IF;
  END IF;

  -- 🔴 起点分：上一赛季末分按官方继承规则折算（与 `arco_rebuild_ladder_all` 同一口径）。
  SELECT l.score INTO v_base
    FROM public.arco_ladder_scores l
    JOIN public.arco_seasons s2 ON s2.season_key = l.season_key
   WHERE l.game_uid = v_uid AND coalesce(s2.whole_start, s2.play_start) < v_start
   ORDER BY coalesce(s2.whole_start, s2.play_start) DESC LIMIT 1;
  v_base := coalesce(public.arco_inherited_start_score(v_base), 0);

  -- 🔴 关键：用该赛季**全部**对局数定上下界（不是水位之后的增量）。
  SELECT count(*) INTO v_n FROM public.arco_matches m
   WHERE m.game_uid = v_uid AND m.play_at BETWEEN v_start AND v_end;

  v_hi := v_base + 80 * v_n;
  v_lo := greatest(v_base - 80 * v_n, 0);

  IF p_score > v_hi THEN
    RAISE NOTICE 'ladder: client % above max % (base % + 80*% matches), clamped', p_score, v_hi, v_base, v_n;
    v_final := v_hi;
  ELSIF p_score < v_lo THEN
    RAISE NOTICE 'ladder: client % below min % (base % - 80*% matches), clamped', p_score, v_lo, v_base, v_n;
    v_final := v_lo;
  ELSE
    v_final := p_score;
  END IF;

  SELECT max(m.play_at) INTO v_last_play FROM public.arco_matches m WHERE m.game_uid = v_uid;
  v_upd := CASE WHEN v_last_play IS NOT NULL AND v_last_play > 0 THEN to_timestamp(v_last_play::double precision) ELSE now() END;

  INSERT INTO public.arco_ladder_scores AS s (game_uid, season_key, score, verified_play_at, verified_score, updated_at)
  VALUES (v_uid, p_season, v_final, greatest(coalesce(v_last_play, v_start - 1), v_start - 1), v_final, v_upd)
  ON CONFLICT (game_uid, season_key) DO UPDATE
     SET score            = EXCLUDED.score,
         verified_play_at = EXCLUDED.verified_play_at,
         verified_score   = EXCLUDED.verified_score,
         updated_at       = GREATEST(s.updated_at, EXCLUDED.updated_at);
END $fn$;
