-- v10 M1 · arco_auth_binding 增加 attested 标志列（2026-11-19 用户批准）
-- attested = true ⇒ 该绑定由「客户端预检证据」建立（JWT 带 av=1，天梯咽喉闸拒绝其提交榜分）；
-- attested = false ⇒ 该绑定经服务端上游验证（v9.1 时代首绑 / Phase 2 复核升级 / 手动 admin 升级）。
-- attested_at = attested=true 落库时刻（Phase 2 复核 job 按 it 排序逐批升级）。
ALTER TABLE public.arco_auth_binding
  ADD COLUMN IF NOT EXISTS attested boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS attested_at timestamptz;
