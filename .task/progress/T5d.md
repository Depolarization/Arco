# T5d 云端层 PG/PostgREST 适配

状态：done（2026-10-08，真机云端 E2E 验收通过）

## 规格偏离（用户裁决）
该 CloudBase 环境无文档数据库实例（文档命令 404 DATABASE_COLLECTION_NOT_EXIST），
只有 PostgreSQL（postgres-4npzlen8）。云端层改 PostgREST：
`/v1/rdb/rest/{table}`；复用 signin token；uid 取响应顶层 `sub`；蛇形列。

## 建表（主代理控制台 SQL 编辑器执行）
arco_matches / arco_level_stats / arco_accounts / arco_seasons：
4 表 + 8 RLS 策略 + authenticated GRANT；seasons 读全放开、写限 ann_id 非空。

## 独立复算（主代理亲为）
- 单测 96/0 失败（test-results XML 计数，10 文件）
- 云查询：matches 101 行、playAt 101 唯一且升序；四态 WIN40/LOSE43/FINISHED17/UNFINISHED1 与本地一致；accounts 1、seasons 1（ann_id 21900）
- 灾难恢复：清空本地 matches/level_stats →「从云端恢复」→101 局全回、cloudSynced=1、level_stats 2
- 亮/暗 UI 验收：云端成败行清晰

## 主代理追加修复
- pendingCloudMatches 存量回填（原只推本次新增，101 局无法上云）
- 上传成功后回写 cloudSynced
- CloudResultStore + 同步区云端成败行（修复 best-effort 吞错谎报）

## Commits
e49dc10（HTTP 层）→ 988ec66（网关+Mapper）→ 8a29f85（赛季上云）→ d7d02fe（探针）
→ eaba348（计数修正）→ 2254f8b（回填+独立结果呈现）
