# T2-HEAT-AUDIT 审计报告（2026-10-15，只读独立验证）

## 结论

**可放行。** P0 = 0，P1 = 0，P2 = 6。T1-HEAT-DATA 的三项自述（8 单测全过 / 编译通过 / Room v6 迁移与 schema 一致）经独立复算**全部成立**；诚实性契约（`--` ⇒ null，绝不补 0）在代码、测试、存储三层均验证通过。

## 改前闸门

`git status --porcelain`：仅 `.agent_work/kv_capture/stoken_watch.md`（M，非审计对象）与 `.task/dispatch/T2-HEAT-AUDIT.txt`（??）。9 个审计对象均无未提交改动 ⇒ 通过。审计全程未改任何仓库文件（仅新建本探针与本报告）。

## 逐项核验（判据 1–9）

1. **诚实性 ✅**
   - `grep -n "0" HeatParser.kt`：命中 6 行全部位于注释/文档字符串（15/17/18/25/32/44），代码零处 `?: 0`；全审计对象 grep `?: 0|orEmpty|getOrElse|?: ""` 无命中。
   - 溢出安全：`parseHotScore` 走 `toIntOrNull()`（HeatParser.kt:29），`"99999999999"` → null 有测试（Test:45）。
   - `--`→null 覆盖：直接断言 `parseHotScore("--")==null`（Test:32）、`parseGoodRate("--")==null`（Test:60），且 Test:81-86 `rawOfficialNoDataStaysLiteral` 用真实信封替换 `"2860"→"--"` 走**端到端** rawHotFrom→parseHotScore→null 链路，rawHotFrom 原样保 `"--"`（Test:83）。不是只测 null→null。
   - 存储层：sqlite 冒烟插入 hotScore/goodRatePct 为 NULL 的行读回原样（见判据 2 复算）。

2. **Room 迁移一致性 ✅（严格"逐字"不成立但无风险，另列 P2-1）**
   - python 提取 `MIGRATION_5_6` DDL 与 6.json `createSql`（`${TABLE_NAME}`→`level_heat`）逐字符 diff：**唯一差异是 `(` 后一个空白**（多行缩进折叠所致），列名/类型/可空/PK 完全一致。
   - 独立冒烟：按 5.json 建内存库 → 原样执行迁移 DDL → `PRAGMA table_info(level_heat)` 与 6.json fields/PK **MATCH**；Room 运行时校验比对的是解析后的 TableInfo 而非字符串 ⇒ 无 Validation 崩溃风险。既有 MIGRATION_2_3/3_4 同款空格差且已在真机验证，属工程惯例。
   - 更强证据：`--rerun-tasks` 重跑 kapt 后 Room 重新生成 schema，`git status app/schemas/` **无漂移** ⇒ 提交的 6.json 与 Room 生成物字节级一致。identityHash `b1ca0bba…` 为生成物自带。

3. **并发/协程 ✅（惯例差异列 P2-2）**
   - `refreshCloud` 的 `dao.upsert`（HeatRepository.kt:62）未包 `withContext(Dispatchers.IO)`；工程惯例 LocalRepository.kt:96-97 是包的。但 Room suspend DAO 自带 transaction executor 调度，**功能安全**，仅风格不一致。
   - `seriesFlow()` = `observeSeries().map`（HeatRepository.kt:77-78），与 TierScoreDao/LocalRepository 的 Flow 惯例（TierScoreDao.kt:17、LocalRepository.kt:100-101）同款，Room Flow 调度器正确。

4. **错误分级 ✅**
   - LevelHeatClient.fetchHeat 三类各有独立 Log.w：HTTP 失败 `heat HTTP {code}`（:88）/ retcode≠0 `heat retcode=`（:98）/ 字段缺失 `heat 缺 level_info.…`（:104），另有空响应（:93）与异常兜底（:118），无静默吞。粒度小缺口见 P2-4。

5. **超时/连接 ✅**
   - 三档 10/20/30s 与 LevelFullInfoClient.kt:26-28 逐值一致。
   - `followRedirects`：SupabaseHeatCloud（HeatRepository.kt:96-97）禁用两档重定向，与 CloudBaseHttp.kt:71-72 惯例一致（带 Authorization 头，必须禁）；LevelHeatClient 未禁，与同级米游社客户端 LevelFullInfoClient 一致（免登录、无凭据头，30x 转发风险低）——两处各自符合对应惯例。

6. **测试有效性 ✅（独立复跑通过）**
   - HeatParser 全 kotlinx.serialization（无 org.json），与 build.gradle.kts:115 的 1.7.3 依赖一致。
   - 复跑命令原样执行：`BUILD SUCCESSFUL in 31s`；test-results XML：**tests=8, failures=0, errors=0, skipped=0**，8 个方法名逐一核对。
   - 值断言存在（非 try-catch 吞绿）：`assertEquals(2860, parseHotScore("2860"))`（Test:25）、`assertEquals("2860", rawHotFrom(fullJson))`（Test:74）、信封端到端 `assertEquals(2860, parseHotScore(rawHotFrom(fullJson)))`（Test:76）——若解析被吞成 null 这些必然红。assertEquals 13 处 / assertNull 27 处。
   - 额外字节码查证：`JsonPrimitive.intOrNull`（kotlinx 1.7.3, javap）对 content 走 `StringJsonLexer.consumeNumericLiteral()` 且**不检查 isString**、异常捕获返回 null ⇒ RPC 返回 `"2860"`（带引号数字）也能解析、`null`/`"--"` 恒为 null——SupabaseHeatCloud:139-140 无「字符串数字被误吞成 null」隐患。

7. **命名/包结构 ✅（一处分层建议列 P2-5）**
   - `data/heat/`（Sample/Parser/Repository）与 `gateway`（LevelHeatClient，同级 6 个 gateway 客户端并列）、`local`（entity/dao）自洽。
   - `createHeatRepository(context)`（HeatRepository.kt:162）与 `createPeerRepository`（PeerRepository.kt:156）同款：参数收 Context、只取 `applicationContext` 解析 DAO、Repository 字段不持 Context ✅。

8. **Supabase 鉴权头写法 ⚠️ P2-3**：详见下。

9. **泄漏风险 ✅**：审计对象 grep `sb_publishable|SERVICE_ROLE|token|Bearer` 仅命中 HeatRepository.kt:112 的 `"Bearer ${ArcoConstants.SUPABASE_ANON_KEY}"`——常量引用非硬编码；`SUPABASE_URL/ANON_KEY` 集中定义于 ArcoConstants.kt:31-33（publishable 公开键，工程既有的唯一出处），审计对象内无凭据字面量、日志无凭据插值。

## P0（必须修）

无。

## P1（应修）

无。

## P2（建议，不动手）

1. **HeatRepository.kt:111-112 / CloudBaseHttp.kt:119-120** — `Bearer <SUPABASE_ANON_KEY>` 与工程 PostgREST 调用惯例 `Bearer <arco-auth 签发的 JWT>` 不同款（apikey 头同款）。已实测 200、且 arco_heat_series 是匿名可读 RPC，功能正确；但同一工程出现两种 Bearer 语义，未来 RPC 收紧 RLS 时这里会被静默打成空列表。建议：在类 KDoc 里点明「本 RPC 走 anon 口径，刻意不用 JWT」，或并入 CloudBaseHttpImpl 通道。
2. **HeatRepository.kt:51-71** — `refreshCloud` 直接 `await` Room suspend DAO，未像 LocalRepository（:96、:118）那样 `withContext(Dispatchers.IO)` 包裹。Room 内部自带调度 ⇒ 无功能问题；纯惯例漂移，建议补 withContext 保持仓库层风格统一（或反向统一去掉 LocalRepository 的冗余包裹，择一即可）。
3. **LevelHeatClient.kt:117-119 / HeatRepository.kt:147-149** — 响应体非法 JSON 时 `JSONObject(text)` 抛 JSONException 落入泛化 catch（`heat 失败：JSONException`），与「HTTP 失败/retcode≠0/字段缺失」并列的第四类未单独立日志。建议：解析失败单独 `Log.w(TAG, "heat 响应非 JSON")`。
4. **LevelHeatClient.kt:96 + HeatParser.kt:58** — 同一响应被解析两遍：LevelHeatClient 用 org.json 建 body/查 retcode，HeatParser 又用 kotlinx 全文重parse 取字段（双解析器、双份成本）。Android 端 org.json 可用所以无正确性问题；建议后续统一走 kotlinx（HeatParser 接收 JsonElement 而非 String），也能让 fetchHeat 单测化。
5. **HeatRepository.kt:91-157** — `SupabaseHeatCloud`（HTTP+鉴权基础设施）落在 `data/heat/`，而工程 Supabase 通道集中在 `data/cloud/`（CloudBaseHttp/CloudGateway）。分层可辩（接口本地化便于 fake 注入），但若第二个「云 RPC」出现，建议抽到 data/cloud 复用。
6. **HeatParser.kt:4 / HeatRepository.kt:16** — `import kotlinx.serialization.json.JsonElement` 均未被用作类型引用（仅 `parseToJsonElement` 函数名含该词），死 import。编译不报警告但 lint/IDE 会标灰，建议删除。

## 复算证据索引

- 单测：`app/build/test-results/testDebugUnitTest/TEST-com.gimw.arco.data.heat.HeatParserTest.xml`（8/0/0/0，逐方法 PASS 清单见会话记录）。
- DDL diff + sqlite 迁移冒烟：python 脚本输出「PRAGMA vs 6.json fields: MATCH」「NULL 保真: (…, None, None, …)」。
- kapt 重生成后 `git status app/schemas/` 空输出。
- intOrNull 行为：javap 反编译 kotlinx-serialization-json-jvm-1.7.3 `JsonElementKt.getIntOrNull`（consumeNumericLiteral + catch→null，无 isString 短路）。
