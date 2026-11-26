-- ============================================================
-- hardening-2026-10-31 · 外部逆向评估后的 P0 加固
-- 依据：docs/ARCO-逆向评估与前后端加固方案-2026-10-31.md §7
-- 执行方式：Supabase Management API 逐条执行（真 PG 控制台同义）
-- 顺序：B7 → B1 → B1.5+B3a → B2 → B4b → 验收（负向测试在事务内 ROLLBACK）
-- 回滚：见每节末尾；B1/B4b 可用 ALTER POLICY 改回；B7 可 GRANT 回 PUBLIC；
--       B2 的触发器 DROP TRIGGER 即可，revoke 可 REVOKE 反向 GRANT。
-- ============================================================


-- ============================================================
-- B7 · 收回 arco_rebuild_ladder_all 的 EXECUTE（匿名可写全表的唯一路径）
-- ============================================================
REVOKE EXECUTE ON FUNCTION public.arco_rebuild_ladder_all() FROM PUBLIC, anon, authenticated;
GRANT  EXECUTE ON FUNCTION public.arco_rebuild_ladder_all() TO service_role;
-- 回滚：GRANT EXECUTE ON FUNCTION public.arco_rebuild_ladder_all() TO PUBLIC;


-- ============================================================
-- B1 · game_uid 必须等于签名 sub 的 uid（关闭跨用户数据注入）
-- 存量实测：matches 8106/8106、level_stats 177/177、accounts 34/34 均满足
--          game_uid = substring(cloud_uid from 2) ⇒ 不影响历史行与正常客户端
-- ============================================================
ALTER POLICY arco_matches_insert_own ON public.arco_matches
  WITH CHECK (
    cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub')
    AND game_uid = substring((current_setting('request.jwt.claims', true)::json->>'sub') from 2)
  );

ALTER POLICY arco_level_stats_insert_own ON public.arco_level_stats
  WITH CHECK (
    cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub')
    AND game_uid = substring((current_setting('request.jwt.claims', true)::json->>'sub') from 2)
  );

ALTER POLICY arco_accounts_insert_own ON public.arco_accounts
  WITH CHECK (
    cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub')
    AND game_uid = substring((current_setting('request.jwt.claims', true)::json->>'sub') from 2)
  );
-- 回滚：把各策略 WITH CHECK 改回仅 cloud_uid = sub。


-- ============================================================
-- B1.5 + B3a · 天梯 RPC：uid 只取签名 sub；上限回到按对局数
--   B1.5 关闭映射劫持（arco_accounts 可被污染，LIMIT 1 会把写操作指向别人）
--   B3a  关闭单请求自涨分（旧上限 base ± 80×max(n, 天数×60)，7.1 第 38 天 = ±182,400）
-- 注：CREATE OR REPLACE 保留原 ACL / owner；三个函数体其余逻辑逐字保留。
-- ============================================================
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

  -- 🔴 2026-10-31 加固（B1.5）：uid 只从服务端签名的 sub 取。
  --    旧实现查 arco_accounts 且 LIMIT 1，映射可被任意登录用户污染 ⇒ 可改写他人天梯分。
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

  -- 🔴 2026-10-31 加固（B3a）：上限只认赛季内对局数，每局 80 分。
  --    旧值 greatest(v_n, v_days*60) 让"一局没打"也能按天线性涨分（7.1 第 38 天上限 ±182,400）。
  --    客户端在战绩落云后会补报一次（SyncOrchestrator），上传前的短暂钳低会被补报纠正。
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

CREATE OR REPLACE FUNCTION public.arco_set_ladder_visibility(p_visible smallint)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE v_sub text; v_uid text;
BEGIN
  v_sub := current_setting('request.jwt.claims', true)::json->>'sub';
  IF v_sub IS NULL OR v_sub = '' THEN
    RAISE EXCEPTION 'ladder: no jwt claims' USING ERRCODE = 'insufficient_privilege';
  END IF;
  -- 🔴 2026-10-31 加固（B1.5）：同上，uid 只取签名 sub。
  v_uid := substring(v_sub from 2);
  IF v_uid !~ '^[0-9]{6,12}$' THEN
    RAISE EXCEPTION 'ladder: bad sub %', v_sub USING ERRCODE = 'insufficient_privilege';
  END IF;
  IF p_visible IS NULL OR p_visible NOT IN (0,1) THEN
    RAISE EXCEPTION 'ladder: p_visible must be 0 (unlisted) or 1 (listed), got %', coalesce(p_visible::text,'NULL') USING ERRCODE = 'check_violation';
  END IF;
  UPDATE public.arco_ladder_scores s SET visible = p_visible WHERE s.game_uid = v_uid;
END $function$;

CREATE OR REPLACE FUNCTION public.arco_get_ladder_visibility()
 RETURNS TABLE(season_key text, visible smallint)
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE v_sub text; v_uid text; v_season text;
BEGIN
  v_sub := current_setting('request.jwt.claims', true)::json->>'sub';
  IF v_sub IS NULL OR v_sub = '' THEN
    RAISE EXCEPTION 'ladder: no jwt claims' USING ERRCODE = 'insufficient_privilege';
  END IF;
  -- 🔴 2026-10-31 加固（B1.5）：同上，uid 只取签名 sub。
  v_uid := substring(v_sub from 2);
  IF v_uid !~ '^[0-9]{6,12}$' THEN
    RAISE EXCEPTION 'ladder: bad sub %', v_sub USING ERRCODE = 'insufficient_privilege';
  END IF;
  SELECT s.season_key INTO v_season FROM public.arco_seasons s
   ORDER BY coalesce(s.whole_start, s.play_start) DESC LIMIT 1;
  IF v_season IS NULL THEN RETURN; END IF;
  RETURN QUERY
    SELECT v_season, l.visible FROM public.arco_ladder_scores l
     WHERE l.game_uid = v_uid AND l.season_key = v_season LIMIT 1;
END $function$;
-- 回滚：从 git 历史/本轮 transcript 取旧函数体重建（旧版 uid 走 arco_accounts LIMIT 1、上限含 v_days*60）。


-- ============================================================
-- B2 · 赛季表：客户端上行一律静默丢弃（不破坏已发布老客户端）
-- 为什么不是直接 REVOKE INSERT：uploadNew 里 seasons 与 matches 同批，403 会让
-- 整批上行失败、战绩永远不置 cloudSynced。触发器返回 NULL ⇒ 0 行、无错误。
-- service_role / postgres（运维种子、arco_admin_upsert_season）照常写入。
-- ============================================================
CREATE OR REPLACE FUNCTION public.arco_seasons_client_skip() RETURNS trigger
LANGUAGE plpgsql
AS $function$
BEGIN
  IF current_user IN ('authenticated', 'anon') THEN
    RETURN NULL;  -- 静默跳过：老客户端把赛季当普通上行，收不到错误
  END IF;
  RETURN NEW;
END $function$;

DROP TRIGGER IF EXISTS arco_seasons_client_skip ON public.arco_seasons;
CREATE TRIGGER arco_seasons_client_skip
  BEFORE INSERT ON public.arco_seasons
  FOR EACH ROW EXECUTE FUNCTION public.arco_seasons_client_skip();
-- 触发器按名称字母序触发：arco_seasons_client_skip 先于 trg_arco_seasons_guard，
-- 返回 NULL 后该行不再进入后续 BEFORE 触发器。

REVOKE UPDATE, DELETE ON public.arco_seasons FROM authenticated, anon;
REVOKE INSERT ON public.arco_seasons FROM anon;

REVOKE EXECUTE ON FUNCTION public.arco_seasons_client_skip() FROM PUBLIC, anon, authenticated;

COMMENT ON POLICY arco_seasons_insert ON public.arco_seasons IS
  '2026-10-31：客户端可发但被 arco_seasons_client_skip 触发器静默丢弃；写权实际只在 service_role。';
-- 回滚：DROP TRIGGER arco_seasons_client_skip ON public.arco_seasons; GRANT UPDATE/DELETE ... ;


-- ============================================================
-- B4b · 榜单"隐藏我"生效：visible=0 的行不再对 anon/他人可读
-- ============================================================
DROP POLICY IF EXISTS arco_ladder_scores_read ON public.arco_ladder_scores;
CREATE POLICY arco_ladder_scores_read_public ON public.arco_ladder_scores
  FOR SELECT TO anon USING (visible = 1);
CREATE POLICY arco_ladder_scores_read_self ON public.arco_ladder_scores
  FOR SELECT TO authenticated
  USING (visible = 1 OR game_uid = substring((current_setting('request.jwt.claims', true)::json->>'sub') from 2));
-- 回滚：DROP 两条新策略，重建 USING (true) 的 arco_ladder_scores_read。


-- ============================================================
-- 验收（只读；负向测试另在事务内执行并 ROLLBACK）
-- ============================================================
-- A. ACL：anon/authenticated 对 rebuild 必须 false，service_role 必须 true
-- SELECT has_function_privilege('anon','public.arco_rebuild_ladder_all()','EXECUTE'),
--        has_function_privilege('authenticated','public.arco_rebuild_ladder_all()','EXECUTE'),
--        has_function_privilege('service_role','public.arco_rebuild_ladder_all()','EXECUTE');
-- B. 策略文本：三张 insert 策略含 game_uid 绑定；ladder_scores 两条读策略
-- SELECT tablename,policyname,cmd,roles::text,qual,with_check FROM pg_policies
--  WHERE schemaname='public' AND tablename IN ('arco_matches','arco_level_stats','arco_accounts','arco_ladder_scores','arco_seasons') ORDER BY 1,2;
-- C. 函数体：submit 不含 arco_accounts、不含 v_days*60；三个函数都不含 LIMIT 1 反查


-- ============================================================
-- 执行日志（2026-10-31，Supabase Management API，逐节提交）
-- ============================================================
-- B7   ✅ 11:2x  anon=false / authenticated=false / service_role=true；另查「无函数内部调用 rebuild」⇒ 0 行
-- B1   ✅        pg_policies 三条 with_check 均含 game_uid = SUBSTRING(sub FROM 2)
-- B1.5 ✅        submit / set_visibility / get_visibility：refs_accounts=false，ACL 逐字保留
-- B3a  ✅        has_days_cap=false（greatest(n, days*60) 已消失）
-- B2   ✅        pg_trigger：arco_seasons_client_skip 排在 trg_arco_seasons_guard 之前；
--                role_table_grants：anon 只剩 SELECT，authenticated 只剩 SELECT+INSERT
-- B4b  ✅        两条读策略替换 USING(true) 成功
--
-- 负向测试（全部 BEGIN … ROLLBACK，测后计数不变：matches 8106 / level_stats 177 / accounts 34 /
--           seasons 2 / ladder_scores 55）：
--   1 A 写 game_uid=B 的对局        ⇒ 42501 RLS  ✔
--   2 A 写自己的对局（正向对照）     ⇒ 事务内 1 行，回滚无痕 ✔
--   3 A 插 (uA,B) 映射             ⇒ 42501 arco_accounts ✔
--   4 authenticated 插假赛季 9.9    ⇒ 不报错、0 行（老包兼容路径成立）✔
--   5 anon/authenticated 调 rebuild ⇒ 42501 permission denied ✔
--   6 0 局的新 uid 提交 1000000     ⇒ 落库 score=0 ✔
--   7 visible=0：anon 0 行 / 本人 1 行 / 他人 0 行 ✔
--   冒烟：arco_ladder_ranking('7.1',5) anon 5 行；arco_ladder_season_status('7.1') 完整；
--         arco_get_ladder_visibility() 返回 (7.1,1)
--
-- ⚠️ 偏离方案 §10「生产不做写测试」：无 staging，写类断言在生产事务内回滚完成。已在回执 §0 披露。
-- 回执：docs/ARCO-逆向加固-执行回执-2026-10-31.md
-- 回滚素材（改动前原文）：.agent_work/hardening-rollback-snapshot-1031.txt
