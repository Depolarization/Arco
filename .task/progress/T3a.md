# T3a 探针 · M3 分析层纯函数 + JUnit 单测

- 状态：✅ done（2026-10-08 派发 / 同日收工；25 例单测全绿，§8.3 基准表逐项命中）
- 派单：`.task/dispatch/T3a.txt`
- 独占：`domain/model/TimeWindow.kt`、`domain/stats/**`、`data/gateway/GameRecordsDecoder.kt`、`OwnRecordsClient.kt`(小改)、`app/src/test/**domain/stats**`、`test/resources/P1_game_records_menggong.bin`

## 步骤
- [x] Step1 TimeWindow + Match 模型
- [x] Step2 全部 §6.1 纯函数
- [x] Step3 GameRecordsDecoder + OwnRecordsClient 委托
- [x] Step4 真实 bin 端到端验收单测（§8.3 基准表）
- [x] Step5 边界单测 + assembleDebug
- [x] done（2026-10-08）

## 前置取证复算（Step1 之前）
用 `.agent_work/t3a_probe.py`（纯 python 复刻 ProtoCodec 跳层 + §4.3 映射）对
`.document/evidence/kv_capture/P1_game_records_menggong.bin` 原样重算，**§8.3 基准表逐项命中**：
N=76；33/27/15/1/0；胜率 0.55；净胜 +6；n=60；ΣK/D/A=418/386/355；场均 6.9667/6.4333/5.9167；
KDA 2.0026；连胜6/连败4/当前+2；活跃日 5（10-01/04/05/06/07）；maxK=18；最佳KDA局 10.5（K7/A14/D2）；
跨度 2026-10-01 16:27:28 ~ 2026-10-07 02:46:57；24桶 = 11,15,8,0×12,7,8,6,0,0,2,9,10。
⇒ 基准表可信，Kotlin 侧差异即为实现问题（非数据问题）。周内分布 [周一..周日]=[27,31,16,1,0,0,1]（补充口径）。

## Step1 落点
- `domain/model/TimeWindow.kt`：`fromEpochSecond`(00:00:00) / `toEpochSecond`(23:59:59) / 两个 milli / `contains(epochSecond)` / `days`；时区取自 `ArcoConstants.ZONE`（=写死 Asia/Shanghai）。
- `domain/stats/Match.kt`：`Match(playAt, kill?, death?, assist?, result?)` + `MatchResults` 常量（WIN/LOSE/FINISHED/UNFINISHED，null=未知）。
- 未动 `ArcoConstants.kt`（不在派单独占清单内），故结果字符串常量放本文件。

## Step2 落点（`domain/stats/MatchStats.kt`）
`MatchOutcome` + `Match.outcome()/isDecided()` + `MatchStatsSummary`（含 `share(count)` 出四态占比）+ `summarize(matches, window)`。
关键口径决定（都写进 KDoc，UI 侧不要再重复判断）：
- 「有战绩局」= `result ∈ {WIN, LOSE}`（§6.1 明写 n = 胜+负）；完成 / 未完成 / 未知既不 Σ 也不进分母。
- 缺值局：胜负局内某项 K/D/A 为 null ⇒ **计 0 进 Σ、n 不变**（派单④「按有值汇总、分母按有战绩局」）。
- `winRate` / `longestWinStreak` / `longestLoseStreak` 在 `胜+负=0` 时为 null；`avg*` / `kda` / 单局峰值在 `n=0` 时为 null。
- `currentStreak` 正=连胜、负=连败；最新一局非胜负局 ⇒ null（§8.3.1 禁止 0）。
- 并列取最早 ⇒ 除数值外再带 `maxSingleKillPlayAt` / `bestMatchKdaPlayAt`，单测可断言选中了哪一局。
- 单局最佳 KDA 的分母同样 `max(D,1)`，D 缺失按 0→1。
- 字段命名 `gapSeconds`（🔴 不叫 duration/时长）；时区全部走 `ArcoConstants.ZONE`。

## Step3 落点
- 新建 `data/gateway/GameRecordsDecoder.kt`（纯 JVM：仅 `ProtoCodec` + kotlin/java，零 android.*）。
  - 跳层：顶层 f4 容器 → 容器内 f1 条目 → 条目 f3 重复 kv（f1=键 f2=值，第三槽 f3="3" 只保留不映射）。
  - `decode(ByteArray)`（单测入口）与 `decode(List<Field>)`（OwnRecordsClient 已 parse 过顶层，免二次解析）两个重载。
  - 错误策略：无 f4 容器 ⇒ `containerAbsent=true`+空列表；容器/条目 wire type 非预期或子消息解析失败 ⇒ throw / 跳过计数（见下）；`malformedEntries` + `onMalformed(reason)` 回调双通道可观测，本类不 import Android Log。
  - `Entry.rawKvFields` 把每个 kv 子消息的**完整原始字段**交给调用方 ⇒ `fieldsToJson` 仍在 OwnRecordsClient，rawKv 里 f3="3" 与未知字段照旧不丢。
- `OwnRecordsClient.gameRecords` 改为委托：`container_absent` / `entry_malformed` 两条 Log 保留（entry_malformed 现在带 reason），
  `GatewayException` 包装文案保持（顶层解析失败=“响应解析失败（脱敏）”、容器=“响应容器解析失败 endpoint=… field=4”），
  `GameRecord`/`rawKvJson`/`fieldsToJson` 签名与序列化逻辑未动；删除现在没人用的 `GR_ITEM_FIELD`。
- 🔴 **两处行为差异（如实登记）**：
  1. 旧实现条目畸形时**仍产出** `GameRecord(playAt=null, kv=[], rawKv="[]")`；新实现跳过并计数。
     持久化结果一致 —— `SyncOrchestrator.kt:191` 本来就把 `playAtUnixSec == null` 的行丢弃。
  2. 记录缺 f1 playAt 同理从「空壳」变「跳过+计数」；页内 `records.size` 在该异常场景下会比旧实现小（旧实现那些空壳行对下游是噪声）。
  3. `parseContainer()` 私有函数在 gameRecords 路径上不再被调用（其余 3 个端点仍在用，未删）。

## Step4 落点（验收单测）
`app/src/test/resources/P1_game_records_menggong.bin` = `cp` 自 `.document/evidence/kv_capture/` 同名文件，
`cmp` + `sha256sum` 双向核对 **字节一致**（`df0578bc…f436a5`，未改一个字节）。
`GameRecordsAcceptanceTest.kt`：15 个用例逐项命中 §8.3 表（N/四态/占比/胜率/净胜/n/Σ/场均/KDA/连段/活跃日/最高击杀/最佳KDA/跨度/24桶）＋2 个补充口径（周内分布、间隔、日均；kv 第三槽常量 3 保留）。

## 隔离 harness（🔴 因 T3b 在改 ui/**，gradle 全模块编译暂时红）
`.agent_work/t3a_harness.sh`：kotlinc-embeddable 2.1.20 单独编 `domain/**`+`ProtoCodec`+`GameRecordsDecoder`+单测，
JUnit4 直接跑。**结果：`OK (15 tests)`**（第一次跑 1 条失败是我自己断言写错——拿 `entries.size`(76) 比 kv 消息总数(180)，已改为断言 180=60 局×3 键；未动实现凑数）。
下一步：T3b 落地后回到派单指定的 `:app:testDebugUnitTest --tests "*domain.stats*"` + `:app:assembleDebug`。

## Step5 落点（边界单测 + 官方命令）
`MatchStatsEdgeCasesTest.kt` 10 例：①空集 ②全完成/未完成 ③死亡全0 ④缺值局 ⑤单局 ⑥未知枚举 ⑦窗口边界 ⑧连段中断（+乱序入参、并列取最早）。
写这 10 例时我自己写错 2 条断言（把 5×86400−1 敲成 43199；把 LOSE,WIN,WIN 的当前连段写成 1），**实现没错 ⇒ 只改自己的算式，未动实现凑数**。

### 官方命令（派单 §四，PowerShell 等价环境变量）
- `./gradlew :app:testDebugUnitTest --tests "*domain.stats*"` ⇒ **BUILD SUCCESSFUL**
  `TEST-com.gimw.arco.domain.stats.GameRecordsAcceptanceTest.xml` tests=15 failures=0 errors=0
  `TEST-com.gimw.arco.domain.stats.MatchStatsEdgeCasesTest.xml` tests=10 failures=0 errors=0 ⇒ **25/25 绿**
- `./gradlew :app:assembleDebug` ⇒ **BUILD SUCCESSFUL**（`app-debug.apk` 24,904,662 B）
- 时间线：Step3/4 期间 `:app:compileDebugKotlin` 被并发代理 T3b 的 `ui/components/ArcoCharts.kt`、`ResultTag.kt` 挡死（`grep ^e:` 去重后只有那两个文件，非我独占区 ⇒ 不动），故先用隔离 harness 自证；T3b 收工（6d941dd）后官方命令一次转绿。

### 铁律自检（grep 证据）
- `^import (android\.|androidx\.)` 在 `domain/**` + `GameRecordsDecoder.kt` + `app/src/test/**` ⇒ **0 命中**。
- `TimeZone.getDefault|ZoneId.systemDefault|ZoneId.of(` 在上面这些文件 ⇒ 仅 `ArcoConstants.kt:18` 既有定义命中，我的文件一律走 `ArcoConstants.ZONE`。
- §6.2 禁止指标词（`duration|段位|排名|对手`）在 `domain/stats/` ⇒ **0 命中**；「时长」只出现在「只叫间隔、不是时长」这条注释里。

## 待主代理合并的 PITFALLS 候选（🔴 我无该文件写权）
| 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|
| 隔离 harness 里 `java` 跑不了自己编出来的 class（`UnsupportedClassVersionError … 52.0`） | 本机 PATH 上的 `java` 是 **Java 8**（`C:\Program Files (x86)\...\java8path\java`），gradle 走 `JAVA_HOME` 所以工程内无感；绕过 gradle 自测时同一句 `java` 就降级了 | `.agent_work/t3a_harness.sh`（`JAVA_BIN="$JAVA_HOME/bin/java.exe"` 修好后立绿） | 🔴 **任何绕过 gradle 直接跑 JVM 的自测脚本，一律用 `$JAVA_HOME/bin/java.exe` 绝对路径，别信 PATH** |
| 并发代理在改 ui/** 期间，全模块 `compileDebugKotlin` 恒红，纯函数单测无法验证 | 单模块工程 ⇒ 任何一处编译错误都挡死整条 test 链路（不是我改的东西也会让我「验不了」） | 本次 Step3/4；`grep ^e:` 定位到只有 `ui/components/*` | 🔴 先 `grep ^e:` 分辨「红的是不是我的文件」；确属他人 ⇒ 立刻切隔离 harness（kotlinc-embeddable + junit jar 都在 gradle 缓存里，2 分钟搭好），别把「构建红」当成停工理由，也别去动别人文件 |

## 收工摘要
25 例全绿（15 验收 + 10 边界），§8.3 基准表 **逐项与期望一致，无差异项**；`assembleDebug` 绿。
commit 序列：Step1 `a84528b` → Step2 `f5de426` → Step3 `5c2dd75` → Step4 `a729b3a` → Step5（本次）。
派单外登记（未动手）：①`OwnRecordsClient.parseContainer()` 在 gameRecords 路径上已成孤儿调用点（其余端点仍用）；
②真实数据里 kv 键恒为「击杀/阵亡/助攻」且胜负局三项齐全、完成/未完成局恒无 kv ⇒ §4.3 的三级匹配与「5/20」斜杠分支在本关卡无实测覆盖，只有单测覆盖。
