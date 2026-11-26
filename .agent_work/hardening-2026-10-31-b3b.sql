-- ============================================================================
-- Arco 云端加固 · 第二批（B3b 行级成本闸 + B7.2 权限卫生补漏）
-- 日期：2026-10-31　执行方式：`.agent_work/hardening_apply.py`（Supabase Management API）
-- 前提：第一批 B7/B1/B1.5/B3a/B2/B4b 已于同日上线，见 `hardening-2026-10-31.sql`
-- 回滚素材：本文件末尾 ROLLBACK 块（执行前的原定义，由只读审计抓取）
-- ============================================================================

-- ---------------------------------------------------------------------------
-- ① B3b：对局时刻的行级成本闸 —— 上行只接受 play_at ≤ now + 24h
-- ---------------------------------------------------------------------------
-- 设计口径（与方案 §7-B3b 一致）：
--   * 只拦「未来时间」，**不拦旧数据**：备份导入/长期未同步账号的历史行必须照常能传，
--     否则一条历史行就能把整个账号的上行链路打死（上行按批 all-or-nothing）。
--   * 落在 RLS 的 WITH CHECK 谓词上 ⇒ 逐行判定、无表扫描、不影响任何存量行。
--   * `service_role` 有 BYPASSRLS、表 owner 默认绕过 RLS ⇒ 运维/迁移路径不受此闸约束（有意保留）。
-- 执行前只读核实：`arco_matches` 共 8,106 行，`play_at > now` 的行 0 行，
--   `play_at` 为 NULL/≤0 的行 0 行，`max(play_at)` = 2026-10-30 17:36:56+00（早于 db now 约 12h）。
-- 🔴 策略名**不带 schema 限定**：`ALTER POLICY public.xxx ON public.arco_matches` 实测报
--    `42601 syntax error at or near "."`（PostgreSQL 的 ALTER POLICY 名称不接受限定形式）。
ALTER POLICY arco_matches_insert_own ON public.arco_matches
  WITH CHECK (
    (cloud_uid = ((current_setting('request.jwt.claims'::text, true))::json ->> 'sub'::text))
    AND (game_uid = SUBSTRING(((current_setting('request.jwt.claims'::text, true))::json ->> 'sub'::text) FROM 2))
    AND (play_at <= ((extract(epoch from now()) + 86400))::bigint)
  );

-- ---------------------------------------------------------------------------
-- ② B7.2：`arco_recompute_season_score(text,text)` 收回 anon/authenticated 的 EXECUTE
-- ---------------------------------------------------------------------------
-- 为什么这条必须补（本轮审计新发现的漏洞，属于 B7 同一类）：
--   它是 SECURITY DEFINER、owner=postgres ⇒ **以 owner 身份跑，绕过 `arco_ladder_scores` 的 RLS**。
--   参数是任意 `p_uid`，客户端调用链里根本没有它（RPC 白名单见 `CloudBaseGateway`），
--   但生产 ACL 还把 EXECUTE 发给 anon/authenticated ⇒ 任何人可枚举 uid 读出
--   「榜分 + 最后对局时刻」，**包括 `visible=0`（设置了"隐藏我"）的行** ⇒ B4b 的读策略被这条路绕过。
-- 客户端零影响：本函数不在客户端 RPC 清单内，运维重算走 service_role。
REVOKE EXECUTE ON FUNCTION public.arco_recompute_season_score(text, text) FROM anon, authenticated;
GRANT  EXECUTE ON FUNCTION public.arco_recompute_season_score(text, text) TO service_role;

-- ---------------------------------------------------------------------------
-- ③ B7.2：`arco_level_stats_retention()` 收回 authenticated 的 EXECUTE
-- ---------------------------------------------------------------------------
-- 第一批 B7 里点名的「权限卫生」尾巴：它是**触发器函数**（AFTER INSERT ... FOR EACH STATEMENT），
-- PostgreSQL 禁止在触发器上下文之外直接调用，因此 EXECUTE 发给 authenticated 只有害处没有用途。
REVOKE EXECUTE ON FUNCTION public.arco_level_stats_retention() FROM authenticated;
GRANT  EXECUTE ON FUNCTION public.arco_level_stats_retention() TO service_role;

-- ============================================================================
-- ROLLBACK（按需逐条执行；均为幂等的"恢复原状"）
-- ============================================================================
-- ALTER POLICY arco_matches_insert_own ON public.arco_matches
--   WITH CHECK (
--     (cloud_uid = ((current_setting('request.jwt.claims'::text, true))::json ->> 'sub'::text))
--     AND (game_uid = SUBSTRING(((current_setting('request.jwt.claims'::text, true))::json ->> 'sub'::text) FROM 2))
--   );
-- GRANT EXECUTE ON FUNCTION public.arco_recompute_season_score(text, text) TO anon, authenticated;
-- --   原 ACL：{postgres=X/postgres,anon=X/postgres,authenticated=X/postgres,service_role=X/postgres}
-- GRANT EXECUTE ON FUNCTION public.arco_level_stats_retention() TO authenticated;
-- --   原 ACL：{postgres=X/postgres,authenticated=X/postgres,service_role=X/postgres}
--
-- ============================================================================
-- ⏸ 本批**未做**：B3b 的第二半「每日 2,000 行硬闸」——记录理由，不是遗漏
-- ============================================================================
-- 落地它需要三件事，全都落在**每条上行必经的写热路径**上，且本轮不允许真机冒烟：
--   1) 日窗口的计数依据必须是**服务端落笔时间**。表上确有 `arco_added_at bigint NOT NULL
--      DEFAULT (extract(epoch from now())*1000)::bigint`，客户端从不提交该列（`CloudBaseGateway.matchRow`
--      只给 cloud_uid/game_uid/play_at/kill/death/assist/result_raw/schema_version），
--      但它**不是列级授权** ⇒ 拿到 token 的人可以在 JSON 里显式塞 `arco_added_at` 回填历史日期，
--      于是"按天计数"可被绕过。要钉死需再加一个 BEFORE INSERT FOR EACH ROW 触发器强制覆写该列。
--   2) 日配额本身要 AFTer INSERT 语句级触发器 + `(cloud_uid, arco_added_at)` 索引，
--      否则每次批量上行都要扫全表（现在 8k 行无所谓，方案按 5,000,000 行上限规划）。
--   3) 现有 `arco_guard_stmt('500','50000','5000000')` 被 3 张表共用（accounts/level_stats/matches），
--      加第 4 个参数要**同时重建三个触发器**；写路径上的改动面因此比看上去大。
-- 收益评估：`arco_guard_stmt` 已经限死「单账号总行数 ≤ 50,000」，而榜分增益 = 80 × 赛季内行数，
--   再加日闸门只是把"一个账号最多能灌多久"从即时变成 25 天，**不改变天花板**；
--   天花板由 `p_score ≤ 1,000,000` 与每局 80 钳位决定（第一批 B3a 已上线）。
-- 结论：先只上线行级时间闸 + §7-B3b 的只读异常查询（运维手册），日硬闸留到有 staging
--   或允许真机冒烟的窗口再做。下面是备好但未执行的 SQL（逐条对应上面三件事）：
--
-- -- (1) 服务端钉死落笔时间，客户端无法回填日期
-- CREATE OR REPLACE FUNCTION public.arco_stamp_added_at()
--   RETURNS trigger LANGUAGE plpgsql AS $fn$
--   BEGIN NEW.arco_added_at := (extract(epoch from now()) * 1000)::bigint; RETURN NEW; END
--   $fn$;
-- REVOKE EXECUTE ON FUNCTION public.arco_stamp_added_at() FROM PUBLIC, anon, authenticated;
-- CREATE TRIGGER arco_matches_stamp BEFORE INSERT ON public.arco_matches
--   FOR EACH ROW EXECUTE FUNCTION public.arco_stamp_added_at();
-- -- (2) 日配额：先建索引再挂语句级触发器（newtab 为空 = 整批 ignore-duplicates ⇒ 放行）
-- CREATE INDEX IF NOT EXISTS arco_matches_uid_added_at_idx
--   ON public.arco_matches (cloud_uid, arco_added_at);
-- CREATE OR REPLACE FUNCTION public.arco_matches_day_guard()
--   RETURNS trigger LANGUAGE plpgsql AS $fn$
--   DECLARE v_uid text; v_day bigint := floor(extract(epoch from date_trunc('day', now())))::bigint * 1000;
--           v_n bigint; v_batch bigint;
--   BEGIN
--     SELECT count(*) INTO v_batch FROM newtab;
--     IF v_batch = 0 THEN RETURN NULL; END IF;
--     SELECT DISTINCT cloud_uid INTO v_uid FROM newtab;   -- 多账号同批直接拒（与 arco_guard_stmt 同口径）
--     IF v_uid IS NULL THEN RAISE EXCEPTION 'day_guard: mixed cloud_uid'; END IF;
--     SELECT count(*) INTO v_n FROM public.arco_matches
--      WHERE cloud_uid = v_uid AND arco_added_at >= v_day;
--     IF v_n > 2000 THEN RAISE EXCEPTION 'day_guard: uid over daily quota (%)' USING ERRCODE = 'check_violation'; END IF;
--     RETURN NULL;
--   END $fn$;
-- REVOKE EXECUTE ON FUNCTION public.arco_matches_day_guard() FROM PUBLIC, anon, authenticated;
-- CREATE TRIGGER arco_matches_day_guard AFTER INSERT ON public.arco_matches
--   REFERENCING NEW TABLE AS newtab FOR EACH STATEMENT EXECUTE FUNCTION public.arco_matches_day_guard();
-- -- (3) 若走 arco_guard_stmt 加第 4 个参数：必须一起重建 accounts/level_stats 两个触发器，不在本批做。
