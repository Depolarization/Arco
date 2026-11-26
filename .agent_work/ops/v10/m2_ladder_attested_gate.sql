-- v10 M2 · 天梯咽喉闸（2026-11-19 用户批准，D1=直接拒绝）
-- attested（JWT av=1）会话禁止提交榜分：伪造 sub 的唯一高额收益面被封死。
-- 除新增 DECLARE v_av 与头部闸门外，与线上 v9.2 版逐字一致。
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
  v_av int;
BEGIN
  v_sub := current_setting('request.jwt.claims', true)::json->>'sub';
  IF v_sub IS NULL OR v_sub = '' THEN
    RAISE EXCEPTION 'ladder: no jwt claims' USING ERRCODE = 'insufficient_privilege';
  END IF;

  v_uid := substring(v_sub from 2);
  IF v_uid !~ '^[0-9]{6,12}$' THEN
    RAISE EXCEPTION 'ladder: bad sub %', v_sub USING ERRCODE = 'insufficient_privilege';
  END IF;

  -- 🔴 v10 天梯咽喉闸（2026-11-19 用户批准）：attested（客户端证据自证）会话不得提交榜分。
  --    伪造 sub 的收益 = 抬高钳位上界操纵榜单；闸后该收益归零。verified（服务端上游验证过）会话 av 缺省 0，行为不变。
  v_av := coalesce((current_setting('request.jwt.claims', true)::json->>'av')::int, 0);
  IF v_av = 1 THEN
    RAISE EXCEPTION 'ladder: attested session' USING ERRCODE = 'insufficient_privilege';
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
