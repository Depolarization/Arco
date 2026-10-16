# W3c-DATA-NET — cloud/gateway(纯)/season/sync(纯)/peers 迁入 :shared + keepalive 收口 + GameRecordsAcceptanceTest

状态：**done（收工）**

## 派单范围
Task 3 最后一块：cloud/gateway/season/sync/peers 迁入 jvmSharedMain；一并收口 GameRecordsAcceptanceTest 与 keepalive。auth+平台契约已在 W3b 完成，本单照用不另造。

## 基线（开工实测 git status）
- `:app:testDebugUnitTest` = 227/0/0；`:shared:desktopTest` = 131/0/0；`:shared:testDebugUnitTest` = 130/0/0（android 口径合计 **357**）
- 改前闸门：`git status --porcelain` 对 `shared/` 与 `app/src/{main,test}/**/data/{cloud,gateway,season,sync,peers}` ⇒ 仅 1 处无关 `?? .agent_work/kv_capture/stoken_watch.md`，无 M/D ⇒ 通过。

## W3b 契约（照用）
- `PlatformEnv`(interface: platformName/versionName/versionCode/filesDirPath/dataStorePath/openUrl/toast) + `object ArcoRuntime`(.platform/.install 幂等) + `expect fun elapsedRealtimeMillis()`。
- `expect object ArcoLog`{ d/i/w/e(tag,msg) }（android actual=android.util.Log，desktop actual=println）。
- 先例：`CredentialStore`/`DeviceIdStore`=jvmSharedMain 接口 + androidMain 实现 + 同名 Context 工厂；`expect fun arcoDatabaseInstance(context: Any?)`（jvmSharedMain expect + android/desktop actual）；`fun SettingsPreferences(context)`（androidMain 工厂，先 install env）。

## 实测耦合（逐文件核过，与派单表一致，另标 org.json）
| 文件 | 耦合 | 处置 |
|---|---|---|
| cloud/{ArcoAuthClient,CloudAccess,CloudBaseGateway,CloudBaseHttp,CloudDataMapper,CloudGateway,CloudWhiteList} | 仅 ArcoAuthClient 用 `BuildConfig.VERSION_NAME` | 迁 jvmSharedMain；ArcoAuthClient 版本改走 `ArcoRuntime.platform.versionName` |
| cloud/CloudResultStore | `getSharedPreferences` | 拆：接口→jvmSharedMain；实现(androidMain `AndroidCloudResultStore`+工厂 `CloudResultStore(context)`)（照 CredentialStore 先例，逻辑逐字不变）|
| gateway/{GatewayClient} | `android.util.Log`（全 2 参）| 迁 jvmSharedMain；Log→ArcoLog |
| gateway/{GameRecordsDecoder,GatewayModels,ProtoCodec} | 纯 | 迁 jvmSharedMain |
| 🔴 gateway/{OwnRecordsClient,LevelFullInfoClient} | `android.util.Log` + **`org.json`** | **保留 :app**（见「关键坑」）|
| season/{AnnouncementHttp,AnnouncementModels,ManualSeasonSeed,SeasonCapture,SeasonHtmlParser} | 纯 | 迁 jvmSharedMain |
| sync/{CloudRestoreOutcome,ReplicaMatchRepairPolicy,SyncOutcome} | 纯 | 迁 jvmSharedMain |
| 🔴 sync/SyncOrchestrator | Context + `Log.w(...,e)`3参 + `org.json` | **保留 :app**（见「关键坑」）|
| peers/PeerRepository | 类纯；`RoomPeerStore`/`createPeerRepository` 用 Context+`SyncOrchestrator.get` | 拆：类+`PeerStore`+3 映射纯函数→jvmSharedMain；接线留 :app |
| keepalive/KeepAliveRunner | 仅依赖 `SyncOutcome` | 迁 jvmSharedMain（`internal object`→`object` 以便 :app Worker 跨模块调用）|
| 🔴 keepalive/{KeepAliveSchedule,KeepAliveWorker} | WorkManager + `SyncOrchestrator.get` | **保留 :app**（依赖 SyncOrchestrator，而它在 :app）|
| gateway/{LevelHeatClient,CommentClient,StageDetailClient} | 不移植清单 | 留 :app（不动）|

## 🔑 关键坑（org.json）— 须主代理裁决
- 实测 `:shared` desktop 编译类路径**无 org.json**（`gradle :shared:dependencies desktopCompileClasspath` 只有 kotlinx-serialization-json）。org.json 是 **Android framework(android.jar) 自带**，:app 从未显式声明。
- `OwnRecordsClient`/`LevelFullInfoClient` 的**核心解析**用 org.json（JSONObject/JSONArray/opt），`SyncOrchestrator` 链式依赖它们（且 catch `JSONException`）。
- 若迁 jvmSharedMain ⇒ `compileKotlinDesktop`（门槛①）找不到 org.json 直接失败。
- 解法要么「加 `org.json:json` 依赖」——**违反 🔴「不得增删版本轴」**，且在 Android 上多份 org.json 有 Duplicate-class/类加载优先级风险，可能改解析行为（红线）；要么「这 3 文件保留 :app」。
- **本单裁定（照 W3b transfer/keepalive 先例，主代理当时追认）**：org.json 三件套 + 其 app 侧依赖者（KeepAliveSchedule/Worker、peers 接线）**保留 :app**，其余全迁。需完成这几块请主代理授权为 desktop 引入 org.json（建议 desktopMain/desktopTest 域，Android 仍用 framework）+ 扩 `ArcoLog` 的 `w(tag,msg,throwable)` 重载，另开子单。

## 可迁测试（→ jvmSharedTest，依赖均已入 shared，无删无改断言）
cloud(6): ArcoAuthClientTest(仅 version 取值随 BuildConfig→注入常量改一行)、CloudAccessTest、CloudBaseGatewayTest、CloudBaseHttpImplTest、CloudDataMapperTest、CloudWhiteListTest；season(2): HtmlParserTest、SeasonCaptureTest；sync(1): ReplicaMatchRepairPolicyTest；peers(1): PeerRepositoryTest；keepalive(1): KeepAliveRunnerTest；domain/stats(1): GameRecordsAcceptanceTest。合计 **139 @Test**。
- org.json 三件套在 :app 无对应单测（find 确认 data/gateway 无测试、data/sync 仅 ReplicaMatchRepairPolicyTest）⇒ 保留 :app 不产生孤儿测试。

## 守恒核算（预期）
- app：227 − 139 = **88**；shared android：130 + 139 = **269**；desktop：131 + 139 = **270**。android 口径 88 + 269 = **357** ✓。

## 待办
- [x] ① cloud 迁入 + CloudResultStore 拆分 + ArcoAuthClient 版本 + cloud 测试
- [x] ② gateway 纯(GatewayClient/Decoder/GatewayModels/ProtoCodec) 迁入（GatewayClient 的 `Log`→`ArcoLog`，4×w+1×i，零残留）
- [x] ③ season 迁入 + season 测试
- [x] ④ sync 纯(CloudRestoreOutcome/ReplicaMatchRepairPolicy/SyncOutcome) 迁入 + ReplicaMatchRepairPolicyTest + keepalive 收口(KeepAliveRunner→shared，Schedule/Worker 留 :app)
- [x] ⑤ peers 拆分（PeerRepository+PeerStore+映射→shared；RoomPeerStore/createPeerRepository→:app 同包接线）+ PeerRepositoryTest
- [x] ⑥ GameRecordsAcceptanceTest 迁入 + 4 份离线资源随迁
- [x] 验收 ①②③④⑤⑥⑦（全过，见下）

## 🔑 第二个坑（测试资源上不了 classpath）
- 现象：`GameRecordsAcceptanceTest`/`HtmlParserTest`/`SeasonCaptureTest` 用 `classLoader.getResourceAsStream("/P1_game_records_menggong.bin")` 等读离线取证件，资源随 `git mv` 进 `shared/src/jvmSharedTest/resources/` 后 **desktopTest 20 失败 / testDebugUnitTest 20 失败**（`requireNotNull` ⇒ IllegalArgumentException）。
- 根因：KMP 手动源集 `jvmSharedTest` 不是 Gradle「java 源集」⇒ 没人给它跑 processResources；AGP 的 `testDebugUnitTest` 又只认自己的 `test` 源集目录。
- 处置（两处，均只动 `shared/build.gradle.kts`，不碰依赖版本）：
  1. `tasks.withType<Test>().configureEach { classpath += files("src/jvmSharedTest/resources") }` ⇒ 救活 desktopTest（AGP 事后会重写 android 侧 classpath，故对它无效）。
  2. `android { sourceSets.getByName("test") { resources.srcDir("src/jvmSharedTest/resources") } }` ⇒ 救活 testDebugUnitTest。
- `app/src/test/resources/heat_probe/*.json` **不迁**：只服务仍在 :app 的 `data/detail/DetailParserTest`（不移植清单）。

## 验收七门槛（最终一次全量跑，BUILD SUCCESSFUL）
| 门槛 | 命令/口径 | 结果 |
|---|---|---|
| ① | `:shared:compileKotlinDesktop` + `:shared:compileDebugKotlinAndroid` | SUCCESS |
| ② | `:app:assembleDebug` | SUCCESS（仅 LevelFullInfoClient/ArcoNavHost/HomeScreen/RankContract 既有告警）|
| ③ | `:app:testDebugUnitTest` | **88 / 0 / 0** = 227 − 139 ✓ |
| ④ | `:shared:desktopTest` / `:shared:testDebugUnitTest` | **270 / 0 / 0**（131+139）/ **269 / 0 / 0**（130+139）✓ 只增不减 |
| ⑤ | 守恒 `:app` + `:shared:testDebugUnitTest` | 88 + 269 = **357** ✓ 无测试丢失 |
| ⑥ | `grep -rn "import android\." shared/src/jvmSharedMain` | **0** |
| ⑦ | `grep -rln "LevelHeatClient\|CommentClient\|StageDetailClient" shared/` | **0** |
| 附加 | `grep -rn "org\.json\|BuildConfig\|android\.util\.Log" shared/src/jvmSharedMain` | **0** |

## commit 链（feat(移植W3c): 前缀，逐路径 git add，未用 -A）
- `7c1660d` ① cloud 迁入 + CloudResultStore 拆分 + ArcoAuthClient 版本走 PlatformEnv
- `8321be3` ② gateway 纯四件（GatewayClient Log→ArcoLog）
- `9d777e5` ③ season 五件 + 赛季两测 + 三份离线资源 + shared/build.gradle.kts 资源接线
- `c6f325b` ④ sync 纯三件 + keepalive 收口（ReplicaMatchRepairPolicy/KeepAliveRunner internal→public）
- `dd6f52a` ⑤ peers 拆分（shared 主体 + :app 同包接线）
- `b7686af` ⑥ GameRecordsAcceptanceTest + P1 取证件
- `acf9a86` 补齐 ①：cloud 6 个单测落位（上一条 pathspec 漏了 shared 侧新增目录，故单独补）

## 收工小结（≤300 字）
Task 3 数据/网络块收工：cloud、gateway(纯)、season、sync(纯)、keepalive、peers 共 **22 文件**迁 `:shared` jvmSharedMain，139 个 @Test 随迁 jvmSharedTest，七门槛全过，守恒 **88+269=357**。W3b 契约一律复用、未另造：PlatformEnv/ArcoRuntime 供版本号、ArcoLog 供日志、`接口 + androidMain 实现 + 同名 Context 工厂`（CloudResultStore、peers 接线）照 CredentialStore 先例。业务语义零改动，未删测试、未改断言。
两处偏离请追认：① org.json 三件套（OwnRecordsClient / LevelFullInfoClient / SyncOrchestrator）及其下游 KeepAliveSchedule / KeepAliveWorker 保留 :app——desktop 编译类路径无 org.json，补依赖违反「不得增删版本轴」且 Android 上有重类风险；② `ReplicaMatchRepairPolicy` / `KeepAliveRunner` 由 internal 改 public（:app 跨模块调用必需）。
踩坑：KMP 手动源集 jvmSharedTest 不跑 processResources，AGP 又只认自身 `test` 源集 ⇒ 20 个资源类用例红；靠 `Test.classpath +=` 与 `android.sourceSets["test"].resources.srcDir` 两处接线修好（未动依赖版本）。

---

## ✅ 主代理独立终验（2026-10-16 17:3x，不采信自述）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`（删 test-results 强制重跑）

| 门槛 | 主代理实测 |
|---|---|
| ① ② shared 双目标编译 / `:app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| ③ `:app:testDebugUnitTest` | ✅ **88 / 0 / 0** |
| ④ shared desktop / android | ✅ **270 / 0 / 0** / **269 / 0 / 0** |
| ⑤ 守恒 | ✅ **88 + 269 = 357**（无测试丢失） |
| ⑥ `import android.` in jvmSharedMain | ✅ **0** |
| ⑦ 三客户端在 shared | ✅ **0** |
| 附加：资源类用例真跑 | ✅ `GameRecordsAcceptanceTest`/`SeasonCaptureTest`/`HtmlParserTest` 在 desktopTest 有结果 |

**主代理裁定**：
1. ✅ **追认** `internal → public`（`ReplicaMatchRepairPolicy`/`KeepAliveRunner`）——`:app` 跨模块调用必需。
2. 🔴 **org.json 墙：不追认「就此收工」，另开 W3d 收口**。主代理实测其真实用量：`SyncOrchestrator` **仅 1 处**（`import JSONException`）、`OwnRecordsClient` 5 处、`LevelFullInfoClient` 11 处。子代理「不加依赖」的判断**正确**（避免新版本轴 + Android 重类风险），但**这 3 文件必须迁入 shared**——否则桌面端无同步引擎/无取数 ⇒ **移植失效**。
   ⇒ 裁决：**改用已有的 `kotlinx-serialization-json 1.8.1` 重写**（零新依赖、KMP 原生），派 **W3d-ORGJSON**（`.task/dispatch/W3d-ORGJSON.txt`）。
3. ✅ **追认**「测试资源上不了 classpath」的处置（两处 `shared/build.gradle.kts` 接线，未动依赖版本）——这是 KMP 手动源集的真实坑。

**W3c 状态：done（含 1 项转 W3d 的缺口）**
