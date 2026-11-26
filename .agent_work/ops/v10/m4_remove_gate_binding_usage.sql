-- v10.1 M4 · B 方案（2026-11-19 用户批准「全部批准」）
-- 1) 天梯 RPC 恢复无闸版（与线上 v9.2 逐字一致，见 rollback_m2_ladder_gate.sql）
-- 2) 删除绑定信任链（admin RPC ×2 + 表）
-- 3) 删除 usage 统计链（bump ×2 + report + 表）
-- 保留：arco_client_events + arco_client_event_bump（明文 uid、无限频盐、90 天清理）
-- 前置：表数据已导出（547 行 usage / 6 行 binding），DDL 已归档
--        archived_usage_functions.json / archived_tables_meta.json
-- A13 纪律：先核对行数，再删；任何不符即整体回滚。

BEGIN;

DO $$
DECLARE
  v_binding bigint;
  v_usage bigint;
BEGIN
  SELECT count(*) INTO v_binding FROM public.arco_auth_binding;
  SELECT count(*) INTO v_usage FROM public.arco_usage_daily;
  IF v_binding <> 6 THEN
    RAISE EXCEPTION 'M4 abort: arco_auth_binding rows=% (expected 6)', v_binding;
  END IF;
  IF v_usage <> 547 THEN
    RAISE EXCEPTION 'M4 abort: arco_usage_daily rows=% (expected 547)', v_usage;
  END IF;
  RAISE NOTICE 'M4 guard ok: binding=% usage=%', v_binding, v_usage;
END $$;

-- ── 1) 天梯 RPC：恢复无闸版（v9.2）────────────────────────────────────────────
CREATE OR REPLACE FUNCTION public.arco_submit_ladder_score(p_season text, p_score bigint)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
  v_sub text; v_uid text; v_nseason bigint; v_max bigint; v_have bigint; v_total bigint;
  v_last_play bigint; v_upd timestamptz; v_start bigint; v_end bigint; v_ended boolean;
  v_base bigint; v_n bigint; v_hi bigint; v_lo bigint; v_final bigint;
BEGIN
  v_sub := current_setting('request.jwt.claims', true)::json->>'sub';
  IF v_sub IS NULL OR v_sub = '' THEN
    RAISE EXCEPTION 'ladder: no jwt claims' USING ERRCODE = 'insufficient_privilege';
  END IF;

  v_uid := substring(v_sub from 2);
  IF v_uid !~ '^[0-9]{6,12}$' THEN
    RAISE EXCEPTION 'ladder: bad sub %', v_sub USING ERRCODE = 'insufficient_privilege';
  END IF;

  p_season := CASE WHEN position('-' in coalesce(p_season, '')) > 0
                   THEN split_part(p_season, '-', 1) ELSE p_season END;
  IF p_season IS NULL OR p_season !~ '^[0-9]+\.[0-9]{1,3}$' THEN
    RAISE EXCEPTION 'ladder: bad season key %', coalesce(p_season,'NULL') USING ERRCODE = 'check_violation';
  END IF;
  IF p_score IS NULL OR p_score < 0 OR p_score > 1000000 THEN
    RAISE EXCEPTION 'ladder: score out of range: %', p_score USING ERRCODE = 'check_violation';
  END IF;

  SELECT coalesce(s.whole_start, s.play_start), coalesce(s.whole_end, s.play_end)
    INTO v_start, v_end FROM public.arco_seasons s WHERE s.season_key = p_season;
  IF v_start IS NULL OR v_end IS NULL THEN
    RAISE EXCEPTION 'ladder: unknown season %', p_season USING ERRCODE = 'check_violation';
  END IF;
  v_ended := extract(epoch from now())::bigint > v_end;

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

  SELECT l.score INTO v_base
    FROM public.arco_ladder_scores l
    JOIN public.arco_seasons s2 ON s2.season_key = l.season_key
   WHERE l.game_uid = v_uid AND coalesce(s2.whole_start, s2.play_start) < v_start
   ORDER BY coalesce(s2.whole_start, s2.play_start) DESC LIMIT 1;
  v_base := coalesce(public.arco_inherited_start_score(v_base), 0);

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
     SET score = CASE WHEN v_ended THEN greatest(s.score, EXCLUDED.score) ELSE EXCLUDED.score END,
         verified_play_at = CASE WHEN v_ended THEN greatest(s.verified_play_at, EXCLUDED.verified_play_at) ELSE EXCLUDED.verified_play_at END,
         verified_score   = CASE WHEN v_ended THEN greatest(s.score, EXCLUDED.score) ELSE EXCLUDED.score END,
         updated_at       = GREATEST(s.updated_at, EXCLUDED.updated_at);
END $function$;

-- ── 2) 绑定信任链：admin RPC → 表 ────────────────────────────────────────────
DROP FUNCTION IF EXISTS public.arco_admin_verify_binding(text);
DROP FUNCTION IF EXISTS public.arco_admin_revoke_binding(text);
DROP TABLE IF EXISTS public.arco_auth_binding;

-- ── 3) usage 统计链：函数 → 表 ──────────────────────────────────────────────
DROP FUNCTION IF EXISTS public.arco_usage_bump(text, text, text, text);
DROP FUNCTION IF EXISTS public.arco_usage_bump(text, text, text, text, text);
DROP FUNCTION IF EXISTS public.arco_usage_report(integer);
DROP TABLE IF EXISTS public.arco_usage_daily;

COMMIT;
