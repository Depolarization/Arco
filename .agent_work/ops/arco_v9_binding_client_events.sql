-- ============================================================================
-- arco_v9 · 三元组绑定表 + 客户端遥测表 + usage 带 code（2026-11-15，用户批准施工）
-- ----------------------------------------------------------------------------
-- 出处：docs/ARCO-云通道可用性取证与加固-2026-11-15.md §9.2-② / §5.1-B / §10.1
-- 目的：
--   §1 arco_auth_binding   —— 换票绑定信任（cred_key 命中 ⇒ 零上游签发；重扫 ⇒ 换绑替代）
--   §2 arco_client_events  —— 客户端遥测（预检/换票/REST 三层结果；authenticated/anon RPC 写入）
--   §3 arco_usage_daily 带 code 列 —— auth_fail 失败码入库，免翻 1 天保留期的日志
--   §4 arco_usage_bump 增 p_code
--   §5 arco_client_event_bump RPC（白名单 + 每 uid 日限 50 + 90 天留存）
-- 部署顺序：本文件全部语句 → 部署 arco-auth v9（同一窗口内 §3/§4 必须连发，
--   否则旧 bump 的 ON CONFLICT 列清单与新 PK 不匹配 ⇒ 统计静默失败数分钟）。
-- 幂等：CREATE IF NOT EXISTS / OR REPLACE / ADD COLUMN IF NOT EXISTS ⇒ 可重复执行。
-- 回滚：见文件尾 §6。
-- ============================================================================

-- ---------------------------------------------------------------- §1 绑定表
CREATE TABLE IF NOT EXISTS public.arco_auth_binding (
    bind_key   text        NOT NULL,              -- sha256(accountId|gameUid)[:32]，换绑定位键（PK）
    cred_key   text        NOT NULL,              -- sha256(accountId|gameUid|cookieToken)[:32]，换票命中键
    last_ok_at timestamptz NOT NULL DEFAULT now(),  -- 最近一次上游验证成功时刻（换绑时刷新）
    CONSTRAINT arco_auth_binding_pkey PRIMARY KEY (bind_key)
);

CREATE UNIQUE INDEX IF NOT EXISTS arco_auth_binding_cred_key_idx
    ON public.arco_auth_binding (cred_key);

-- 安全收口：RLS 无 policy + REVOKE ⇒ 仅 service_role（BYPASSRLS，Edge Function 用它）可达。
ALTER TABLE public.arco_auth_binding ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.arco_auth_binding FROM anon, authenticated;

COMMENT ON TABLE public.arco_auth_binding IS
    '换票绑定信任（v9）：cred_key=sha256(accountId|gameUid|cookieToken) 命中 ⇒ 跳过米哈游上游直接签发；'
    'bind_key=sha256(accountId|gameUid)，重新扫码成功 ⇒ ON CONFLICT 换绑替代（旧凭据绑定立即作废）。'
    '只存哈希，不落明文账号标识；仅 service_role 读写（RLS 无 policy + REVOKE）。';

-- ---------------------------------------------------------------- §2 遥测表
CREATE TABLE IF NOT EXISTS public.arco_client_events (
    day      date        NOT NULL,              -- 北京时间自然日（函数内换算）
    kind     text        NOT NULL,              -- 白名单（见 §5），未知 kind 直接忽略
    game_uid text        NOT NULL DEFAULT '',   -- 🔴 明文 game_uid：2026-10-31 用户裁决「UID 非隐私，日志明文便于对账」；
                                                    --    与 arco_matches/arco_ladder_scores 既有口径一致
    version  text        NOT NULL DEFAULT '',   -- 客户端版本名
    detail   text        NOT NULL DEFAULT '',   -- 短码/补充（服务端清洗 [A-Za-z0-9._-]，≤32）
    n        bigint      NOT NULL DEFAULT 0,
    first_at timestamptz NOT NULL DEFAULT now(),
    last_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT arco_client_events_pkey PRIMARY KEY (day, kind, game_uid, version, detail)
);

CREATE INDEX IF NOT EXISTS arco_client_events_day_idx ON public.arco_client_events (day);

ALTER TABLE public.arco_client_events ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.arco_client_events FROM anon, authenticated;

COMMENT ON TABLE public.arco_client_events IS
    '客户端遥测（v9）：预检/换票/REST 三层结果按 (北京日, kind, game_uid, version, detail) 聚合计数。'
    '写入方：客户端 RPC arco_client_event_bump（anon/authenticated）+ arco-auth（服务端复核）。'
    '读取方：仅 service_role。每 game_uid 每日 ≤50 次（RPC 内强制），90 天留存（RPC 内 1% 概率清理）。';

-- ---------------------------------------------------------------- §3 usage 带 code
ALTER TABLE public.arco_usage_daily ADD COLUMN IF NOT EXISTS code text NOT NULL DEFAULT '';

ALTER TABLE public.arco_usage_daily DROP CONSTRAINT arco_usage_daily_pkey;
ALTER TABLE public.arco_usage_daily ADD CONSTRAINT arco_usage_daily_pkey
    PRIMARY KEY (day, kind, uid_hash, version, platform, code);

COMMENT ON COLUMN public.arco_usage_daily.code IS
    '失败短码（auth_fail: upstream_timeout/upstream_unavailable/upstream_bad_payload/credentials_rejected/not_owned；auth_ok 为空串）。v9 起写入。';

-- ---------------------------------------------------------------- §4 bump 增 p_code
CREATE OR REPLACE FUNCTION public.arco_usage_bump(
    p_kind     text,
    p_uid_hash text DEFAULT '',
    p_version  text DEFAULT '',
    p_platform text DEFAULT '',
    p_code     text DEFAULT ''
) RETURNS void
LANGUAGE sql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
    INSERT INTO public.arco_usage_daily (day, kind, uid_hash, version, platform, code, n)
    VALUES (
        (now() AT TIME ZONE 'Asia/Shanghai')::date,
        CASE WHEN p_kind IN ('auth_ok', 'auth_fail') THEN p_kind ELSE 'auth_ok' END,
        left(coalesce(p_uid_hash, ''), 32),
        left(coalesce(p_version,  ''), 32),
        left(coalesce(p_platform, ''), 16),
        left(coalesce(p_code,     ''), 32),
        1
    )
    ON CONFLICT (day, kind, uid_hash, version, platform, code)
    DO UPDATE SET n = public.arco_usage_daily.n + 1, last_at = now();
$$;

COMMENT ON FUNCTION public.arco_usage_bump(text, text, text, text, text) IS
    '匿名使用计数 +1（原子 upsert，v9 增失败短码维度）。仅 arco-auth Edge Function 以 service_role 调用。';

GRANT EXECUTE ON FUNCTION public.arco_usage_bump(text, text, text, text, text) TO service_role;
REVOKE EXECUTE ON FUNCTION public.arco_usage_bump(text, text, text, text, text)
    FROM anon, authenticated, PUBLIC;

-- ---------------------------------------------------------------- §5 遥测 RPC
CREATE OR REPLACE FUNCTION public.arco_client_event_bump(
    p_kind    text,
    p_game_uid text DEFAULT '',
    p_detail  text DEFAULT '',
    p_version text DEFAULT ''
) RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_kind   text;
    v_uid    text;
    v_ver    text;
    v_detail text;
    v_day    date;
    v_used   bigint;
BEGIN
    v_kind   := left(coalesce(p_kind, ''), 32);
    v_uid    := left(regexp_replace(coalesce(p_game_uid, ''), '[^0-9]', '', 'g'), 16);
    v_ver    := left(regexp_replace(coalesce(p_version, ''), '[^A-Za-z0-9._-]', '', 'g'), 32);
    v_detail := left(regexp_replace(coalesce(p_detail,  ''), '[^A-Za-z0-9._-]', '', 'g'), 32);
    v_day    := (now() AT TIME ZONE 'Asia/Shanghai')::date;

    -- 白名单：未知 kind 直接忽略（防刷/防脏数据）
    IF v_kind NOT IN ('preflight_ok', 'preflight_dead', 'preflight_net',
                      'mint_ok', 'mint_fail_timeout', 'mint_fail_401', 'mint_fail_403',
                      'mint_fail_other', 'rest_fail') THEN
        RETURN;
    END IF;

    -- 每 game_uid 每日 ≤50 次事件（防刷；匿名可调的代价控制）
    SELECT COALESCE(sum(n), 0) INTO v_used
      FROM public.arco_client_events
     WHERE day = v_day AND game_uid = v_uid;
    IF v_used >= 50 THEN
        RETURN;
    END IF;

    INSERT INTO public.arco_client_events (day, kind, game_uid, version, detail, n)
    VALUES (v_day, v_kind, v_uid, v_ver, v_detail, 1)
    ON CONFLICT (day, kind, game_uid, version, detail)
    DO UPDATE SET n = public.arco_client_events.n + 1, last_at = now();

    -- 1% 概率顺手清理 90 天前的旧数据
    IF random() < 0.01 THEN
        DELETE FROM public.arco_client_events WHERE day < v_day - 90;
    END IF;
END;
$$;

COMMENT ON FUNCTION public.arco_client_event_bump(text, text, text, text) IS
    '客户端遥测计数 +1（原子 upsert；白名单 kind；每 game_uid 日限 50；90 天留存）。'
    'anon/authenticated/service_role 可调（anon 是为了覆盖「换票失败、无 JWT」的时刻——'
    '该时刻恰是本表的核心观测对象）；刷量代价被日限与留存封顶。';

REVOKE EXECUTE ON FUNCTION public.arco_client_event_bump(text, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.arco_client_event_bump(text, text, text, text)
    TO anon, authenticated, service_role;

-- ============================================================================
-- §6 回滚
--   DROP FUNCTION IF EXISTS public.arco_client_event_bump(text, text, text, text);
--   DROP TABLE IF EXISTS public.arco_client_events;
--   DROP TABLE IF EXISTS public.arco_auth_binding;
--   DROP FUNCTION IF EXISTS public.arco_usage_bump(text, text, text, text, text);
--   -- usage 回滚需重建 4 列 PK 版 bump + DROP COLUMN code（先恢复旧函数再动表）：
--   ALTER TABLE public.arco_usage_daily DROP CONSTRAINT arco_usage_daily_pkey;
--   ALTER TABLE public.arco_usage_daily ADD CONSTRAINT arco_usage_daily_pkey
--       PRIMARY KEY (day, kind, uid_hash, version, platform);
--   ALTER TABLE public.arco_usage_daily DROP COLUMN IF EXISTS code;
-- ============================================================================
