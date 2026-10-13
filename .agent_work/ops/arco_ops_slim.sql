-- ============================================================
-- migration 008 · arco_ops_slim（R10 云侧数据精简，方案获用户批准 2026-10-14）
-- ============================================================
-- 方案：ARCO-云侧数据精简方案-2026-10-14.md（四点全部批准：数字态 0-3 /
--       删 synced_at / 清空 3 表保 seasons / 客户端先行）。
-- 内容：① 清空测试数据 ② 删三个冗余列 ③ result_raw 数字态约束
--       ④ 删两条与主键前缀重复的索引 ⑤ 重建公开视图（result→result_raw）。
-- 🔴 客户端 0.1.1 已先行改造（matchRow 只上行 result_raw/schema_version 等 8 键），
--    本 migration 之后旧版客户端上行含 result/raw_kv/synced_at 会 400（预期拦截）。
-- 回滚：无（清空不可逆；列删除后旧格式数据不存在恢复语义——本地 Room 为权威）。
-- ============================================================

-- ① 清空测试数据（🔴 seasons 保留：赛季映射=配置数据，用户批准）
TRUNCATE arco_matches, arco_level_stats, arco_accounts;

-- ② 删冗余列（result text 与 result_raw 双写；raw_kv 与 KDA 三列信息重复；
--    synced_at 为客户端本地时间调试字段，无消费方）
ALTER TABLE arco_matches
  DROP COLUMN IF EXISTS result,
  DROP COLUMN IF EXISTS raw_kv,
  DROP COLUMN IF EXISTS synced_at;

-- ③ 数字状态表：0=FINISHED（缺省显式化）/1=WIN/2=LOSE/3=UNFINISHED（官方 f2 语义兼容）
--    清空后全表无行 ⇒ NOT NULL/CHECK 可直接加
ALTER TABLE arco_matches
  ALTER COLUMN result_raw SET NOT NULL,
  ADD CONSTRAINT arco_matches_result_raw_domain CHECK (result_raw IN (0, 1, 2, 3));

-- ④ 删除与主键前缀完全重复的索引（arco_matches_cloud_uid_idx ≡ pkey(cloud_uid,game_uid,play_at)；
--    arco_accounts_cloud_uid_idx ≡ pkey 前缀 (cloud_uid)）
DROP INDEX IF EXISTS arco_matches_cloud_uid_idx;
DROP INDEX IF EXISTS arco_accounts_cloud_uid_idx;

-- ⑤ 重建公开视图：result(text) → result_raw(int)。
--    🔴 列名/类型变更，CREATE OR REPLACE 不允许 ⇒ 必须 DROP + CREATE。
DROP VIEW IF EXISTS arco_public_games;
CREATE VIEW arco_public_games AS
  SELECT play_at, game_uid, result_raw FROM arco_matches;

-- ⑥ 权限原样恢复（重建视图后 GRANT 不继承，须显式重授；与 001 对齐）
GRANT SELECT ON arco_public_games TO anon, authenticated;

-- ============================================================
-- 自带测试（应用后逐条验证）：
--   T1 列清单：SELECT column_name FROM information_schema.columns
--      WHERE table_name='arco_matches' ORDER BY ordinal_position;
--      ⇒ 恰为 cloud_uid,game_uid,play_at,kill,death,assist,result_raw,schema_version,arco_added_at
--   T2 约束：conname 含 arco_matches_result_raw_domain 且 result_raw NOT NULL（attnotnull=t）
--   T3 视图：SELECT * FROM arco_public_games LIMIT 1; ⇒ 列 = play_at/game_uid/result_raw
--   T4 客户端路径模拟（service_role JWT insert 新格式 8 键）⇒ 成功；
--      带旧键 result/raw_kv ⇒ 400（PostgREST 层，无需库内测）
-- ============================================================
