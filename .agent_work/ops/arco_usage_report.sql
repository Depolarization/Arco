-- ============================================================================
-- arco_usage_report · 统计看板用聚合 RPC + 两条安全告警的留档注释与收口
-- ----------------------------------------------------------------------------
-- 日期：2026-10-15（用户批准：安全告警「按建议收口」+ 统计看板方案 ①）
-- 内容：
--   §1 arco_usage_report(p_days) —— 只返回**聚合值**（无 uid_hash），供桌面看板（HTML/bat）直读
--   §2 两条 linter 告警的 COMMENT 留档（说明为何不可硬修）
--   §3 公开视图撤掉 anon 授权（未登录用户本就进不来；只留 authenticated）
-- 幂等：CREATE OR REPLACE + 幂等 REVOKE/COMMENT ⇒ 可重复执行
-- 回滚：见 §5
-- ============================================================================

-- ---------------------------------------------------------------- §1 报表 RPC
-- 🔴 只出聚合：day / kind / version / platform / 人数 / 次数。**绝不返回 uid_hash**。
-- 🔴 仅 service_role 可调（2026-10-15 最终决策）：
--    初版曾 GRANT anon（为让纯 HTML 看板用 publishable 键直读），但实测发现
--    ① 会新增一条 linter WARN（anon_security_definer_function_executable），与「收口」意图相悖；
--    ② 等于把运营数字公开。
--    改为：桌面看板走 **.bat + Python + 环境变量 ARCO_SUPABASE_SERVICE_KEY**
--    （与本工程 keystore 口令同一纪律：只从环境变量读、绝不落盘、不入 git）。
CREATE OR REPLACE FUNCTION public.arco_usage_report(p_days int DEFAULT 30)
RETURNS TABLE (
    day      date,
    kind     text,
    version  text,
    platform text,
    users    bigint,
    events   bigint
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
    SELECT u.day,
           u.kind,
           u.version,
           u.platform,
           count(DISTINCT nullif(u.uid_hash, '')) AS users,
           sum(u.n)                                AS events
      FROM public.arco_usage_daily u
     WHERE u.day >= current_date - greatest(coalesce(p_days, 30), 1)
     GROUP BY u.day, u.kind, u.version, u.platform
     ORDER BY u.day, u.kind, u.version, u.platform
$$;

COMMENT ON FUNCTION public.arco_usage_report(int) IS
    '匿名使用统计聚合（只含 day/kind/version/platform/人数/次数，绝不含 uid_hash）。仅 service_role 可调。';

-- 🔴 三步都要撤：PG 对新建函数默认把 EXECUTE 授予 PUBLIC，
--    只撤 anon/authenticated 而漏 PUBLIC ⇒ anon 仍可调用（2026-10-15 实测踩坑）。
GRANT EXECUTE ON FUNCTION public.arco_usage_report(int) TO service_role;
REVOKE EXECUTE ON FUNCTION public.arco_usage_report(int) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.arco_usage_report(int) FROM anon, authenticated;

-- ---------------------------------------------------------------- §2 告警留档
COMMENT ON VIEW public.arco_public_games IS
    '同玩者查询的公开只读面：仅 3 列 (play_at, game_uid, result_raw)，无 K/D/A、无昵称、无凭据。'
    '🔴 必须保持 SECURITY DEFINER 语义（默认）：基表 RLS 只放行本人行，若改 security_invoker=true，'
    '视图将对其他玩家返回空集 ⇒ 同玩者功能直接失效。跨用户可见这 3 列是本产品的明确设计，'
    'linter 的 security_definer_view 告警为已知接受项。';

COMMENT ON FUNCTION public.arco_level_stats_retention() IS
    'arco_level_stats 的 AFTER INSERT 保留触发器（每 (cloud_uid,game_uid) 只留最新 180 行）。'
    '🔴 authenticated 必须持有 EXECUTE：PG 在触发器触发时按当前用户校验函数权限，撤销会导致'
    '所有同步写入 permission denied。函数体引用转换表 newtab ⇒ 脱离触发器上下文调用必然报错，'
    '不构成 RPC 攻击面。linter 的 authenticated_security_definer_function_executable 告警为已知接受项。';

-- ---------------------------------------------------------------- §3 公开面收紧
-- 未登录用户（anon）不需要读同玩者视图：App 在登录后才发起对局查询（JWT ⇒ role=authenticated）。
-- 撤掉 anon 授权 ⇒ 未持有 JWT 的匿名调用被拒，公开面进一步收窄。
REVOKE SELECT ON public.arco_public_games FROM anon;

-- ============================================================================
-- §4 自带测试（逐条发送）
--   T1 报表 RPC 可用且无身份字段：
--      SELECT * FROM public.arco_usage_report(30);
--      ⇒ 返回行只含 day/kind/version/platform/users/events（无 uid_hash 列）
--   T2 anon 可调报表 RPC：
--      SET ROLE anon; SELECT count(*) FROM public.arco_usage_report(30); RESET ROLE;
--      ⇒ 成功（桌面看板依赖这条）
--   T3 anon 读不到明细表：
--      SET ROLE anon; SELECT count(*) FROM public.arco_usage_daily; RESET ROLE;
--      ⇒ permission denied（明细表仍封死）
--   T4 anon 读不到公开视图（本次收紧的判据）：
--      SET ROLE anon; SELECT count(*) FROM public.arco_public_games; RESET ROLE;
--      ⇒ permission denied
--   T5 authenticated 仍可读公开视图（同玩者功能不受影响）：
--      SET ROLE authenticated; SELECT count(*) FROM public.arco_public_games; RESET ROLE;
--      ⇒ 成功
-- ============================================================================

-- ============================================================================
-- §5 回滚
-- DROP FUNCTION IF EXISTS public.arco_usage_report(int);
-- GRANT SELECT ON public.arco_public_games TO anon;   -- 恢复旧授权（如需）
-- ============================================================================
