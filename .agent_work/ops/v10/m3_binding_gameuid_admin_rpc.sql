-- v10 M3 · 绑定表加 game_uid 列 + 人工解锁/撤销 admin RPC（2026-11-19 用户批准 D2 调整版）
-- 背景：Phase 2「自动延迟复核」结构性不可行（复核需真实凭据打米哈游——东京出站被禁 +
--       凭据落库违反脱敏红线；实测米哈游对数据中心 IP 无差别拉黑）。解锁 = 人工信任升级。
-- game_uid 列：UID 按 2026-10-31 用户裁决非隐私；表 RLS 启用零政策（仅 service_role 可达），
--             用途 = 运维按 uid 定位绑定行（解锁/撤销）+ 监控 SQL 归因。

ALTER TABLE public.arco_auth_binding
  ADD COLUMN IF NOT EXISTS game_uid text;

-- 人工解锁：attested → false（ verified）。重复执行幂等（NOT FOUND 报错防止误升级不存在/已 verified 行）。
CREATE OR REPLACE FUNCTION public.arco_admin_verify_binding(p_bind_key text)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
BEGIN
  IF p_bind_key IS NULL OR p_bind_key !~ '^[0-9a-f]{32}$' THEN
    RAISE EXCEPTION 'admin: bad bind_key' USING ERRCODE = 'invalid_parameter_value';
  END IF;
  UPDATE public.arco_auth_binding
     SET attested = false
   WHERE bind_key = p_bind_key AND attested;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'admin: no attested binding for key %', left(p_bind_key, 8)
      USING ERRCODE = 'no_data_found';
  END IF;
END $function$;

-- 人工撤销：删除 attested 绑定（滥用处置）。下次换票回到 evidence 路径；凭据真死时客户端预检本地判死。
CREATE OR REPLACE FUNCTION public.arco_admin_revoke_binding(p_bind_key text)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
BEGIN
  IF p_bind_key IS NULL OR p_bind_key !~ '^[0-9a-f]{32}$' THEN
    RAISE EXCEPTION 'admin: bad bind_key' USING ERRCODE = 'invalid_parameter_value';
  END IF;
  DELETE FROM public.arco_auth_binding
   WHERE bind_key = p_bind_key AND attested;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'admin: no attested binding for key %', left(p_bind_key, 8)
      USING ERRCODE = 'no_data_found';
  END IF;
END $function$;

-- 🔴 SECURITY DEFINER 默认 PUBLIC 可执行——admin 函数必须收回 anon/authenticated/PUBLIC 的执行权。
REVOKE ALL ON FUNCTION public.arco_admin_verify_binding(text) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.arco_admin_revoke_binding(text) FROM PUBLIC, anon, authenticated;
