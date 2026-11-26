# ARCO · v10.1 后端复查与运维决策报告（B 方案：全栈极简）

> 2026-11-19 · 状态：**方案 B 已执行完成；D-3 与 rawKv 移除均已完成，1.1.0/vc66 真机验证通过**
> （PG M4 / arco-auth v11 / 密钥清理 / 首次全量恢复修复 / rawKv 持久化移除）。
> 用户决策（2026-11-19）：**采用方案 B —— 删天梯闸、删绑定表、删 usage 表**。
> §3 为执行清单；实际执行结果见文末 **§7 执行记录**。

---

## 0. 决策记录与结论

| # | 事项 | 结论 |
|---|---|---|
| D-决策1 | 天梯反伪造 | **放弃**。删除 `av` 闸与绑定信任链；接受「掌握 APK 者可伪造任意 `game_uid` 的会话并操纵榜单」的残余风险（§3.4 明列） |
| D-决策2 | 绑定表 `arco_auth_binding` | **删除**（连同 `attested/attested_at/game_uid` 列与两个 admin RPC） |
| D-决策3 | `arco_usage_daily` | **先导出、后删除**（导出已完成，§2.5）；连同两个 `arco_usage_bump` 重载与 `arco_usage_report` 一起删；`ARCO_USAGE_SALT` 一并移除 |
| D-决策4 | 客户端改动 | **非必须**。服务端去掉 evidence/绑定要求后，1.0.5/vc63 也能恢复换票与云同步；1.0.6 仍建议发布（图表/回执修复 + 长期清理） |
| D-决策5 | 天梯解锁 | 闸删除后 **所有 UID 自动可提交**（下一次同步即生效），无需人工解锁；钳位公式保留 |

---

## 1. 问题解答

### 1.1 「零上游所以无米哈游流量，但函数调用与遥测口径被放大」是什么意思

三个层次分开说：

1. **零上游（事实）**：v10 的 `arco-auth` 不再向 `api-takumi.mihoyo.com` 发任何请求。换票 = 用 Supabase 里的 ES256 私钥在函数内签 JWT。所以无论重签多少次，**米哈游侧流量恒为 0**，不会被米哈游风控记到任何 IP 上。

2. **函数调用被放大（成本）**：attested 会话的天梯提交会被 PG 闸拒绝（HTTP 403）。客户端 `CloudBaseGateway.classifyRpcStatus()` 把 **401 和 403 一律**当 `Unauthorized`，`call()` 于是：
   ```
   提交天梯 → 403 ⇒ 作废本地 JWT → 再 POST 一次 arco-auth 换票 → 用新票重放提交 → 再 403 → 放弃
   ```
   即**每一次被拒的天梯提交 = 2 次 REST RPC + 1~2 次 arco-auth 函数调用**。而每次同步都会调 `reportLadderScoresNow`，A13 后所有用户都是 attested ⇒ 每个用户的每次同步都在放大 Edge Function 调用量（Supabase 免费档的 invocation/CPU 是有限资源；米哈游侧仍然零流量）。

3. **遥测口径被放大（数据失真）**：客户端 `CloudTelemetry.bump("mint_ok")` 在每次换票成功时都 +1，**包括上面这种无意义的重复换票**；服务端 `usage` 只在真正签发时 +1（60 秒防重放缓存命中的那次不计数）。实测同一次会话：客户端 `mint_ok=3`，服务端 `auth_ok=2`。结果是「mint_ok 次数」「平均换票频率」这类指标虚高，且日志里每轮同步固定两条 `submit ladder score failed / Unauthorized` 噪音。
   > 方案 B 删掉闸之后，这条 403 不复存在，放大自动消失；即使保留闸，也应把「仅 401 作废/重放、403 按业务拒绝」作为下轮修复。

### 1.2 云端下行恢复到底恢复哪些数据

`CloudBaseGateway.downloadCloudData()`（真机与桌面共用）只拉三张表：

| 表 | 查询 | 说明 |
|---|---|---|
| `arco_matches` | `cloud_uid=eq.u<uid>&game_uid=eq.<uid>&order=play_at.asc&limit=200&offset=N`，可选追加 `&play_at=gte.<since>` | 分页 200/页；列只有 `play_at/kill/death/assist/result_raw/schema_version`（**没有 raw_kv、没有 result 文本**） |
| `arco_level_stats` | `order=captured_at.desc&limit=180` | 最近 180 条 |
| `arco_seasons` | `order=season_key.asc&limit=200&offset=N` | 只读（客户端不再写赛季） |

**不恢复**：`arco_accounts`（昵称/头像走官方 creator 接口现拉）、`arco_public_games`（同玩视图另走 peer 拉取）。
**写回本地**：matches 逐批 `deletePeerPlaceholders(playAts)` 后 `appendMatches`（只追加、不覆盖），并把恢复行标 `cloudSynced=true`；level_stats/seasons 走 upsert。全量（`since=null`）会把云端全部历史拉回，并**替换掉同 playAt 的占位行**；增量只处理 `since` 之后的行。

### 1.3 「增量恢复永远不会回补 KDA」是否合理 —— **不合理，这是下行机制缺陷（D-3）**

你的直觉是对的：**这个账号是第一次在本机登录，首次下行就应该全量**。实测结果证明首次下行没有全量：

**证据链**
- 本机该账号 `matches`：**626 行 = 265 真行（rawKv 非空）+ 361 同玩占位行（rawKv=''、KDA 全 null）**。
- 云端该账号 656 行；**361 个占位行的 playAt 全部能在云端找到**（代表真实对局，不是假数据），但本地从未用真行替换它们。
- 279 条云端行在本地没有内容匹配的真行；按 playAt 计，云端 656 vs 本地 626 ⇒ **30 个 playAt 完全没被拉下来**。
- 真机日志：13:26 那轮是 `Cloud restore throttled: skipped_not_due`（说明 05:13 首次登录那轮**已经跑过一次恢复并写了计时**），而 05:13 之后本地仍缺 30 个 playAt + 361 条无 KDA ⇒ **首次那轮是增量，不是全量**。

**根因（代码确凿）**
```text
local.countMatches(gameUid) == 0 ? 强制全量       // SyncOrchestrator:246
restoreWatermarkBeforeFetch = local.maxPlayAt(gameUid)   // :532
localEmpty = restoreWatermarkBeforeFetch == null         // :661
fullMode = localEmpty || fullRestorePending              // :667
```
- `MatchDao.maxPlayAt` = `SELECT MAX(playAt) FROM matches WHERE gameUid=?`，**不过滤 rawKv**；
  `countMatches` = `COUNT(*)`，同样不过滤。
- 该账号在本机被其它账号当作同玩者浏览过 ⇒ 已存在 361 条 `rawKv=''` 的占位行（其中最新 playAt 是账号最近一局）。
- 于是首次登录时：`countMatches>0`（不强制全量）、`maxPlayAt != null`（`localEmpty=false`）、`fullRestorePending=false`
  ⇒ `fullMode=false` ⇒ `since = maxPlayAt − 1 天` **增量**。
- 官方抓取（近 30 天）把近期行补成真行并清掉同秒占位；**更早的 361 条占位行不在抓取窗口、也不在增量水位内，永久留空**。

**结论**：不是"设计如此"，而是「**占位行污染了『本地为空/水位』判据**」的缺陷。多账号设备上，凡是先被别人看过、后在本机首次登录的账号都会中招（不是 210888556 个例）。
**修复方向（下轮）**：
1. `localEmpty` / 强制全量判据改用**本人真行**（`rawKv <> ''`）：新增 `maxOwnPlayAt`/`countOwnMatches`，真行为 0 ⇒ `since=null` 全量；
2. 恢复水位同样用 `maxOwnPlayAt`，避免占位行把增量窗口顶到最新；
3. 可选：账号首次激活时清掉该 uid 的全部占位行，再由全量恢复以真行重建。

> 在 B 方案下这条与天梯无关，但仍影响本地统计（全史 KDA 缺失）与本地段位分，建议随后修。

---

## 2. 210888556 逐函数核查（承接上一版，保留有效部分）

### 2.1 足迹
- 绑定：`attested=true`（05:13:25Z，evidence 重建；A13 删除前的 `bind_key=1e5d9aff…`）。
- usage：今日 `auth_ok n=2`（05:13/05:25Z，1.0.6）；11-18 有 3 次 `upstream_timeout`（v9 时代）。
- events：今日 `preflight_ok×3 + mint_ok×3`。
- matches：云 656 / 赛季 7.2 内 97 局（占位 0）；无未来时间行。
- ladder：7.0=500（历史行）、7.1=9000（n=559，钳位区间内）、7.2=2600（n=97，区间内）；`visible=1`。

### 2.2 逐函数
| 函数 | 行为 | 判定 |
|---|---|---|
| `arco-auth` | evidence 签发 attested 票；绑定命中零上游 | ✅ 正常 |
| `arco_submit_ladder_score` | 403 `ladder: attested session` | ✅ 设计内（B 方案将删闸） |
| visibility / ranking / season_status / friend reports | 无 `av` 闸，正常 | ✅ 正常 |
| `arco_client_event_bump` | 正常落库 | ✅ 正常 |
| matches RLS / accounts / level_stats | 读写正常 | ✅ 正常 |

### 2.3 缺陷 D-1（403 误判）
见 §1.1。B 方案删闸后自然消失；若未来重新引入任何"业务 403"，仍需修 401/403 分类。

### 2.4 缺陷 D-3（首次登录未全量）
见 §1.3。与本账号直接相关：361 条旧局 KDA 缺失、30 个 playAt 从未下行。

---

## 3. B 方案执行清单（**待你批准**；本轮不执行）

### 3.1 Phase 0 · 备份（**已完成，只读**）

| 对象 | 文件 | 行数 | sha256 |
|---|---|---|---|
| `arco_usage_daily` | `.agent_work/ops/v10/arco_usage_daily_export_2026-11-19.csv`（+ `.json` / `.meta.json`） | 547 | `e5b101b0…a905a842` |
| `arco_auth_binding` | `.agent_work/ops/v10/arco_auth_binding_export_2026-11-19.json` | 6 | `f1201565…81861fb47` |

> 绑定表 6 行全部是 A13 后重绑的 attested 行（183375975 / 210888556 / 261958214 / 277195128 / 318557423 / 350347778），只含哈希与标志，无凭据。

### 3.2 Phase 1 · PG 迁移（M4）

```sql
-- 1) 天梯 RPC 恢复无闸版（用 .agent_work/ops/v10/rollback_m2_ladder_gate.sql，已与线上 v9.2 逐字 diff 过）
-- 2) 删除绑定信任链
DROP FUNCTION IF EXISTS public.arco_admin_verify_binding(text);
DROP FUNCTION IF EXISTS public.arco_admin_revoke_binding(text);
DROP TABLE IF EXISTS public.arco_auth_binding;
-- 3) 删除 usage 统计链（先确认导出完整）
DROP FUNCTION IF EXISTS public.arco_usage_bump(text, text, text, text);
DROP FUNCTION IF EXISTS public.arco_usage_bump(text, text, text, text, text);
DROP FUNCTION IF EXISTS public.arco_usage_report(integer);
DROP TABLE IF EXISTS public.arco_usage_daily;
```
保留：`arco_client_events` + `arco_client_event_bump`（明文 uid、无盐、限频、90 天清理）。

### 3.3 Phase 2 · `arco-auth` v11（纯签名机）

删除：evidence 解析/校验、`bindingLookup`/`upsertBinding`、`attested`/`av` claim、`verifyRolesWithMihoyo` 整段、`ARCO_UPSTREAM_VERIFY` 开关、`bumpUsage`/usage 短码。
保留：`POST`/body 形状校验（cookieToken 8–256、accountId 6–20 位数字、gameUid 6–12 位数字）、**build 闸（ARCO_MIN_BUILD=63 不动）**、60s 防重放 token 缓存、脱敏日志（uid 掩码）。
签发：`sub=u<gameUid>`，无 `av`。**不再要求 evidence** ⇒ 1.0.5/vc63 也能正常换票。
部署：Management API `functions/deploy`（v11）；探针矩阵见 §3.6。

### 3.4 残余风险（你已接受，写入口径）

- 任何人反编译 APK 后，可对任意 `game_uid` 换票（publishable key + 函数 URL 都是公开的）。
- 可写该 uid 的假 matches（P0 闸：单批 ≤500、每用户 ≤5 万、全表 500 万），
  每行 80 分抬高钳位上界 ⇒ 可把榜分推到钳位上限（分数上限 100 万）。
- 可切换任意 uid 的榜单可见性、污染公开同玩视图。
- **不再有服务端身份锚点**；剩下的约束只有：RLS（会话只能写声称的那个 uid）、P0 容量闸、build 闸、事后人工删除/封禁、监控 SQL。
- 结论：**天梯从"防伪"降级为"诚实玩家自证 + 事后治理"**。这是 B 方案的既定代价。

### 3.5 Phase 3 · 密钥与脚本

- `DELETE /v1/projects/{ref}/secrets` 删除 `ARCO_USAGE_SALT`（**DELETE 方法 + `["名字"]` body**）；本机 Windows 用户环境变量 `ARCO_USAGE_SALT` 一并删除（我可代删，需你批准）。
- `ARCO_UPSTREAM_VERIFY` 从未设置过，v11 代码移除即可。
- `tools/arco_stats.py` 归档到 `.agent_work/ops/v10/`（它依赖已删的 `arco_usage_report`）。
- `runbook.md`：admin 解锁/撤销章节标记失效；新增"伪造行处置"（按 uid 删 matches/ladder 行、封 build 版本等）。

### 3.6 Phase 4 · 验证矩阵（部署后立即执行）

1. `build=62` → 503 `update_required`（闸未松动）。
2. `build=63` **无 evidence** 的新三元组 → 200（旧客户端可用的证明）。
3. 任意 uid 的 body → 200，JWT 无 `av`。
4. 用该票 `POST /rest/v1/rpc/arco_submit_ladder_score`（测试 uid + 真实赛季）→ 200/204（闸已删）；用测试 uid 的钳位区间核对入库分数。
5. `select count(*) from arco_auth_binding` → 报错（表不存在）；`arco_usage_daily` 同上。
6. 真机 1.0.6：切 210888556 → 同步 → 7.2 榜分从 2600 更新到本地计算值（预期 ~2740）→ 端外天梯页显示同步。
7. 真机 1.0.5/vc63（若手上有旧包）：换票/同步恢复（证明不再依赖 evidence）。

### 3.7 回滚

- 绑定表/usage 表已 drop，**不可在线恢复**；回滚只能重建空表 + 从导出文件回灌（usage 547 行、binding 6 行）。
- `arco-auth` 回滚 = 重新部署 v10 bundle（工作区 `supabase/functions/arco-auth/index.ts` 在 git 中有 v10 版本可对照）。
- 天梯 RPC 回滚 = 重新执行 `m2_ladder_attested_gate.sql`（会恢复闸；但此时已无绑定表，所有票都无 `av` ⇒ 闸等于不生效，除非同时恢复绑定链）。

---

## 4. 人工待办（更新版）

| # | 事项 | 谁做 | 说明 |
|---|---|---|---|
| 1 | **批准 §3 执行清单** | 你 | 说「批准执行」即开始；本轮不动 |
| 2 | 发布 1.0.6/vc64 | 你 | **不再紧急**：B 方案下 1.0.5/vc63 也能换票同步；仍建议发（图表修复、回执分级、长期统一） |
| 3 | 是否代删本机 `ARCO_USAGE_SALT` 环境变量 | 你一句话 | 线上 secret 我会走 Management API DELETE；本机用户环境变量需你授权（或你自己在「系统属性→环境变量」删） |
| 4 | 是否修 D-3（首次登录全量恢复） | 你决定 | 建议下一轮修；不修则新账号旧局 KDA 永久缺失（不影响 B 方案） |
| 5 | Windows 包 | 你 | 共享代码已含 1.0.6 逻辑；按你的发布流程重打即可，B 方案不强制 |

**不需要你做**：任何 SQL、任何绑定表/usage 表操作、任何「解锁」动作（删闸后自动解锁）。

---

## 5. 下轮建议（非本轮范围）

1. D-3 修复：`localEmpty`/水位改用 `rawKv<>''` 的本人真行；真行为 0 ⇒ 全量恢复。
2. 若未来重新引入业务 403：`CloudBaseGateway` 区分 401（作废重取）与 403（业务拒绝，不重放）。
3. 监控：B 方案后新增「单 uid 单日 matches 增量 TopN」「榜分跳变」两条只读 SQL 作为滥用预警（并入取数手册）。
4. `tools/arco_stats.py` 若要保留运营视图，改读 `arco_client_events`（口径会变窄）。

---

## 6. 证据附录

- 导出：`arco_usage_daily` 547 行 / 2026-10-15~11-19 / CSV 61,744 B / sha256 `e5b101b0274b7de780e0459819b894ff75a08871f18f7ebcc996c744a905a842`。
- 绑定：6 行 attested / sha256 `f1201565b7f2769e61cbf141cc8644d95fcab636c6769396588592d81861fb47`。
- 代码：`SyncOrchestrator.kt:246/532/661/667`、`MatchDao.maxPlayAt/count`（无 rawKv 过滤）、`CloudBaseGateway.call/classifyRpcStatus`、`PeerRepository.publicRowToMatchEntity`（rawKv=""）。
- 真机：`2162f16c` / 1.0.6/vc64；日志 `Cloud restore throttled: skipped_not_due`、`submit ladder score failed ×2 / Unauthorized`；events `preflight_ok×3 + mint_ok×3` vs usage `auth_ok×2`。
- 数据：本地 626（265 真 + 361 占位，361 个 playAt 全在云端）；云端 656；7.2 本地 97 局（占位 0）。

---

## 7. 执行记录（2026-11-19 · 用户「全部批准，开始改造」）

### 7.1 Phase 1 · PG M4（已完成）

- 执行文件：`.agent_work/ops/v10/m4_remove_gate_binding_usage.sql`（事务内，带行数守卫：binding=6 / usage=547，任何不符整体回滚）。
- 结果：
  - `arco_submit_ladder_score` 恢复 v9.2 无闸版（`prosrc` 中无 `v_av`）。
  - `arco_admin_verify_binding` / `arco_admin_revoke_binding` **已删除**；`arco_auth_binding` **已 drop**。
  - `arco_usage_bump`（两个重载）/ `arco_usage_report` **已删除**；`arco_usage_daily` **已 drop**。
  - `arco_client_events` 保留（62 行，未受影响）。
- 归档：`archived_usage_functions.json`（删除前完整函数定义）、`archived_tables_meta.json`（列/索引/策略/授权）、`m4_remove_gate_binding_usage.sql`。

### 7.2 Phase 2 · `arco-auth` v11 纯签名机（已完成）

- 源码：`supabase/functions/arco-auth/index.ts`（快照 `.agent_work/ops/v10/arco-auth_v11_index.ts`）。
- 删除：evidence 解析/校验、绑定 lookup/upsert、`attested`/`av`、上游验证整段、`ARCO_UPSTREAM_VERIFY`、usage 上报。
- 保留：body 形状校验、build 闸（`ARCO_MIN_BUILD=63`）、60s 防重放 token 缓存、脱敏日志。
- 部署：Management API `POST /functions/deploy?slug=arco-auth`（multipart: `metadata` + `file`）。
  部署响应 version=22，随后 GET 显示 **version=23 / ACTIVE**（平台内部修订号 +1；`updated_at` 未变，运行时实测仍是 v11）。
- 探针（线上实测）：
  | # | 请求 | 结果 |
  |---|---|---|
  | 1 | `build=62` | **503 `update_required`** |
  | 2 | `build=63` 无 evidence | **200**，JWT `sub=u999999005`，**无 av** |
  | 3 | evidence 形状非法 | **200**（字段被忽略） |
  | 4 | cookieToken 过短 / gameUid 非法 | **400 `bad_request`** |
  | 5 | 用签发票提交 `arco_submit_ladder_score`（测试 uid 999999005 / 7.2） | **204**，入库后已清理探针行 |
  | 6 | `arco_auth_binding` / `arco_usage_daily` 查询 | 表不存在 |

### 7.3 Phase 3 · 密钥与脚本（已完成）

- 云端 `ARCO_USAGE_SALT`：Management API **DELETE** 成功，GET `/secrets` 已无该名字。
- 本机 Windows 用户环境变量 `ARCO_USAGE_SALT`：已删除并复核为 absent（用户批准）。
- `tools/arco_stats.py` → 归档为 `.agent_work/ops/v10/arco_stats.py.archived`（依赖已删的 `arco_usage_report`）。
- `.agent_work/ops/v10/runbook.md` 已重写为 v11 口径：删除历史 unlock/revoke/再锚定章节，新增伪造行处置与只读监控 SQL。

### 7.4 Phase 4 · 真机冒烟（Redmi K30 5G / `2162f16c` / 1.0.6 vc64）

- 屏幕纪律：开工验 `mWakefulness=Awake` / `mScreenState=ON` / keyguard `showing=false`；收工恢复
  `stayon=false` / `screen_off_timeout=600000`。
- 冷启动（force-stop 后重启）：
  - `ArcoAuth: cookie_token 派生成功`；
  - 遥测 `preflight_ok` + `mint_ok`（210888556，`last_at=05:49:16Z`）⇒ **v11 换票成功**。
- 210888556：强制同步后云端 7.2 榜分 **2600 → 2740**（= 本地计算值，无 `submit ladder score failed`）；
  端外天梯页显示 **排名第 5 / 巨匠 3 星 / 2740 分**。
- 账号切换（原「同步失败·云端恢复失败」路径）：切到 277195128 → 同步成功，云端 7.2 行
  `updated_at` 从 **11-06 → 11-14**（分数 1200 = 本地值），无失败回执；随后切回 210888556。
- 我的页：云端同步区无失败回执；账号列表/头像/勾选正常。
- `logcat -b crash` 全程为空（crash=0）。
- 截图：`.agent_work/ops/v10/smoke_01_home.png` … `smoke_07_back_to_210888556.png`。

### 7.5 D-3 修复与 1.1.0/vc65（2026-11-19 用户批准「自行决策，完成遗留项」）

> vc65 为 D-3 阶段的中间构建（未发布）；随后完成 rawKv 移除，最终构建为 **vc66**，见 §7.7。

**代码**
- `MatchDao` 新增 `countOwnMatches` / `maxOwnPlayAt`（`rawKv <> ''`）；`count` / `maxPlayAt` 保留，
  但 KDoc 明确标注**不得用于云恢复判据**。
- `LocalRepository` 透传两个新方法；`SyncOrchestrator` 四处切换：强制全量判空、恢复水位快照、
  官方抓取前后增量计数；`CloudSyncPolicy` 的参数文档同步改为 `maxOwnPlayAt`。
- 回归测试：`ArcoDatabaseDesktopTest.ownRowPredicatesIgnorePeerPlaceholdersForCloudRestore`
  （Room 真实库：占位行不计数、水位只认本人行；仅占位 ⇒ `maxOwnPlayAt=null` ⇒ FULL）。
- 版本：**1.1.0 / versionCode 65**，四处同步（`app/build.gradle.kts`、`PlatformEnv.desktop`、
  `desktop/build.gradle.kts`、`DesktopPlatformEnvTest`）。

**构建/测试**
- `:shared:desktopTest` + `:app:testDebugUnitTest` 全绿；`:app:assembleRelease` 成功；
  `:desktop:packageGreenZip` 成功。
- APK：`app/build/outputs/apk/release/app-release.apk`，sha256 `be04d6ee14f7aa3de22c06265afed3ec4459979f6e2dc2e73c259d6012e542d4`。
- Windows：`desktop/build/greenZip/Arco-1.1.0-windows-x64.zip`，sha256 `3d87c8b4b79a881553edb665f916ac29f45d4d618a92d924ed972ee3ebc3a69d`。
  🔴 按 2026-11-16 用户裁决 **Windows 版已终止**（1.0.5 为最后交付版）⇒ 该 zip **仅供构建校验，不交付**；
  桌面源码仅随版本号同步修改以满足 `DesktopPlatformEnvTest`。

**真机验证（K30 `2162f16c`，1.1.0/vc65 覆盖安装）**
- 用 210888556 模拟首次登录：先完整备份 DB（`.agent_work/ops/v10/device_db_backup_1019/`），
  仅删除其 265 条本人真实行，保留 361 条同玩占位行（`rawKv=''`）。
- 冷启动日志：`本机无本人战绩 ⇒ 强制全量同步（占位行不算）` → `Cloud restore mode=FULL`。
- 结果：本地 210888556 **647 真行 / 0 占位**（原 265 真 + 361 占位）；361 个旧占位 playAt
  **全部**被真行替换（0 丢失）；与云端 656 行比对：**0 条本地多出**、**9 条云端行被既有
  「串号防回灌」策略剔除**（预期行为）；647 行 KDA 与云端逐行 **0 不一致**；
  云端 126 条 null KDA − 本地 117 = 正好 9 条被剔行。
- UI：首页场次 533 / 胜率 40.4% / KDA 1.61（全史真行口径）；端外天梯 2740 分第 5 名正常；
  我的页云端同步无失败回执；`logcat -b crash` 为空。
- 复启第二轮：`Cloud restore throttled: skipped_not_due`（增量，符合预期）。
- 设备已恢复 `stayon=false` / `screen_off_timeout=600000`；临时 APK/DB 已删除。
  本机库保留修复后的 647 真行状态（备份可回滚）。

### 7.6 发包前状态（2026-11-19）

**已就绪**
- Android 1.1.0/vc66 APK（sha256 `bc4e31a264e81603873c09396c13033228617b649ff523e4554d15a44cb7a29a`）；
  服务端 v11 已在线；D-3 与 rawKv 移除均已真机闭环。
- `ARCO_MIN_BUILD=63` 不变：vc66 直接过闸；旧 1.0.5/vc62 仍按强更设计被拒（预期）。

**仍需用户执行的发布动作（非代码阻塞）**
1. 生成/签名 `arco-update.json`（versionName 1.1.0 / versionCode 66 + 发布说明），
   K1 签名并校验 `Verified OK`。
2. 上传 Release：仅 Android `Arco-1.1.0.apk`（Windows 版已终止，不交付）；
   先推 `.sig` 再推清单，purge jsDelivr 整分支并四镜像复验。
3. 发布后观察 1.1.0 心跳/同步日志（`arco_client_events`）。

**已知非阻塞项**
- 1.0.6/vc64 从未发布，本次直接以 1.1.0/vc66 覆盖，无版本跳跃问题。
- D-1 已随天梯闸删除消失；未来若重新引入业务 403 再修 401/403 分类。
- Windows zip 仅构建校验（sha256 `ce3fd1e7db5127d377af12d50aa3163e03dab9cba8514278ff8f34b330e552bf`），
  按 2026-11-16 裁决不交付、不做桌面启动冒烟。

---

### 7.7 rawKv 彻底移除（2026-11-19 用户批准；1.1.0/vc66）

**决策**
- `matches` 新增 `source`（official / cloud / peer）与 `fetchedByUid`（官方实际拉取凭据 uid）。
- rawKv 仅允许出现在**迁移路径**：Room 8→9 与旧 `.arco` v1 备份解码器；新实体/DAO/同步/孪生零引用。
- 备份 schema 1→2：旧 App 以「版本不支持」干净拒绝新备份；新 App 兼容导入 v1。
- 孪生判据改为：official 行要求 `fetchedByUid` 相同；cloud/peer 行作为被判方通配（方向性不变）。

**代码**
- `MatchEntity` 删除 `rawKv`，增加 `source`/`fetchedByUid`；Room v9 重建表。
- DAO：`countOwnMatches` / `maxOwnPlayAt` / `ownLikeUids` / `deletePeerPlaceholders` 全部改 `source`。
- 写入方显式标记：官方拉取 official + 实际凭据 uid；云恢复 cloud；同玩占位 peer。
- 解码链：`GameRecord` 不再携带原始 kv；`GameRecordsDecoder` 只保留语义 kv（击杀/阵亡/助攻）。
- 备份：`SCHEMA_CURRENT=2`；`BackupLegacyV1` 仅用于把旧 rawKv 一次性映射成 source。
- 孪生：`ReplicaMatchRepairPolicy` 改用 source+fetchedByUid；真实同玩双号同秒同 KDA 不误删。

**验证**
- `:shared:desktopTest` + `:app:testDebugUnitTest` 全绿（含 Room 8→9 直测、v1 备份导入、孪生事故形态）。
- 真机 K30 `2162f16c`：vc65→vc66 覆盖安装，DB v8→v9 真实迁移。
  - 迁移前 8105 行（rawKv：`''` 6229 / `'[]'` 705 / 真 JSON 1171）；迁移后 8106 行（+1 新同步行）。
  - 逐行期望映射 **0 缺失、0 不一致**；`rawKv` 列已消失；
    source 分布 = **cloud 705 / official 1172 / peer 6229**（与旧语义逐类吻合）。
  - 210888556：386 cloud + 261 official、0 peer；首页 533 场 / 40.4% / 2740 分不变；
    逐局记录与端外天梯正常；`logcat -b crash` 为空。
- grep 审计：生产代码 rawKv 仅剩 Room 迁移与旧备份解码器；转写代码（OwnRecordsClient /
  GameRecordsDecoder / GatewayModels）已零 rawKv；后端无 raw_kv 列/函数。
