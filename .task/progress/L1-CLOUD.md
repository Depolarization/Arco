# L1-CLOUD 探针 · 端外天梯云侧（ladder.sql）

- 状态：**done**
- 交付物：`.agent_work/ladder.sql`（本任务唯一 SQL 文件，**599 行** / LF / UTF-8 无 BOM，与 p0-hardening.sql 同为 LF）
- 设计权威：`ARCO-跨窗口同步与端外天梯-设计方案-2026-10-18.md` §2.1（L80-129）、§2.5（L147-157）
- 参照惯例：`.agent_work/p0-hardening.sql`（已读，400 行）+ `ARCO-热度采样与详情页-方案报告-2026-10-15.md` L107-131（`arco_sample_heat` SECURITY DEFINER 范式）
- 🔴 本代理**未对任何线上数据库执行写操作**，未持有也未寻找任何写凭据。

## 改前闸门
- `Test-Path .agent_work\ladder.sql` = False ⇒ 文件不存在，允许新建（无覆盖风险）。
- `git status --short`：存在**他人**遗留改动（`.agent_work/kv_capture/stoken_watch.md`、`.task/dispatch/*.txt`、`.task/progress/WT-SMOKE-shots/*.bmp`），均不属本任务两个独占文件；本代理未触碰、提交时只 add 两个独占路径。

## 增量记录
- [x] 读 p0-hardening.sql（幂等/回滚/DO 自测/revoke 纪律/$w$ 包装模板）
- [x] 读设计文档 §2.1 §2.5 + `arco_sample_heat` 范式
- [x] §1 表 + 部分索引（L49/L59）
- [x] §2 RLS + 权限（L76-100）
- [x] §3 三个 RPC + 配额内联（L130/L205/L244）+ RPC 权限（L267-277）
- [x] §4 自测段（L290-553，10 组断言）+ §4.99 ROLLBACK（L562）
- [x] §5 核对查询 + §5b 回滚段

## 文件结构速查
| 段 | 行 | 内容 |
|---|---|---|
| 头部注释 | 1-41 | 用途/幂等/回滚/与 p0 关系/🔴 执行纪律（无密钥声明） |
| §1 | 49-61 | `arco_ladder_scores` 表 + `arco_ladder_scores_season_score_idx` 部分索引 |
| §2 | 76-100 | ENABLE RLS + 唯一 select 策略（DO 块幂等）+ revoke/grant 矩阵 |
| §3.1 | 130-199 | `arco_submit_ladder_score`：claims→映射反查→配额→upsert（updated_at 单调） |
| §3.2 | 205-234 | `arco_set_ladder_visibility`：改写本人全部行 |
| §3.3 | 244-264 | `arco_ladder_ranking`：limit 钳 [1,100] + keyset 分页 + visible 过滤 |
| §4 | 290-554 | 自测 DO 块（LADDER-PASS-01..10） |
| §4.99 | 556-563 | `ROLLBACK;`（试跑净零；正式应用不执行） |
| §5 / §5b | 567-599 | 落地核对查询 / 回滚段（全注释） |

## 关键设计决定（含与 §2.1 原文的显式偏离，已写进文件注释）
1. **写路径全部收敛到 3 个 SECURITY DEFINER RPC**：表**不建** insert/update/delete 策略，且对 anon/authenticated 回收 INSERT/UPDATE/DELETE/TRUNCATE ⇒ 直写被「RLS 无策略 + 特权回收」双重阻断。故 §2.1 原文的 `with check (cloud_uid = sub)` 与 `updated_at >= ...` 策略**不落地**（表无 cloud_uid 列）。
2. **game_uid 不接受客户端入参**：RPC 内 `arco_accounts(cloud_uid → game_uid)` 反查，缺失即 `ladder: no account mapping, sync first` ⇒ 杜绝冒名写他人行。
3. **配额放进 RPC，不做触发器**：表无 cloud_uid 列，语句级触发器拿不到归属；且写路径已收敛，触发器是重复闸（p0 的 `arco_guard_stmt` 按 cloud_uid 计数，不复用）。
4. **CREATE POLICY 各版本均无 IF NOT EXISTS** ⇒ 用 DO 块 + `pg_policies` 存在性判断保证幂等（全文无裸 CREATE POLICY，验收已核）。
5. **不校验 p_season 是否存在于 arco_seasons**：客户端可能上报本地已知、云端未抓取的赛季；配额（赛季数+4）本身已封顶。需要严格白名单时是一行改动（文件内已标注）。
6. `p_before_uid` 为 NULL 时按 `coalesce(...,'')`，避免行比较得 NULL 误返空页。
7. 入参额外收紧：`season_key` 长度 1..64、`score` 0..1000000（表 CHECK 之外的前置友好报错）。
8. 单表 200 万行硬闸**不可测**（需造 200 万行）⇒ 只在 RPC 内断言 + 注释，未写进 DO 测试段（已在下方 evidence 声明）。
9. `SET ROLE authenticated` 直写测试在「当前角色不是 authenticated 成员」时降级为 `LADDER-SKIP-05` NOTICE（不误判为失败）；`has_table_privilege` 断言始终无条件执行。

## evidence（自检清单）
- **对象计数**（`Select-String -CaseSensitive:$false`，全文统计含注释）：
  - `create or replace function` = **3**（三个 RPC）
  - `create table if not exists` = **1**
  - `create index if not exists` = **1**
  - `create policy` = **3**（1 处真实 DDL，位于 §2 的幂等 DO 块 EXECUTE 字符串内 + 2 处头部注释提及）
  - `alter table` = 1（ENABLE ROW LEVEL SECURITY）
- **幂等**：`^\s*CREATE TABLE\s` = 1（且带 IF NOT EXISTS）；`^\s*CREATE POLICY\s` = **0**（唯一 CREATE POLICY 缩进在 EXECUTE 字符串内）。所有 DROP 均带 IF EXISTS（§5b），所有函数 CREATE OR REPLACE。
- **revoke 纪律**：表级 `REVOKE ALL ... FROM PUBLIC` → 再从 anon/authenticated 撤写 → 只 GRANT SELECT；函数级 3 条 `REVOKE EXECUTE ... FROM PUBLIC` → 再 `GRANT ... TO authenticated / anon,service_role`。注释中另给出「将来撤销时同样先 FROM PUBLIC」与 §5b「仅撤权限」两段纪律。
- **RLS 写入策略**：全文无 insert/update/delete 的 CREATE POLICY；§5 核对查询带 `policy_write` 计数行（期望 0）。
- **ROLLBACK 段**：存在（L563 实语句 + L556-562 纪律注释 + §5b L572-599 全注释回滚段）。
- **密钥扫描**：`service_role` 仅作为**角色名**出现在 GRANT/注释（L99/275-277/594），无任何密钥值；`sk-` / `eyJ` **0 命中**；文件内不含 anon key / URL 常量值。
- **本地执行**：本机无 psql / docker，`embedded-postgres` 未安装 ⇒ **未能真跑 SQL**（.agent_work/cloud_probe/validate_p0_sql_locally.py 那套本地验证台本机不可用）。已做逐行静态复核（含两处自查修复：`1..0` 循环边界、updated_at 单调断言变量遮蔽）。
- **阻塞点**：无阻塞。仅一条交付前提 —— 正式应用须由主代理审阅后单事务执行（只取 §1–§3 提交；§4+ROLLBACK 仅用于试跑）。

## 自测断言覆盖对照（任务要求 → 文件行号，以 RAISE 标记行为准）
| 要求 | 文件行 |
|---|---|
| A 上报且 game_uid 严格等于映射值 | L343（LADDER-PASS-01） |
| updated_at 单调不减（RPC 路径） | L361（LADDER-PASS-02） |
| B（无映射）上报被拒 | L372（LADDER-PASS-03） |
| claims 为空被拒 | L385（LADDER-PASS-04） |
| 直写 insert/update/delete 被拒（SET ROLE authenticated，验 SQLSTATE=42501） | L395 降级提示 / L407 / L418 / L429 |
| has_table_privilege 写=否 读=是 | L453（LADDER-PASS-06） |
| limit 钳制（9999→≤100 / 0→1 / -7→1） | L479（LADDER-PASS-07） |
| keyset 分页连续性（6 行造数含 1 行下榜） | L502（LADDER-PASS-08） |
| 上榜开关：关榜→ranking 不返 A、表内行数不变 | L524（LADDER-PASS-09） |
| 配额 seasons+4，第 N+1 行被拒 | L548（LADDER-PASS-10） |
| 试跑净零 | L563（`ROLLBACK;`） |
---

## 主代理验收记录（2026-10-18 15:0x，独立复算，不采信自述）

- **静态复审**：通读 599 行 SQL；与 spec §2.1/§2.5 及派单逐条一致。9 处显式偏离均合理（写路径收敛 RPC、配额内联、DO 块幂等建策略等），已在派单阶段确认或由主代理修正。
- **主代理修正 2 处（应用前）**：
  1. `arco_set_ladder_visibility` 原 INSERT/UPDATE 顺带 `updated_at=now()` ⇒ 开关行为会污染榜单「最后更新时间」语义 ⇒ 已改为只动 `visible`（ladder.sql §3.2 注释留痕）。
  2. 登记遗漏：spec §2.1 的「我的排名」`p_include_uid` 参数派单时漏写 ⇒ 交 L3-LADDER 补齐（加参数 + union 本人行）。
- **运行时试跑（MCP 单事务 BEGIN…ROLLBACK，子代理无写凭据做不了此步）**：
  - 第 1 跑即抓到测试段 bug：`UPDATE ... s SET s.score = 1` 带表别名 ⇒ PG 42703。修：SET 目标用裸列名。
  - 第 2 跑抓到：`SELECT INTO` 只取结果集首行，测试要的是第 1 页**末行**（游标）⇒ 页内逆序 LIMIT 1。修。
  - 第 3 跑**全绿**：10 组断言零 FAIL；§5 计数 table=1/index=1/policy=1/policy_write=0/func=3；随后 ROLLBACK，另开会话核验 table_exists=0/funcs=0 ⇒ **零污染**。
- **正式应用（15:0x）**：§1–§3 正片单事务 COMMIT 已上线；线上终验 table=1/index=1/policy_all=1/policy_write=0/func=3/rls_enabled=1。
- **结论：L1-CLOUD 通过验收并已部署。** 表与 3 RPC 可供 L3-LADDER 开发联调。
- 遗留 watch item：`arco_submit_ladder_score` 新行插入时 `count(*)` 全表扫描，万行级后可换 reltuples 估算（当前 5 千行无感）。
