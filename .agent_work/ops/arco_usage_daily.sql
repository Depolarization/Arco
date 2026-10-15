-- ============================================================================
-- arco_usage_daily · 轻量匿名使用统计（2026-10-15 用户批准「方案 1+2」）
-- ----------------------------------------------------------------------------
-- 目的：突破免费档日志保留期（~1 天）限制，长期留存「有多少人在用、增长如何、
--       版本分布」三个运营口径；不记录任何可直接识别身份的字段。
-- 写入方：仅 arco-auth Edge Function（service_role，经 arco_usage_bump RPC）。
-- 读取方：仅服务端（控制台 / 运维脚本）；客户端无任何读写权限。
--
-- 隐私口径（与工程既有立场一致）：
--   · uid_hash = HMAC-SHA256(ARCO_USAGE_SALT, gameUid) 前 16 位十六进制。
--     加盐 ⇒ 不可从 hash 反推 game_uid（无盐的 sha256 对 9 位数字可秒级爆破）。
--     盐为固定值（非按天轮换）⇒ 可跨天判「新用户 / 留存」；与库里本就明文存在的
--     arco_matches.game_uid 相比，本表**不增加任何新的可识别信息**。
--   · 盐缺失时函数退化为 uid_hash=''（只统计总量与版本分布，DAU 不可得），绝不落无盐 hash。
--
-- 幂等：CREATE TABLE IF NOT EXISTS + CREATE OR REPLACE FUNCTION ⇒ 可重复执行。
-- 回滚：见 §5（DROP FUNCTION + DROP TABLE，不影响其它表）。
-- ============================================================================

-- ---------------------------------------------------------------- §1 计数表
CREATE TABLE IF NOT EXISTS public.arco_usage_daily (
    day       date        NOT NULL,                 -- 北京时间自然日（函数内换算）
    kind      text        NOT NULL,                 -- 'auth_ok' | 'auth_fail'
    uid_hash  text        NOT NULL DEFAULT '',      -- auth_ok: HMAC 前16位；auth_fail: ''（聚合）
    version   text        NOT NULL DEFAULT '',      -- 客户端上报版本名（旧版为空）
    platform  text        NOT NULL DEFAULT '',      -- 'android' | 'windows'（旧版为空）
    n         bigint      NOT NULL DEFAULT 0,       -- 当日该组合的累计次数
    first_at  timestamptz NOT NULL DEFAULT now(),
    last_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT arco_usage_daily_kind_chk CHECK (kind IN ('auth_ok', 'auth_fail')),
    CONSTRAINT arco_usage_daily_pkey PRIMARY KEY (day, kind, uid_hash, version, platform)
);

COMMENT ON TABLE public.arco_usage_daily IS
    '匿名使用统计：每 (北京时间日, 事件类型, uid_hash, 版本, 平台) 一行累计次数。仅 service_role 可读写；客户端无权限。';

-- 读报表用：按日 + 事件类型索引（主键前缀已是 day，故只需覆盖 kind 维度）
CREATE INDEX IF NOT EXISTS arco_usage_daily_day_kind_idx
    ON public.arco_usage_daily (day, kind);

-- 安全收口：开 RLS 且**不建任何 policy** ⇒ anon/authenticated 一律读写不了；
-- service_role / 表属主（BYPASSRLS）照常可用。
ALTER TABLE public.arco_usage_daily ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.arco_usage_daily FROM anon, authenticated;

-- ---------------------------------------------------------------- §2 自增 RPC
-- 单次调用 = 命中一行 +1（原子 upsert）。p_kind 只接受两个白名单值，其余按 'auth_ok' 处理。
-- day 由服务端按 Asia/Shanghai 取，客户端无法伪造日期。
CREATE OR REPLACE FUNCTION public.arco_usage_bump(
    p_kind     text,
    p_uid_hash text DEFAULT '',
    p_version  text DEFAULT '',
    p_platform text DEFAULT ''
) RETURNS void
LANGUAGE sql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
    INSERT INTO public.arco_usage_daily (day, kind, uid_hash, version, platform, n)
    VALUES (
        (now() AT TIME ZONE 'Asia/Shanghai')::date,
        CASE WHEN p_kind IN ('auth_ok', 'auth_fail') THEN p_kind ELSE 'auth_ok' END,
        left(coalesce(p_uid_hash, ''), 32),
        left(coalesce(p_version,  ''), 32),
        left(coalesce(p_platform, ''), 16),
        1
    )
    ON CONFLICT (day, kind, uid_hash, version, platform)
    DO UPDATE SET n = public.arco_usage_daily.n + 1, last_at = now();
$$;

COMMENT ON FUNCTION public.arco_usage_bump(text, text, text, text) IS
    '匿名使用计数 +1（原子 upsert）。仅 arco-auth Edge Function 以 service_role 调用；客户端不可达。';

-- ---- 权限收口（SECURITY DEFINER 在 public 默认 PUBLIC 可执行，必须显式撤销）----
GRANT EXECUTE ON FUNCTION public.arco_usage_bump(text, text, text, text) TO service_role;
REVOKE EXECUTE ON FUNCTION public.arco_usage_bump(text, text, text, text)
    FROM anon, authenticated, PUBLIC;

-- ============================================================================
-- §3 自带测试（应用后逐条发送；MCP execute_sql 多语句只返回最后一条）
--   T1 表结构：SELECT count(*) FROM information_schema.columns
--                WHERE table_name='arco_usage_daily';   ⇒ 8
--   T2 正向：SELECT public.arco_usage_bump('auth_ok','deadbeefdeadbeef','1.0.1','android');
--            ⇒ 无报错；SELECT n FROM arco_usage_daily WHERE uid_hash='deadbeefdeadbeef';  ⇒ 1
--   T3 自增：再调一次 ⇒ n=2（证明 upsert 累加而非插新行）
--   T4 白名单：SELECT public.arco_usage_bump('evil','','','');  ⇒ 无报错且落 kind='auth_ok'
--   T5 客户端不可读：SET ROLE authenticated; SELECT * FROM arco_usage_daily;
--                    RESET ROLE;  ⇒ permission denied（RLS + REVOKE 生效）
--   T6 客户端不可写：SET ROLE authenticated;
--                    SELECT public.arco_usage_bump('auth_ok','x'); RESET ROLE;
--                    ⇒ permission denied for function
--   T7 零污染：arco_matches / arco_level_stats / arco_accounts / arco_seasons 行数不变
-- ============================================================================

-- ============================================================================
-- §4 报表查询（控制台 / MCP execute_sql 直接跑；客户端无权访问本表）
-- ----------------------------------------------------------------------------
-- R1 每日活跃（登录维度）：DAU = 当日不同 uid_hash 数；auth_fail 行 uid_hash 为空、不计入
--   SELECT day,
--          count(DISTINCT nullif(uid_hash, '')) AS dau,
--          sum(n) FILTER (WHERE kind = 'auth_ok')   AS auth_ok_events,
--          sum(n) FILTER (WHERE kind = 'auth_fail') AS auth_fail_events
--     FROM arco_usage_daily
--    GROUP BY day ORDER BY day;
--
-- R2 版本分布（近 7 天）：
--   SELECT version, platform, count(DISTINCT nullif(uid_hash,'')) AS users, sum(n) AS events
--     FROM arco_usage_daily
--    WHERE day >= current_date - 7 AND kind = 'auth_ok'
--    GROUP BY version, platform ORDER BY events DESC;
--
-- R3 新用户（首次出现日 = 今天，按 uid_hash 首次出现判定）：
--   SELECT count(*) AS new_users_today FROM (
--     SELECT uid_hash, min(day) AS first_day FROM arco_usage_daily
--      WHERE kind = 'auth_ok' AND uid_hash <> '' GROUP BY uid_hash
--   ) t WHERE first_day = current_date;
--
-- R4 与「同步口径」交叉：当天既登录又成功同步的人数（sync = level_stats 有当日快照）
--   SELECT u.day,
--          count(DISTINCT u.uid_hash) AS logged_in_users,
--          (SELECT count(DISTINCT game_uid) FROM arco_level_stats s
--            WHERE (s.captured_at/1000)::date = u.day) AS synced_users
--     FROM arco_usage_daily u
--    WHERE u.kind = 'auth_ok' AND u.uid_hash <> ''
--    GROUP BY u.day ORDER BY u.day;
--
-- ⚠️ 前提：Edge Function 需配置 ARCO_USAGE_SALT，否则 uid_hash 恒为空 ⇒ R1/R3/R4 的 DAU 维度不可得
--    （R2 版本分布与总量不受影响）。
-- ============================================================================

-- ============================================================================
-- §5 回滚
-- DROP FUNCTION IF EXISTS public.arco_usage_bump(text, text, text, text);
-- DROP TABLE IF EXISTS public.arco_usage_daily;
-- ============================================================================
