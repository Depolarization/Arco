# Windows 安全审计（第二轮·聚焦）

> 取证：2026-10-19，纯静态（只读 `.kt` / `.sql` / `.kts`；**未跑 gradle、未 adb、未联网**）。
> 前置报告 `.agent_work/WIN-SECURITY-1.0.2.md` 已覆盖项（签名逐项取证、无密钥残留、出口域名、jlink 8 模块、`arco-update.json` 零校验取证）**不复述**，本文只写补充与修正。

---

## 结论摘要

1. 🔴 **`arco_matches` 没有 `cloud_uid ↔ game_uid` 绑定**：任何登录用户可直写 PostgREST 往**别人的 game_uid** 名下塞对局，污染其同玩者战绩墙、并把其天梯 `updated_at` 顶到未来（`pg-ddl.sql:20` + `ladder-v2.sql:258-272`）。
2. 🔴 **天梯分数服务端零校验**：`arco_submit_ladder_score` 直接把客户端给的 `p_score` 落库（`ladder-v2.sql:267-273`）⇒ **不改包也能刷榜首**，混淆客户端连防线都不是（§B4）。
3. 🔴 **`.arco` 备份可被定向伪造**：口令是 6 段明文拼片（`BackupCodec.kt:44`），Windows 无混淆 ⇒ 直接可读 ⇒ 可构造超限大文件 OOM、本地库灌水、以及**自己 gameUid 的伪造对局**（`BackupRepository.kt:107-111` 零校验）。
4. 🟡 **`arco_seasons` 是无闸的全局可写表**（`pg-ddl.sql:66-69`，`p0-hardening.sql:150` 明确「不挂」触发器）⇒ 全端赛季窗口可被投毒 + 客户端下行 OOM。
5. 🟢 **注入面不存在**：所有写路径要么走白名单表 + URL 编码，要么走具名 RPC body；`EXECUTE format()` 只出现在 `p0-hardening.sql:129/137` 且用 `%I` 转义标识符。
6. 🟢 **本地凭据与日志纪律达标**：DPAPI 整文件加密 fail-fast、`toString` 全掩码、`CloudException` 消息零脱敏泄漏、无用户可控串进日志、无 `as` 硬转崩溃面。
7. **明确建议**：给 Windows 加混淆 = **不做**；OV 代码签名 + 更新清单签名 = **公开分发前必做**。

---

## §A 数据库与网络攻击面

### A.0 先说取证前提（会影响下面每一条的可信度）

- `pg-ddl.sql` 是**过期快照**：文件头环境 ID `mw-mb1-d0g66zqrs01c46114`（`pg-ddl.sql:1`）与 `ladder.sql:4` 的 Supabase 项目 `auvlvmmvelfdovwbhlvv` 不同；其 `arco_matches` 仍含 `result` / `raw_kv` / `synced_at` / `level_id`（`pg-ddl.sql:9,11,13`），而这些列已被 `ops/arco_ops_slim.sql:18-21` 与 `p0-hardening/drop_redundant_columns.sql:14` 删除。**本文引用它时只取 RLS/GRANT 语义，不取列清单。**
- 未连线上库。**Supabase 对 `public` schema 新表有 default privileges，会默认给 `anon`/`authenticated` 授全权**；本工程只在 `arco_ladder_scores` 上做了显式 `REVOKE`（`ladder-v2.sql:372-375`）。证据：`ops/arco_ops_slim.sql:40` 注释明写「重建视图后 GRANT 不继承，须显式重授」。⇒ **未显式 REVOKE 过的表，实际权限矩阵属「未定」，必须用 `has_table_privilege` 现查。**

### A.1 RLS 与 GRANT 矩阵

| 对象 | RLS | 策略形态 | anon | authenticated | 定级 |
|---|---|---|---|---|---|
| `arco_matches` | 开（`pg-ddl.sql:17`） | own-only（`cloud_uid = jwt sub`，`:19/:20`） | 无 GRANT | `SELECT, INSERT, UPDATE, DELETE`（`:18`） | 🔴 见 A.1.1 |
| `arco_level_stats` | 开（`:32`） | own-only（`:34/:35`） | 无 GRANT | `SELECT, INSERT, UPDATE, DELETE`（`:33`） | 🟢 |
| `arco_accounts` | 开（`:45`） | own-only（`:47/:48`） | 无 GRANT | `SELECT, INSERT, UPDATE, DELETE`（`:46`） | 🟢 |
| `arco_seasons` | 开（`:66`） | 读 `USING(true)` 全员；写只要 `ann_id IS NOT NULL AND parsed_by >= 1`（`:68/:69`） | 无 GRANT | `SELECT, INSERT`（`:67`） | 🟡 见 A.1.2 |
| `arco_ladder_scores` | 开（`ladder.sql:83`） | 读 `USING(true)`；**无任何写策略**（`:92-94`） | `SELECT` + 读榜 RPC | `SELECT` + 写 RPC + 读榜 RPC | 🟢 设计正确 |
| `arco_public_games`（视图） | 不适用 | **无 `security_invoker`** ⇒ 以属主身份跑、绕过基表 RLS | 已 `REVOKE`（`ops/arco_usage_report.sql:71`） | `GRANT SELECT`（`ops/arco_ops_slim.sql:41`） | 🟢 有意留档（`arco_usage_report.sql:56-60`） |
| `arco_level_heat` | 文档称开且不授权直读（`.trae/specs/windows-port/spec.md:54`） | 走 `arco_heat_series` RPC | 同左 | 同左 | **未定** —— DDL 不在 `.agent_work`（已列全仓 13 个 `.sql` 核实） |

**A.1.1 🔴 高 · `arco_matches` 缺 `cloud_uid ↔ game_uid` 绑定 ⇒ 可写他人名下**

证据链：
- INSERT 策略只校验 `cloud_uid = current_setting('request.jwt.claims')::json->>'sub'`（`pg-ddl.sql:20`），**对 `game_uid` 零校验**；`game_uid` 唯一约束是 `length <= 32`（`p0-hardening.sql:78`）。
- 客户端直写路径确认存在：`CloudBaseHttpImpl.pgInsert` POST `/rest/v1/arco_matches`（`CloudBaseHttp.kt:78-95`），表名在 `ALLOWED_TABLES` 内（`:59-62`）。

两条可利用的后果：
1. **污染他人同玩者战绩墙**：视图就是 `SELECT play_at, game_uid, result_raw FROM arco_matches`（`ops/arco_ops_slim.sql:37-38`），无 `security_invoker` ⇒ 任何人读得到。攻击者 POST 一行 `cloud_uid=<自己 sub>, game_uid=<受害者 uid>, play_at=<任意>`，受害者 App 的同玩列表就多一条「他在这个时刻玩了 / 赢了」。客户端 `PeerRepository.fetchAndStore` 直接落库展示（`PeerRepository.kt:46-50`），**没有任何时间合理性或来源校验**。
2. **篡改他人天梯 `updated_at`**：`arco_submit_ladder_score` 读 `max(m.play_at) FROM arco_matches WHERE m.game_uid = v_uid`（`ladder-v2.sql:258-260`）—— **无 `cloud_uid` 过滤** ⇒ 攻击者给受害者塞一行 `play_at = 9999999999`，受害者下次上报分数时 `updated_at` 就是那一年，且 `ON CONFLICT ... GREATEST(s.updated_at, EXCLUDED.updated_at)`（`:272`）把它**固化**。该时间戳是「同玩者」判定的依据。

**最小修**：一条 `BEFORE INSERT` 触发器 `IF NEW.cloud_uid <> 'u' || NEW.game_uid THEN RAISE`。

**A.1.2 🟡 中 · `arco_seasons` 是无闸的全局可写表**

- `GRANT SELECT, INSERT ... TO authenticated`（`pg-ddl.sql:67`）+ 写策略只要求 `ann_id IS NOT NULL AND parsed_by >= 1`（`:69`）⇒ **任何登录用户可插任意赛季窗口**。
- `p0-hardening.sql:150` 明确「`arco_seasons` 是全局表……**不挂**（触发器）」⇒ **三档闸（批量 / 每用户 / 全表）在这张表上完全不存在**。
- 后果①：赛季窗口是段位模拟的输入（`SyncOrchestrator.kt:647-659` 传 `playStart/playEnd/wholeStart/wholeEnd` 给 `simulate`）⇒ 投毒即全端段位计算错乱。
- 后果②：客户端下行 `seasons` 用 `pagedSelect` **无显式 limit**，只有 `MAX_PAGES = 1_000 × PAGE_SIZE = 200`（`CloudBaseGateway.kt:67,73,322-337`）⇒ 最坏 20 万行进内存 `List<Map>`，每个客户端每次同步都受牵连。这是当前**最便宜的资源耗尽口**。

**A.1.3 🟢 `arco_ladder_scores` 是全仓唯一做对了写面的表**

- 表级 `REVOKE INSERT, UPDATE, DELETE, TRUNCATE FROM anon, authenticated`（`ladder-v2.sql:373-374`）+ **无写策略** ⇒ RLS 层与权限层**双重阻断**；自测段用 `SET LOCAL ROLE authenticated` 实测 INSERT/UPDATE/DELETE 全部 42501（`ladder-v2.sql:579-626`）。
- `REVOKE ALL ... FROM PUBLIC` 先于具体角色（`ladder-v2.sql:372`）—— 纪律正确（`arco_usage_report.sql:49-50` 记录了「漏撤 PUBLIC ⇒ anon 仍可调」的实测踩坑）。

### A.2 写路径 / 注入面 / `search_path`

**结论：无字符串拼 SQL 的注入面。**

- 天梯三条写路全部收敛为 `SECURITY DEFINER` RPC：`arco_submit_ladder_score`（`ladder-v2.sql:192`）、`arco_set_ladder_visibility`（`:289`）、`arco_ladder_ranking`（`:326`）。
- 三个函数的 `search_path` **全部固定**：`SET search_path = public, pg_temp`（`ladder-v2.sql:196 / 293 / 337`）；`arco_guard_stmt` 同样固定（`p0-hardening.sql:93`）；`arco_level_stats_retention` 同样（`db-fix/level_stats_retention.sql:55`）；`arco_usage_report` 同样（`ops/arco_usage_report.sql:32`）。**四处全中，无一遗漏。**
- 函数体内**没有** `EXECUTE format(...)`。全仓唯一的动态 SQL 是 `p0-hardening.sql:129` 与 `:137`：
  ```sql
  EXECUTE format('SELECT count(*) FROM public.%I WHERE cloud_uid = $1', TG_TABLE_NAME)
  ```
  表名来自 `TG_TABLE_NAME`（触发器上下文，攻击者不可控）且用 `%I` 做标识符转义，值走 `$1` 绑定 ⇒ **不是注入面**。
- `arco_matches` / `arco_level_stats` / `arco_accounts` / `arco_seasons` 走 PostgREST 直写（不进函数）⇒ 天然没有函数注入面，**但也因此没有归属校验**（回到 A.1.1 / A.1.2）。

### A.3 客户端拼接（PostgREST URL / JSON）

**结论：无注入、无越权的现实路径。**

| 拼接点 | 位置 | 是否编码 |
|---|---|---|
| 表路径 | `CloudBaseHttp.kt:114-115`、`CloudBaseGateway.kt:282` | 表名来自 `ALLOWED_TABLES` 白名单并 `check()`（`CloudBaseHttp.kt:59-62,79,98`）；RPC 名来自 `const`（`CloudBaseGateway.kt:60-62`） |
| `cloud_uid` | `CloudBaseGateway.kt:142,147` | ✅ `enc()` = `URLEncoder.encode(v,"UTF-8")`（`:354-355`） |
| `gameUid` | `CloudBaseGateway.kt:142,147` | ✅ `enc()` |
| `play_at` 区间 | `CloudBaseGateway.kt:166-167` | ✅ `enc(fromSec.toString())` / `enc(toSec.toString())` |
| `p_season` / `p_score` / `p_visible` / `p_before_*` / `p_include_uid` | `CloudBaseGateway.kt:187-205, 220-226` | ✅ 全走 **JSON body**，PostgREST 具名参数绑定，无 URL 拼接 |
| `PAGE_SIZE` / `LEVEL_STATS_KEEP` / `offset` | `CloudBaseGateway.kt:67,70,143` | ✅ 全是编译期常量或自增整数 |

服务端对 RPC 入参的独立校验（即便客户端被改也拦得住）：`p_season` 长度 1..64（`ladder-v2.sql:215-218`）、`p_score ∈ [0,1000000]`（`:220-223`）、`p_visible ∈ {0,1}` 且 boolean 重载已删（`:303-306` + `:655-657` 断言其不存在）。

**唯一「未校验直接拼」的**是自增的 `offset`（`CloudBaseGateway.kt:143,151`），值恒为 `PAGE_SIZE × n`，非外部可控。

### A.4 配额与滥用

**三档闸确实在服务端，客户端绕不过**（这点旧报告未展开，此处补齐）：

| 闸 | 阈值 | 证据 |
|---|---|---|
| 单次批量 | ≤ 500 行 | `p0-hardening.sql:97,156`（matches/stats）、`:170`（accounts 为 10） |
| 每用户行数 | ≤ 50 000（accounts ≤ 100） | `p0-hardening.sql:98,156,163,170` |
| 全表硬闸 | ≤ 5 000 000（accounts ≤ 1 000 000） | `p0-hardening.sql:99,137-142,156` |
| 单行体积 | `raw_kv` ≤ 4096 B；`game_uid` ≤32 / `level_id` ≤64 / `result` ≤32 | `p0-hardening.sql:73-80` |
| 天梯每用户 | 本人行数 ≤ 赛季数 + 4 | `ladder-v2.sql:234-246` |
| 天梯全表 | ≤ 2 000 000 | `ladder-v2.sql:248-253` |
| 读榜 limit | 服务端钳 `[1,100]` | `ladder-v2.sql:347`（`least(greatest(coalesce(p_limit,100),1),100)`） |

- 闸的**可见性保证**：`arco_guard_stmt` 是 `SECURITY DEFINER`（`p0-hardening.sql:92`），`§0` 预检（`:20-27`）确认执行角色 = 表属主且 `bypassrls=true` ⇒ 全表计数真的看得到全表。正/负向自测 6 组齐备（`p0-hardening.sql:231-302`），失败即 `RAISE EXCEPTION` 整事务回滚。
- 触发器只挂 `AFTER INSERT`（`p0-hardening.sql:152-170`），UPDATE/DELETE 不挂 —— 注释理由（`:172-173`）是「没有对应 RLS 策略 ⇒ 影响 0 行」，**成立**。

**🔴 但配额只管「行数」，不管「分数真实性」**：`arco_submit_ladder_score` 把 `p_score` 原样 upsert（`ladder-v2.sql:267-273`），服务端**没有任何一段 SQL 重算或交叉校验分数**。
- 攻击成本极低：拿到自己 cookie → 换一张 JWT（`ArcoAuthClient.kt:117-162`）→ `POST /rest/v1/rpc/arco_submit_ladder_score {"p_season":"7.1-...","p_score":1000000}` → 榜首。
- 归属闸（`arco_accounts` 反查，`ladder-v2.sql:226-232`）挡得住「写别人行」，**挡不住「给自己写假分」**。
- 这是**竞技完整性**问题，不是机密性问题 ⇒ 定级 🔴（对天梯运营而言）/ 🟢（对用户数据而言）。

**公开榜被爬的代价 🟢 低**：读榜 anon 可调（`ladder-v2.sql:384-385`），单次 ≤100 行、有 `WHERE visible = 1` 部分索引（`:150-152`）。爬全量要翻页，速率无限制但数据本身是公开的（`game_uid` 与 `arco_public_games` 已暴露的同源，`ladder.sql:51` 自己写明）。真实代价只有 Supabase 的 egress，不是信息泄露。

### A.5 错误信息泄露

**结论：脱敏纪律到位，零凭据/URL/JWT 泄漏。** 逐条核对：

- 所有网络异常收敛成 `CloudException.Transport(null)`，注释明写「异常消息可能含 URL，不外传」（`CloudBaseHttp.kt:136-139`）、`ArcoAuthClient.kt:143-146` 同款、`CloudBaseGateway.kt:302-304` 同款。
- `CloudException` 五个分支的消息**全是固定中文字面量**，无插值（`CloudBaseHttp.kt:39-51`）；唯一带变量的是 `ProtocolChanged(missing)`，`missing` 是代码里的常量名（`"pg_select_body"` / `"jwt_token"` / `"jwt_expires_at"`，`:106,159,160`）。
- `CloudToken.toString()` 只打 JWT 长度（`ArcoAuthClient.kt:88-89`）；`ScanCredential.toString()` 打掩码 UID + cookieToken 长度（`:52-54`）。
- 服务端错误原文不进消息：`ArcoAuthClient.kt:148-158` 只取 `error` 短码做分类，不把响应体塞进异常。
- 唯一的 `p_` 值回显在服务端 SQL 的 `RAISE EXCEPTION` 里（如 `ladder-v2.sql:305` 把 `p_visible` 实际值写进消息）—— 那是**攻击者自己传的值**，回显给攻击者不构成泄露。

🟡 **两处残留（不涉凭据，但会进日志文件）**：
1. `CloudBaseGateway.kt:126-127` 把 `IllegalStateException.message` 原样回传（来自 `CloudWhiteList.kt:25/32` 的「上行被拒：疑似凭据字段 *k*」或 `CloudBaseHttp.kt:79` 的「table *X* not in allowed set」）→ 被 `SyncOrchestrator.kt:542` 打进日志。含内部字段名/表名，🟢。
2. `SyncOrchestrator.kt:757` `CloudRestoreOutcome.Failed(e.message ?: "unknown")` —— `e` 是任意 `Exception`，若来自 `CloudDataMapper`/Room，可能带 SQL 片段。🟡 低。

---

## §B 机器逆向防护（Windows 端）

### B.1 `.jar` + `.class` 可直接反编译 ⇒ 能读到什么

**前提（推断，非实测）**：`desktop/build.gradle.kts` 全文无任何 `proguard` / `minify` / `r8` / obfuscate 配置；全仓 `*.kts` grep 这 5 个关键词只命中 `app/build.gradle.kts` 的 6 行。`compose.desktop` 的 jpackage 链路不混淆。⇒ Windows 产物里的 `.class` 是**未经处理的原始字节码**，`strings` 即可拿到常量池里的全部字符串常量，反编译器可还原完整控制流。

| 可提取资产 | 位置 | 定级 | 理由 |
|---|---|---|---|
| Supabase **publishable** anon key | `ArcoConstants.kt:33` | 🟢 低 | 设计上公开（前端可分发，权限边界在 RLS）。旧报告 §四已记，此处只补一句：**Windows 上提取门槛比 Android 更低**——`const val` 直接进常量池，`strings app/*.jar \| grep sb_publishable` 即可，**不需要 jadx**。 |
| Supabase URL / REST 前缀 / Edge Function 路径 | `ArcoConstants.kt:31,34,35` | 🟢 低 | 公开端点 |
| 6 个出口域名（米哈游系） | `ArcoConstants.kt:12,14` 等 | 🟢 低 | 旧报告已列 |
| **米哈游 DS 签名 salt × 2** | `DsSigner.kt:32`（`rtvTthKxEyreVXQCnhluFgLXPOFKPHlA`）、`:35`（`xV8v4Qu54lUKrEYFZkJhB8cuOh9Asafs`） | 🔴 **高（本节最重一条）** | ① `const val` 明文，Windows 上 `strings` 一秒取出；② 注释直接写了「取自本工程已实测可用样本」与绑定版本（`DsSigner.kt:22-25`）；③ `p0-hardening.sql:7-8` **自己写明**「盐仍是 release dex 里的明文……T1（横向越权）只能靠 P1 关掉」。⇒ 影响：**可伪造官方客户端的 `DS` 请求头**，让请求在官方侧看起来像正版 App。不直接等于拿到他人账号（仍需其 stoken），但把「拿不到签名」这道隐式门槛拆了。 |
| **备份容器口令** | `BackupCodec.kt:44`（6 段拼片）+ `:45`（固定 salt）+ `:46`（固定 10 万次 PBKDF2） | 🔴 高 | 见 §C.1。「拆片拼接」代码注释自称只是 obfuscation（`:43`），`:27-28` 自己承认「不防持有逆向能力者的定向构造」。 |
| 3 个天梯 RPC 名 + 5 张表名 + `ALLOWED_TABLES` | `CloudBaseGateway.kt:53-62`、`CloudBaseHttp.kt:59-62` | 🟡 中 | 不是秘密，但等于**攻击面清单**，可被直接枚举调用。缓解完全在服务端（`ladder-v2.sql:372-385` 权限矩阵）⇒ 属「知道名字不等于能调」。 |
| 上行凭据黑名单正则 | `CloudWhiteList.kt:17` | 🟢 低 | 泄露它最多让攻击者知道该往哪个字段名塞凭据，无实质增益 |
| 段位算法全量（`domain/rank/` 6 文件：`RankTables` / `RankStreak` / `RankInherit` / `ScoreAfterMatch` / `RankLocate` / `RankSimulation`） | `shared/src/jvmSharedMain/.../domain/rank/` | 🟢 低 | **算法是产品规则不是秘密**；且服务端不校验分数（A.4）⇒ **攻击者改包或读算法得到的分数，服务端照样照单全收** ⇒ 泄露它对攻击者的**增量价值 ≈ 0**。 |
| 所有端点路径 / 字段号（proto f1/f2/f3…） | `OwnRecordsClient.kt:196-202`、`GameRecordsDecoder.kt:18-24` | 🟢 低 | 协议细节，非授权凭据 |

### B.2 混淆现状的不对称：要不要给 Windows 加混淆？

**事实**：Android `release` 开了 `isMinifyEnabled = true` + `isShrinkResources = true` + `proguard-rules.pro`（`app/build.gradle.kts:70-75`）；Windows 侧 `desktop/build.gradle.kts` 无任何对应配置。

**明确建议：不做。**（有条件做的那部分条件当前不成立）

拆成两半看：

| | 「防看」（静态分析门槛） | 「防改」（阻止篡改） |
|---|---|---|
| 混淆能挡什么 | 把「jadx 一看就懂」抬到「要花半天读混淆后的控制流」 | **零**。混淆不改变字节码可 patch 的事实，只是让 pattern 匹配更难写；且 R8/ProGuard 的默认配置**不加密字符串常量**（Android 侧 `app/build.gradle.kts:69` 自己写了「R8 不改字符串常量」） |
| 本工程的实际增益 | **接近零**。真正有价值的两个秘密（DS salt、备份口令）都是 `const val` 明文 ⇒ 混淆**不会**让它们变难提取，除非额外开字符串加密（需自定义 ProGuard 插件/ASM 改写，代价陡增且与 Skiko/Compose 的 native 加载链条冲突风险高） | 零 |

**成本 / 风险（为什么不做）**：
1. Compose 编译器插件生成大量 `$stable`、`Composable` lambda、`remember` 状态槽；ProGuard 必须写全 `-keepclassmembers class ** { @androidx.compose.runtime.Composable <methods>; }` 一类规则，漏一条就是「图标/界面崩」类故障。
2. Skiko 通过 JNI 反射加载，规则写不全同样是运行期崩。
3. 本工程**刚在 2026-10-17 踩过一次 jlink 模块事故**（`desktop/build.gradle.kts:48-57`：`jdk.unsupported` 缺失导致首启崩），并因此把「凡改 runtime 模块集必须用打出来的 ZIP 复验，不能用 `gradlew run` 代替」写成了纪律。引入混淆意味着**每一道 keep 规则都必须走同等级别的 ZIP 级复验**，回归成本是数量级上升。
4. 崩溃栈不可读 ⇒ 线上排障能力下降。

**什么该做**：把同样的「提高逆向门槛」预算花在 §D 的**分发链签名**上——它对「防看」和「防改」都有效（OS 层面可检测），而混淆对两者都基本无效。

### B.3 本地凭据：DPAPI vs Keystore

| 维度 | Windows（`CredentialStore.desktop.kt`） | Android（`CredentialStore.android.kt`） |
|---|---|---|
| 密钥位置 | OS 内（DPAPI），程序永远拿不到 master key | Keystore 内，密钥不可导出（`:242-258`） |
| 绑定 | 当前 Windows **用户 + 机器**（`cryptProtectData`，`:147`，`CRYPTPROTECT_UI_FORBIDDEN`） | 应用 + 设备（alias = `arco_credential_<accountKey>`，`:240`） |
| 算法 | DPAPI（默认 AES-256 + HMAC） | AES-256-GCM，IV 由系统随机（`:41,251`） |
| 粒度 | **整份账户表一个信封**（`:174-180`） | 每账户独立密文（`:181-191`） |
| 失败语义 | **fail-fast 抛异常**（`:134-141`） | 静默降级为未登录 + 清该账户条目（`:216-220`） |
| 写盘 | 临时文件 + `ATOMIC_MOVE` 原子替换（`:148-157`） | `commit()` 同步语义（`:187-190`） |

**强度对比：实质等价**，都是「密钥在 OS 内、程序拿不到」。真实差异只有两点：
- Android 侧**可以**加 `setUserAuthenticationRequired`（生物/锁屏二次校验，`:252` 处已显式设为 false），桌面没有对应能力。⇒ 拿到文件 + 处于当前用户会话即可解密。这是**产品取舍**，不是实现缺陷。
- 粒度不同（整文件 vs 每账户）⇒ Windows 侧一处密文损坏 ⇒ 全部账户不可用。**这是有意的**（`:5-6` 注释：宁可不登录也不返回「未登录」假象掩盖跨用户/篡改）。🟢

🟡 **补充（旧报告未提）**：容器明文是**扁平 JSON**，字段 `ak/uid/stoken/ticket/ugc/ugc_exp/st_exp/upd/upd_el/ck/aid/sck/rg`（`:205-221`）—— `ck`（完整 cookie 串）与 `sck`（stoken cookie）是真正的凭据本体，整体在 DPAPI 信封内。**两端的 fail 语义刻意不同（桌面抛 vs Android 静默清）**，已注释说明，非缺陷。

**`device_id` 可伪造的后果 🟢 低**：
- 桌面是**明文文本文件**（`DeviceIdProvider.desktop.kt:16,45-57`），任何人可编辑。
- 后果①（自伤）：`ugc_token` 与 `device_id` 强绑定（`:3` 注释明说），改了就得重新扫码。
- 后果②（安全边界）：**服务端不存在基于 `device_id` 的安全决策** ⇒ 改它换不来任何提权。它只是一个被官方用来绑定 token 的客户端标识。
- 附带事实：`clientType` 硬编码 `"2"`（`:20`，= Android 客户端标识）⇒ **Windows 客户端在官方侧自称 Android 客户端**。🟢

**附带发现 🟢 低（运营向）**：`ArcoAuthClient.PLATFORM_NAME = "android"`（`ArcoAuthClient.kt:181`），而 `:124` 的注释自称「桌面端移植时改 `"windows"`」—— **没改**。⇒ Windows 客户端上报的匿名使用统计（`ops/arco_usage_report.sql` 的 `platform` 维度）全部被记成 `android`，运营看板的 Windows 数据会缺失或错标。

### B.4 段位算法被改写 ⇒ 服务端有没有交叉校验？

**事实链（三跳，逐跳有证据）**：
1. **分数 = 本地 `matches` 的确定性派生**：`simulate(seasonInputs, matchInputs)` → `TierScoreEntity(endScore = r.endScore)`（`SyncOrchestrator.kt:660-672`）；`matchInputs = matches.map { MatchInput(it.playAt, it.result) }`，`matches = local.listMatchesForGame(gameUid)`（`:647`）⇒ **只算当前 gameUid**（`MatchDao.kt:20-21`）。
2. **`matches` 的三个来源**：① 官方网关（自己 UID）；② 云端下行，`game_uid=eq.{gameUid}` 过滤（`CloudBaseGateway.kt:142`）⇒ 也是自己；③ **备份导入，无任何校验**（`BackupRepository.kt:107-111`）。
3. **上报 = 直接把 `endScore` 发给 RPC**：`rows.forEach { cloud.submitLadderScore(gameUid, row.seasonKey, row.endScore) }`（`SyncOrchestrator.kt:604`）。

**服务端校验清单**（`ladder-v2.sql:210-274`）：
- ✅ claims 非空（`:210-213`）
- ✅ `p_season` 长度 1..64（`:215-218`）
- ✅ `p_score ∈ [0, 1000000]`（`:220-223`）
- ✅ `arco_accounts(cloud_uid → game_uid)` 归属反查，查不到即拒（`:226-232`）
- ✅ 配额 A/B（`:234-253`）
- ❌ **与 `arco_matches` 的一致性比对：完全没有**。`ladder.sql:134-143` 的注释自己写明「本函数**不校验该玩家是否已有战绩**」；`ladder-v2.sql:258-260` 读 `max(play_at)` **只为填 `updated_at`，不做校验**。

**结论：这是「可接受的信任模型」（内测 / 200–300 人小圈子），但必须写成显式决策而不是默认。**

支撑「可接受」的四条：
- 天梯是社交/娱乐功能，不涉支付、不作排位依据、不影响他人收益。
- 攻击需要**受害者自己的 cookie**（换票需服务端验角色归属，`ArcoAuthClient.kt:38-39`）—— 不是任意人可刷任意人。
- 服务端闸门确实挡住了「写别人的行」和「批量灌表」。
- 唯一失守的是「分数值本身」，而**这恰恰意味着混淆客户端连防线都不是**：不改包、不读算法，直接 `curl` 一次 RPC 就能把分设成 1000000（A.4）。

**真正的收口只有一条路**（与已有调研记录一致）：服务端从 `arco_matches` 重算分数，RPC 只接受重算结果或做上限比对。调研报告已记「服务端权威算分方案意外地轻」（`ARCO-跨窗口同步与端外天梯-调研报告-2026-10-18.md:112`）。**若不打算收口，就把「天梯分可自报」写进产品预期，不要用混淆/自校验去假装防住。**

---

## §C 投毒与代码注入对抗

### C.1 备份导入（`.arco`）

**结论 🔴 高：解析层零上限、零范围校验；且口令可从 jar 直接提取 ⇒ 备份的「防伪」属性实际为零。**

| 检查项 | 现状 | 证据 |
|---|---|---|
| 文件大小上限 | **无** | `BackupCodec.decode` 只有下限 `bytes.size < MIN_BYTES`（`BackupCodec.kt:81`），无上限分支；桌面 `readBackupBytes` = `File.readBytes()` **一次性读全文件进堆**（`BackupFileIo.desktop.kt:82-84`） |
| 条数上限 | **无** | `inspect` 直接 `flatMap`（`BackupRepository.kt:88`）；`merge` 单事务全量插入（`:107-112`） |
| 字段范围校验 | **无** | `MatchEntity` / `LevelStatEntity` / `ProfileEntity` 是裸 `@Serializable data class`；解码器 `Json { ignoreUnknownKeys = true }`（`BackupCodec.kt:49`），无取值范围约束 |
| 账号 / gameUid 白名单 | **无** | `merge` 对每个 `account.profile.gameUid` 原样 `insertIgnore`，对 `account.matches` 原样 `insertAll`（`BackupRepository.kt:107-111`） |
| 口令可提取性 | **可提取** | `PASSPHRASE_PARTS = listOf("arco","-backup-","b6f2","d41e","8c07","9a")`（`BackupCodec.kt:44`）+ 固定 `KDF_SALT`（`:45`）+ 固定 `KDF_ITERATIONS = 100_000`（`:46`） |

**能否构造恶意备份？—— 能**（拿到口令后，用同一套 `encode` 逻辑即可产出 GCM 校验通过的容器）。后果分三类：

**① 写出越界数据 / 撑爆 DB / OOM —— 🔴 能，且不需要复杂构造。**
构造一个 200 MB 的合法容器（密码学上就是一个正常导出）⇒ `File.readBytes()` 把 200 MB 读进堆 + `json.decodeFromString` 再建一份完整对象图 ⇒ 导入即长时间卡死 / OOM。`kill/death/assist/playAt` 可为任意值（含负数、`Long` 极值），落库无 CHECK 拦截（本地 Room 表结构见 `ArcoDatabase.kt`，无 range CHECK 证据）。

**② 注入非本人 gameUid 的条目（污染他人榜单 / 同玩者数据）—— 🟡 能，但污染范围有界（诚实结论）。**

诚实的边界分析：
- ✅ **不会污染他人的云端数据**：上行集合是 `pendingCloud(g)` = `WHERE gameUid = :g AND cloudSynced = 0`（`MatchDao.kt:47-48`），**只取当前账号**。⇒ 文件里塞的他人 UID 对局，永远不会被推到 `arco_matches`。**这条路是堵死的。**
- ✅ **不会进天梯**：`recomputeRanks` 只读 `listForGame(gameUid)`（`MatchDao.kt:20-21`、`SyncOrchestrator.kt:647`）。
- ⚠️ **会污染本机展示**：`observeAll()` 无 UID 过滤（`MatchDao.kt:40-41`）⇒ 外来 gameUid 的对局出现在本机「逐局记录」页；`saveProfiles` → `insertIgnore`（`LocalRepository.kt:51-53`）⇒ 外来 profile 出现在同玩者列表。
- ⇒ 定级 **🟡 中**：本地数据完整性 / 展示污染，**不是**跨用户云污染。

**③ 伪造天梯分 —— 🔴 能，且这是备份通道的真实危害。**
构造 `gameUid = 我自己`、`playAt` 落在赛季窗口内、`result` 按需交替的 N 条记录 ⇒ `recomputeRanks` 用它们跑 `simulate` ⇒ 产出任意 `endScore` ⇒ `reportLadderScores` 自动上报（`SyncOrchestrator.kt:599-611`）。叠加 §B4 的服务端零校验 ⇒ **完全成功的伪造**。

**④ 备份文件的「防篡改」属性 = 零。** GCM tag 只能防「改字节」，不能防「重新构造」——因为密钥就在 jar 里（`BackupCodec.kt:27-28` 注释已自认）。它实际提供的只有「防手滑 / 防旁观者随手看懂」。

### C.2 云端数据回灌

| 字段 | 来源 | 有无上下限钳制 | 定级 |
|---|---|---|---|
| `arco_public_games` 的 `nickname` / `avatar_*` | 视图当前**只有 3 列** `play_at, game_uid, result_raw`（`ops/arco_ops_slim.sql:37-38`） | ⇒ `mapPublicGameRow` 的这三个字段**恒为 null**（`CloudBaseGateway.kt:436-438`）⇒ `publicRowToProfile` 在 `PeerRepository.kt:99` 直接返回 null ⇒ **昵称从公开视图污染本端的路径当前不成立** | 🟢 |
| `playAt` / `resultRaw`（视图） | `result_raw` 有 `CHECK (result_raw IN (0,1,2,3))`（`ops/arco_ops_slim.sql:25-27`） | ✅ 客户端侧还有 `(m["x"] as? Number)` 安全转换，缺/错类型整行丢弃（`CloudBaseGateway.kt:430-435`） | 🟢 |
| 昵称（真实来源） | 官方 `creator/home_info`（`OwnRecordsClient.kt:222`） | ❌ `printableStrOf` 只过滤 ISO 控制字符与 U+FFFD，**无长度上限**（`OwnRecordsClient.kt:298-305`）⇒ 原样入库（`ProfileEntity.nickname`）并原样渲染 | 🟡 低 |
| 天梯行 `game_uid` / `score` | `arco_ladder_ranking` RPC | ✅ `takeIf` + `toLongOrNull()`，残行整行丢弃（`CloudBaseGateway.kt:454-458`）；`updated_at` 允许 null | 🟢 |
| 越界 `result_raw`（如 99，来自云恢复） | `CloudDataMapper.matches:35` → `mapResult(raw, mapping)` | **未定**（映射表在 `domain/model`，本单未逐值展开） | 未定 |
| 负数 | `play_at` 无 CHECK；`score` 有 CHECK `[0,1e6]`（`ladder.sql:59`） | 客户端 `as? Number` 不判负，但无崩溃面 | 🟢 低 |

🟡 **昵称无长度上限的 UI 后果**：`RecordsScreen.kt:905` `Text(nickname ?: gameUid, ...)` —— 该处**没有** `maxLines`（同文件其它 4 处 Text 有 `maxLines = 1`，`:510,716,760,788`）。后果是超长昵称撑开弹窗布局，**Compose 不会崩**。属可用性问题，不是注入。可用性🟡 / 安全性🟢。

### C.3 更新清单：若要修，最小改动是什么

承接旧报告 §6.1 的取证（零校验、镜像首成功即采用、`UpdateApi.fetchUpdateInfo` 无 hash/签名/pinning），此处只给最小改动，按「改动量」排序：

**① 清单自身签名（改动最小、收益最大）**
- `arco-update.json` 加两个字段：`"sig"`（对除自身外全部字段的 ed25519 签名，base64）与 `"keyId"`。
- 客户端：`ArcoConstants` 加一条内置公钥常量；`UpdateApi.fetchUpdateInfo`（`UpdateApi.kt:59-74`）在 `decode` 之后、返回之前验签。
- **降级出口现成**：`UpdateChecker.checkInternal` 的调用方 `check()` 已经把任何 `Throwable` 收敛成 `UpdateResult.NoSource`（`UpdateChecker.kt:26-28`）⇒ 验签失败无需新代码，直接变成「查不到更新」。
- **公钥放客户端、私钥只在发版流水线** ⇒ 客户端侧无秘密可偷。
- **轮换**：客户端内置 **2 把**公钥（`keyId` = 当前 + 下一把）。新钥随**上一版**先发出去，下一版才开始用新钥签名 ⇒ 零窗口期。

**② 链接 host 白名单 + 与官方 releases 交叉约束**
- `UpdateChecker.evaluateMirrorResult`（`UpdateChecker.kt:55-78`）加一条：`links[].url` 的 host ∉ {`github.com`, `objects.githubusercontent.com`, `codeload.github.com`} ⇒ **降级为纯文本、不给可点击按钮**。
- 再加一条：`api.fetchLatestRelease()`（`UpdateApi.kt:76-80`，**现成的官方通道**）若可达，则镜像清单的 `versionName` **不得超过**官方 latest tag。注意现在它只在镜像全失败时才走（`UpdateChecker.kt:32-45`）⇒ 交叉约束需要把这条判断提到前面。

**③ `sha256` 字段：只能「提示」，不能「拦截」。**
理由（旧报告 §6.1 已证）：当前链路**不下载产物**（`UpdateDialog` 只给链接，由系统浏览器打开）⇒ 客户端手上没有 zip，**比对不了 sha256**。所以 ③ 的价值低于 ①②，除非同时把下载搬到 App 内（那会引入一个新的、更大的攻击面）。**建议：先做 ①②，③ 暂缓。**

### C.4 反序列化崩溃面（DoS 级）

**结论 🟢 低：未发现可导致崩溃的强转面。**

- **全部 Json 实例都开了 `ignoreUnknownKeys`**：`CloudBaseHttp.kt:76`、`ArcoAuthClient.kt:115`、`CloudBaseGateway.kt:83`、`BackupCodec.kt:49`（只开这一个）。⇒ 服务端加字段不会打挂旧客户端。
- `isLenient = true`（前三处）放宽了引号/裸值解析，但**解析失败被 `runCatching` 收敛成空 `JsonObject`**（`CloudBaseHttp.kt:141-142`、`ArcoAuthClient.kt:164-165`、`CloudBaseGateway.kt:296`）⇒ 返回空结果集，不是崩。
- **类型转换全是 `as?` + `mapNotNull`**：反序列化出口逐个核过 —— `CloudDataMapper.asString/asInt/asLong`（`:95-102`）、`mapPublicGameRow`（`CloudBaseGateway.kt:429-440`）、`mapLadderRow`（`:454-481`）、`pgRowToMap`（`:341-352`）。**全仓未见 `as` 硬转、未见 `!!`**（在本单覆盖的这些文件里）。
- **ProtoCodec 边界检查完整**（恶意 protobuf 响应的唯一入口）：
  - 字段号上下界 `:119-125`
  - 长度分隔体越界 `:143`（`pos + n` 是 **Long** 运算 ⇒ 无 int 溢出）
  - varint 溢出 / 超长 / 截断 `:185-193`
  - 不支持的 wire type 直接抛 `:155`
  - `n.toInt()` 前已保证 `0 < n <= data.size` ⇒ 转换安全
  ⇒ 恶意响应最多抛 `MalformedProtoException`，**不会死循环、不会 OOM**。
- 🟢 唯一副作用：`OwnRecordsClient.kt:166` / `:267` 把畸形条目计数打进日志 ⇒ 攻击者可用超大响应刷日志行数。🟢 低。

### C.5 日志注入

**结论 🟢 低：未发现用户可控串进日志。**

- **搜法**：全 `shared/src` 的 `ArcoLog.(w|e|i|d)(` 调用点 **88 处**逐条过目；`shared/src` 全量 grep `nickname` 21 处命中，逐个核上下文，**无一处与日志拼接相交**。
- 最接近的两处都是数字或掩码：`AuthManager.kt:296` `uid=${record.uidMasked()}`、`LadderViewModel.kt:93` `uid=$uid`。`LoginViewModel.kt:190` 打的 `uri=$uri` 是本地文件路径，非远端可控串。
- **格式上有注入面但当前不可利用**：日志行格式 `"<ts> <LEVEL>/<tag>: <msg>"`（`ArcoLog.desktop.kt:43-44`），**不做任何转义** ⇒ `\r\n` 能把一行劈成两行、伪造日志行。但因为没有任何用户可控串进 `msg`，实际不可利用。
- 落盘纪律良好：`ARCO_DEBUG=1` 才落盘，release 恒 false（`ArcoLog.desktop.kt:29,59`），保留最近 7 天（`:35,96-101`），所有 I/O `runCatching` 静默降级（`:61-81`）。
- **纪律**：若将来把 `nickname` / `seasonKey` / 任何远端串进日志，必须先转义 `\r` `\n`。

---

## §D 签名校验：做还是不做

### D.1 `arco-update.json` 的签名 / hash 校验

- **价值**：把「镜像运营方 / 中间人」从「能决定你看到什么更新提示和什么下载链接」降级为「什么也决定不了」。旧报告已定级 🟡 中偏下（钓鱼，非 RCE）；本轮**不改变定级**，只补实现。
- **最小实现**：见 §C.3 ①②（清单签名 + host 白名单）。客户端约 30 行，云端零改动（签名在发版脚本做）。
- **公钥放哪**：客户端常量（`ArcoConstants.kt`，与 `SUPABASE_ANON_KEY` 同性质——公开材料）。**私钥只在发版流水线**，绝不进仓库、绝不进 jar。
- **轮换**：客户端内置 2 把公钥 + 清单带 `keyId`；新钥随上一版先发 ⇒ 零窗口期（§C.3① 已详）。
- **失败降级**：验签失败 ⇒ 抛 ⇒ `UpdateChecker.check()` 已有的 `catch (_: Throwable) { NoSource }`（`UpdateChecker.kt:26-28`）接住 ⇒ **用户看到「已是最新」，不是「更新检查失败」弹红**。这正是想要的降级。

### D.2 应用自身完整性自校验（自校验 exe / jar 哈希）

**诚实结论：不能防住任何有意的篡改。**

理由（不是推测，是信任模型的必然结果）：
1. **校验点与被校验物同域**：检查代码和被检查的 jar 在同一个可写磁盘、同一个进程里。攻击者替换 jar 后可以 (a) 改哈希常量、(b) 把校验分支 `nop` 掉、(c) 直接删掉整个校验方法。Kotlin 的 `object` 方法是普通虚方法，patch 一条 `return` 即可。
2. **Windows 侧还少两道 OS 级兜底**：`Arco.exe` 无 Authenticode（旧报告 §3.1 已证）⇒ Windows 不强制校验；我们也没开 CFG/`SetProcessMitigationPolicy`（`desktop/build.gradle.kts` 全文无相关配置）⇒ 无控制流完整性保护。
3. 对照组：**macOS 签名 / Windows Authenticode 是 OS 在进程外做的**，所以它们有效；进程内自校验天然无效。

⇒ **自校验最多挡「手滑改了文件」，挡不住任何人。**

**但有一个变体是值得做的，且成本极低（~20 行）**：
> **不做「检测即阻断」，做「检测即告知 + 取证」。** 启动时把自己的 jar 哈希算一次，与「已发布签名值」不符就在「关于」页显示一个明确的红色横幅，并把实际哈希放进「复制诊断信息」。**不试图阻止（承认阻止不了）**，只让用户在被钓鱼骗去下载时能一眼看出「这个包不是官方构建的」。

**真正能对篡改产生实际后果的做法，只有把校验放到服务端**：
> 客户端启动后把自己的 jar 哈希 POST 给后端；后端对照已发布哈希表，不匹配就**拒绝签发 RPC 令牌**（`arco-auth` Edge Function 出票处）。这是唯一有牙齿的做法——因为令牌是服务端发的，而服务端有理由在乎（防止有人用改包客户端刷天梯/灌数据）。代价：新增 1 个 RPC + 1 张哈希表。

### D.3 代码签名证书（OV / EV）

| | 成本 | 收益 |
|---|---|---|
| **OV** | 约 ¥1–2k / 年（旧报告 §六 风险 1 已给此价） | ① SmartScreen 不再弹「未知发布者」——**每个下载者都要点两次「更多信息→仍要运行」，这是面向终端用户最直接、零学习成本的收益**；② 给 exe 一个可验证的发布者身份；③ 文件被动过手脚变成 OS 层面可检测的事件 |
| **EV** | 更贵（硬件/云签名 + 更高年费） | 同上 + 信誉建立更快（SmartScreen 起步分更高） |

**明确建议：做 OV，在公开分发前必须做。**

理由：这是本项目所有加固里**唯一同时满足「用户零学习成本」+「攻击者成本陡增」**的一项，而且它**一次性解决了旧报告的风险 1（SmartScreen）和风险 2（无法分辨篡改）**。相比之下：
- 混淆（§B2）两个都解决不了；
- 客户端自校验（§D.2）两个都解决不了；
- 更新清单签名（§C.3）解决的是**镜像方**这一个特定攻击者，不覆盖分发 zip 本身。

---

## 加固清单（按性价比排序）

| # | 改什么 | 挡住什么 | 代价 | 做不做 |
|---|---|---|---|---|
| 1 | **给 `arco-update.json` 加 ed25519 签名 + `links[].url` host 白名单**（§C.3①②） | 镜像运营方 / 中间人伪造更新、投递钓鱼下载链接 | 客户端 ~30 行；云端零改动；发版脚本加一步 | ✅ **做**（公开分发前必做） |
| 2 | **`arco_matches` 加 `cloud_uid ↔ game_uid` 绑定触发器**：`BEFORE INSERT ... IF NEW.cloud_uid <> 'u'||NEW.game_uid THEN RAISE`（§A.1.1） | 任何人往他人 game_uid 名下塞对局 → 污染其同玩战绩墙 + 篡改其天梯 `updated_at` | 一条 SQL 触发器 | ✅ **做** |
| 3 | **`arco_seasons` 挂 `arco_guard_stmt` 三档闸**（§A.1.2）—— 复用 `p0-hardening.sql:90-145` 现成函数，只差 3 行 `CREATE TRIGGER` | 任意登录用户无限插行 → 全端赛季窗口投毒 + 客户端下行 OOM（20 万行进堆） | 极低 | ✅ **做** |
| 4 | **备份导入加三道闸 + 修正口令的安全宣称**（§C.1）：① 文件大小上限（如 32 MB）② 账号/对局条数上限 ③ `game_uid` 白名单（只接受本机已有账号 + 文件内首个 profile 声明的 uid）；同时在导出对话框文案里**删掉「加密/防篡改」的暗示**（实际只有 obfuscation） | C1 的 OOM DoS + 本地库灌水 + **文件侧的天梯伪造入口** | 低–中（3 个 if + 文案） | ✅ **做** |
| 5 | **天梯分数服务端收口**（§A.4 / §B.4）：在 `arco_submit_ladder_score` 内用 `arco_matches` 重算一次并比对（或至少加「分数 ≤ 本账号对局数 × 单局最大增量」的粗闸） | **不改包直接 curl 刷榜首**（当前唯一真正失守的竞技完整性洞） | 中（重算 SQL；`updated_at` 口径已在 v2 定稿，需协调） | ⚠️ **有条件做** —— 内测期可只做粗闸；要长期运营则必须做 |
| 6 | **买 OV 代码签名证书**，发版流水线签 `Arco.exe`，zip 内附 SHA-256 清单（§D.3） | SmartScreen 警告 + 无法分辨篡改 | ¥1–2k / 年 | ✅ **做**（公开分发前） |
| 7 | **服务端做 jar 哈希对照**：客户端启动上报自身 jar 哈希，不匹配则 `arco-auth` 拒绝出票（§D.2） | 本地改包（唯一有牙齿的客户端防篡改手段） | 中（1 个 RPC + 哈希表） | ⚠️ **有条件做** —— 仅当第 5 条要做、想同时收口信任模型时才划算 |
| 8 | **不要给 Windows 加混淆**（§B.2）；顺手修两个事实：`ArcoAuthClient.PLATFORM_NAME` 按平台取（`ArcoAuthClient.kt:181`）、`RecordsScreen.kt:905` 昵称加 `maxLines = 1` | —— | 零 | ✅ **不做混淆 / 做那两个一行修复** |

---

## 本次未覆盖与举证边界

1. **未连线上库**：所有 GRANT / RLS 结论来自 `.agent_work/*.sql` **文本**。Supabase 的 default privileges 会让未显式 `REVOKE` 的表默认对 `anon`/`authenticated` 授全权（证据：`ops/arco_ops_slim.sql:40` 注释「权限原样恢复（重建视图后 GRANT 不继承，须显式重授）」）⇒ 除 `arco_ladder_scores` 外，其余表的**实际**权限矩阵属 **未定**，必须 `has_table_privilege` 现查。**未查。**
2. **`arco_level_heat` / `arco_heat_series` / `arco_sample_heat` 的 DDL 不在 `.agent_work`**（已列全仓 13 个 `.sql` 文件逐一核实）⇒ 该表 RLS 与 GRANT **未定**；仅有文档口径 `.trae/specs/windows-port/spec.md:54`。
3. **天梯 v3（`arco_profiles` LEFT JOIN 出 nickname/avatar）对应的 SQL 迁移不在 `.agent_work`** ⇒ 该 RPC 的服务端列来源与限流 **未定**（客户端侧 `mapLadderRow` 已按 6 列解析，`CloudBaseGateway.kt:463-479`）。
4. **未跑 gradle、未 adb、未联网** ⇒ 全文所有结论均为**静态代码 / SQL 文本**结论，**零运行时验证**。
5. **`.class` 可直接反编译是本次的推断**（依据：`desktop/build.gradle.kts` 无任何混淆配置 + 类文件随包分发），**未做实际反编译验证**。
6. `mapResult(raw, mapping)` 对**越界 `result_raw`**（如 99，来自云恢复）的行为未逐值展开 ⇒ **未定**。
7. `CloudException.ProtocolChanged(missing)` 的 `missing` 值虽为代码常量（已核 `:106,159,160`），但未覆盖所有调用路径的穷举。
8. **§A.1.1 的两条后果未做线上实测**：污染 `arco_public_games` 与顶高他人 `updated_at` 是从 SQL 语义推出的**可行路径**，未实际发请求验证。

---

## 对旧报告（`.agent_work/WIN-SECURITY-1.0.2.md`）的修正与补充

1. **不推翻，但细化**：旧报告 §一/§六 风险 4 说 anon key 泄露「🟢 低，设计如此」。定级不变，补充**提取门槛**：Windows 上 `const val` 直接进常量池，`strings` 即可取出，**不需要反编译器**——比旧报告隐含的「读 release dex」更低。
2. **覆盖面缺口（非旧报告之错）**：旧报告 §六 风险 4 写「已实测 anon 只能读公开榜 + 被 claims 守卫挡住写 RPC」。这句话对**天梯 RPC 成立**（`ladder-v2.sql:373-374` 双重阻断），但**漏了 `arco_matches` 的 PostgREST 直写路径**——那条路的守卫只有 `cloud_uid = sub`，**没有 game_uid 归属校验**（`pg-ddl.sql:20`）。旧报告未审 SQL，不算错，但这是本次发现的最重一条。
3. **补充**：旧报告 §5.3 说 Windows 凭据是「DPAPI 整文件加密」。补两点：(a) 明文容器是扁平 JSON 且含 `ck`（完整 cookie 串）/ `sck`（stoken cookie）两个真凭据字段（`CredentialStore.desktop.kt:205-221`）；(b) **两端 fail 语义刻意不同**（桌面抛异常 vs Android 静默清条目），是有意设计（`CredentialStore.desktop.kt:5-6` 已注释），不是缺陷。
4. **补充**：旧报告 §6.1 的加固建议 2 提到「已有 `fetchLatestRelease()` 这个官方通道，接上即可」——本轮确认该方法确实存在且可用（`UpdateApi.kt:76-80`），但**现在只在镜像全失败时才走**（`UpdateChecker.kt:32-45`）⇒ 要做交叉约束必须把它提到镜像成功分支里，不是「接上即可」那么轻。