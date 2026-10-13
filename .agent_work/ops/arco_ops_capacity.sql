-- ============================================================
-- arco_ops_capacity · 容量快照函数（首发评估 §3 P1 容量日报的库侧依赖）
-- ============================================================
-- 用途：GitHub Actions「supabase-capacity-report」每日通过 service_role 调用，
--       取业务表明细 + 全库总量，供 60%/80% 分级告警计算。
-- 来源：ARCO-数据库长期运营评估-2026-10-12.md §3.2 方案 a（原样移植）+ 两处增强：
--   增强1：UNION 一行 'db_total' = pg_database_size(current_database())
--          ⇒ 与 Dashboard「Database size」同口径（含系统目录/索引），
--          告警分子用它，而不是只 SUM 业务表（差几 MB 系统开销）。
--   增强2：安全收口按 supabase-postgres-best-practices 校验——
--          SECURITY DEFINER 在 public schema 默认 PUBLIC 可 EXECUTE
--          ⇒ 必须 REVOKE anon/authenticated/PUBLIC，仅 GRANT service_role。
-- 幂等：CREATE OR REPLACE 可重复执行；回滚 = DROP FUNCTION（见 §5）。
-- 纪律：已在真 PG（Supabase 生产）执行验证后才交付（工程纪律：SQL 不过真库不交）。
-- ============================================================

CREATE OR REPLACE FUNCTION public.arco_capacity_snapshot()
RETURNS TABLE(tbl text, total_bytes bigint, est_rows bigint)
LANGUAGE sql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
  -- 行1：全库总量（Dashboard 同口径；est_rows 对该行无意义，恒 0）
  SELECT 'db_total'::text,
         pg_database_size(current_database()),
         0::bigint
  UNION ALL
  -- 行2+：public 业务表明细（total = 表 + 索引 + toast）
  SELECT c.relname::text,
         pg_total_relation_size(c.oid),
         c.reltuples::bigint
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
   WHERE n.nspname = 'public'
     AND c.relkind = 'r'
   ORDER BY 2 DESC
$$;

COMMENT ON FUNCTION public.arco_capacity_snapshot() IS
  '容量快照：行1=db_total（pg_database_size，Dashboard 同口径），其余=public 表明细。仅供 service_role（GitHub Actions 容量日报）调用。';

-- ---- 权限收口（SECURITY DEFINER 在 public 默认 PUBLIC 可执行，必须显式撤销）----
GRANT EXECUTE ON FUNCTION public.arco_capacity_snapshot() TO service_role;
REVOKE EXECUTE ON FUNCTION public.arco_capacity_snapshot()
  FROM anon, authenticated, PUBLIC;

-- ============================================================
-- 自带测试（应用后逐条手工验证；🔴 MCP execute_sql 多语句只返回最后一条结果，
-- 测试须逐条发送）：
--   T1  SELECT * FROM public.arco_capacity_snapshot();
--       ⇒ 首行 tbl='db_total' 且 total_bytes > 0；业务表行数 = 5（matches /
--         level_stats / profiles / seasons / sync_log 等，随 schema 演进）
--   T2  SET ROLE service_role; SELECT * FROM public.arco_capacity_snapshot(); RESET ROLE;
--       ⇒ 成功返回（Actions 依赖这条）
--   T3  SET ROLE anon; SELECT * FROM public.arco_capacity_snapshot(); RESET ROLE;
--       ⇒ permission denied（安全收口生效的判据）
-- ============================================================

-- ============================================================
-- §5 回滚
--   DROP FUNCTION IF EXISTS public.arco_capacity_snapshot();
--   （无数据依赖：纯只读函数，无表/视图/触发器引用，删除零副作用。
--    回滚后 GitHub Actions 容量日报将失败红叉——这是预期告警，不是事故。）
-- ============================================================
