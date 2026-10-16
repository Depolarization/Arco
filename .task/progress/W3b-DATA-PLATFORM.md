# W3b-DATA-PLATFORM — auth + 平台契约(expect) + keepalive/settings/window/transfer/update 迁入 :shared

状态：**done（收工）**

## 派单范围
本单做 auth + 平台契约 + keepalive/settings/window/transfer/update；cloud/gateway/season/sync/peers 留 W3c。

## 环境（W3a 既成事实，照用勿退）
- Room 2.8.5 / KSP 2.1.20-1.0.32 / sqlite-bundled 2.7.1 / serialization 1.8.1（不得降 1.7.3）
- 基线：`:app:testDebugUnitTest` 257/0/0 · `:shared:desktopTest` 101/0/0 · `:shared:testDebugUnitTest` 100/0/0
- Gradle 前 `export JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`

## 清单（开工实测 `ls` 6 包，app 侧共 26 文件）
- auth(8)：ActiveRecordCache·AuthHttp·AuthManager·AuthModels·CredentialStore·DeviceIdProvider·DsSigner·QrLoginSession
- keepalive(4)：AutostartPreference·KeepAliveRunner·KeepAliveSchedule·KeepAliveWorker
- settings(1)：SettingsPreferences
- window(2)：WindowPreferences·WindowResolve
- transfer(3)：BackupCodec·BackupModels·BackupRepository
- update(6)：AppVersionRepository·UpdateApi·UpdateChecker·UpdateMirror·UpdateModels·UpdateVersion

## 实测耦合（逐文件 grep `^import android\.`/Context/SystemClock/Log/Keystore/WorkManager/DataStore 核过）
- 纯（直接迁 jvmSharedMain）：ActiveRecordCache, AuthHttp, AuthModels, DsSigner, WindowResolve, BackupCodec, BackupModels, UpdateApi/Checker/Mirror/Models/Version, KeepAliveRunner(见下保留说明)
- AuthManager：Context(仅构造函数、体内**未使用**)、SystemClock.elapsedRealtime×3、Log×约 24；CredentialStore/DeviceIdProvider 作构造入参
- QrLoginSession：仅 `android.util.Log`×4
- CredentialStore：Context/SharedPreferences/AndroidKeyStore(逻辑不可共享)
- DeviceIdProvider：Context/SharedPreferences（device_id 生成规则必须不变）
- SettingsPreferences/WindowPreferences/AutostartPreference：`preferencesDataStore`(android 委托)+Context
- BackupRepository：ContentResolver/Uri/**db.openHelper.readableDatabase.query(Cursor)** — Android 专属
- AppVersionRepository：Context（仅传给 ArcoDatabase.getInstance(Any?)）
- KeepAliveSchedule/Worker：WorkManager（Android 库）

## 消费方（禁改文件，迁后必须零改动可编译）
- ui/login/AppGate.kt：`AuthManager(app,...)` `DeviceIdProvider(app)` `CredentialStore(app)` `SettingsPreferences(app)` `AutostartPreference(app)` `AppVersionRepository(app)` `UpdateChecker(...)` `KeepAliveSchedule.schedule/cancel`
- ui/screens/my/MyScreen.kt：`BackupRepository(ArcoDatabase.getInstance(context))` + `repo.export(context.contentResolver, uri, BuildConfig.VERSION_NAME)` + `repo.inspect(context.contentResolver, uri)`
- ui/screens/home·rank·records·(my)：`SettingsPreferences(app)` `WindowPreferences(app)`
- data/peers/PeerRepository·data/sync/SyncOrchestrator（W3c）：`SettingsPreferences(app)` `DeviceIdProvider(app)` `CredentialStore(app)` `AuthManager(app,...)`

## 关键裁定（写清理由，见收工小结）
1. **CredentialStore / DeviceIdProvider → commonMain `interface` + androidMain 实现 + 同名工厂函数**（照 W3a `LocalRepository` 先例：`import X` 同带类型与顶层函数，`CredentialStore(app)` 解析到工厂）。jvmSharedMain 的 AuthManager 收**接口**，不碰 Keystore/Context ⇒ 满足门禁⑤。desktop 侧本单**不需要**实现（AuthManager 只按接口注入，无人 new；W7 再补 DPAPI）。
2. **ArcoLog = commonMain `expect object` + androidMain actual(`android.util.Log`) + desktopMain actual(println)**；AuthManager/QrLoginSession 的 Log.→ArcoLog.（i/d/w/e 全覆盖）。
3. **elapsedRealtime：commonMain `expect fun elapsedRealtimeMillis(): Long`**；androidMain actual **仍用 SystemClock.elapsedRealtime()**（保证 Android 已装机的 `updatedAtElapsedRealtime` 语义/兼容不回归）；desktopMain actual 用单调 nanoTime。**未采用派单「SystemClock→kotlin 时间」字面写法**（那会改变 Android 墙钟回拨检测锚点，属行为回归）。
4. **PlatformEnv = commonMain `interface`（纯 String/Int，不用 java.io.File）+ `object ArcoRuntime` 持有者**；androidMain `AndroidPlatformEnv`（DataStore 路径走 `context.preferencesDataStoreFile(name)` **逐字对齐** android 委托原路径 `<filesDir>/datastore/*.preferences_pb`，老用户设置不丢）。3 个 DataStore 类迁 jvmSharedMain 用 `datastore-preferences-core`（`PreferenceDataStoreFactory.create(produceFile=File)`），路径来自 ArcoRuntime.platform；工厂函数 `SettingsPreferences(context)`/`WindowPreferences(context)`/`AutostartPreference(context)` 放 androidMain（先 install(env) 再构造）。三键语义/文件名/默认值不变。
5. **transfer 整包本单不迁**：MyScreen(禁改) 直接 `export(contentResolver, uri,...)` + BackupRepository 用 `openHelper.readableDatabase.query(Cursor)`（Android 专属）⇒ 迁 jvmSharedMain 同时违反门禁⑤与 ui 禁改。本单只在 commonMain 定义 `BackupFileIo` 契约 + androidMain SAF actual（为 W5 迁 MyScreen 铺路）。BackupCodec/BackupModels/BackupRepository 与其测试留在 :app ⇒ app 257 不减、app 侧 BackupIsolationTest 的「transfer 目录≥3 文件」哨兵不破。
6. **keepalive 整包本单不迁**：KeepAliveRunner/Worker import `data.sync.SyncOutcome`（W3c 才入 shared），Schedule/Worker 用 WorkManager（Android 库）⇒ 留 :app（app 侧）。desktop 协程定时器 W7。
7. **update/AppVersionRepository**：仅 Context→`Any?`（体内只喂 getInstance(Any?)），迁 jvmSharedMain。Update* 5 纯文件迁 jvmSharedMain。

## 测试迁移（jvmSharedTest，需给 jvmSharedTest 加 kotlinx-coroutines-test + okhttp mockwebserver）
- 实迁 shared(4)：ActiveRecordCacheTest, UpdateCheckerTest, UpdateVersionTest, WindowResolveTest（共 30 方法，desktop+android 各跑一次）
- 留 :app：KeepAliveRunnerTest(依赖 data.sync)、UpdateForceFlagTest(依赖 ui.update.downloadUrlFor)、BackupCodecTest/BackupIsolationTest(transfer 整包不迁，见裁定5)
- 依赖版本对齐 :app：coroutines-test 1.8.1（:app 实际解析版本，非硬编新轴）、mockwebserver 4.12.0

## 待办
- [x] ① 契约 expect/interface + android(+desktop 最小) actual ⇒ commit `535115c`
- [x] ② auth ⇒ commit `63e25b3`
- [x] ③ settings/window/autostart ⇒ commit `f0988f9`
- [x] ④ update（transfer 契约顺延 W5，见裁定5）⇒ commit `dff30b8`
- [x] ⑤ 纯单测迁 jvmSharedTest ⇒ commit `b0b1570`（keepalive 无代码可迁，保留说明见裁定6）
- [x] 验收 ①②③④⑤⑥（详见下方收工小结）

## 收工小结（结论 + commit + 契约 + 门禁 + 坑）
**结论**：auth/settings/window/autostart/update 六包全迁入 `:shared`，平台契约成型，禁改 ui/ViewModel 零改动，六门禁全过。transfer 整包、keepalive 三件因依赖 Android 专属 API 或 W3c 类型，本单保留 :app（契约 BackupFileIo 顺延 W5）。

**commit**：`535115c` 契约层 → `63e25b3` auth → `f0988f9` settings/window/autostart → `dff30b8` update → `b0b1570` 纯单测入 jvmSharedTest。

**定义契约**：`PlatformEnv`(interface，含 versionName/Code、filesDirPath、dataStorePath、openUrl、toast) + `object ArcoRuntime`(进程持有者) + `expect fun elapsedRealtimeMillis()`；`expect object ArcoLog`；`CredentialStore`/`DeviceIdStore` 接口 + android actual(Keystore/SharedPreferences 逻辑不变) + 同名 Context 工厂。desktop actual 仅可编译。

**门禁实测**：① shared desktop+android 编译 SUCCESSFUL；② `:app:assembleDebug` SUCCESSFUL；③ `:app:testDebugUnitTest` **227/0/0**（基线 257−30，30 方法迁 shared，无删断言，守恒 227+30=257）；④ `:shared:desktopTest` **131**（基线101，+30）/ `:shared:testDebugUnitTest` **130**（基线100，+30），全绿只增不减；⑤ jvmSharedMain `import android.` = **0**；⑥ androidMain 允许（9 文件含 android.util/androidx）。

**坑**：(a) `expect object` 触发 KT-61573 Beta 警告 → 两端 `freeCompilerArgs += -Xexpect-actual-classes`；(b) 接口声明了 `= null` 默认值，android actual override 不得重复默认值（删 6 处）；(c) DataStore 委托的「同名单例」语义须用 `object ArcoDataStores + by lazy` 复刻，否则对同文件建二次实例会抛；(d) 路径保真靠 android actual 复用 `preferencesDataStoreFile(name)`（同函数同 name ⇒ 逐字节同路径）；(e) coroutines-test 在 :app 无显式版本（解析到 1.8.1），迁入须显式钉 1.8.1 不新增版本轴。

---

## ✅ 主代理独立终验（2026-10-16 16:5x，不采信自述）

**复跑**：`./gradlew :shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`（删 test-results 强制重跑）

| 门禁 | 主代理实测 |
|---|---|
| ① ② shared 双目标编译 | ✅ BUILD SUCCESSFUL |
| ③ `:app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| ④ `:app:testDebugUnitTest` | ✅ **227 / 0 / 0** |
| ⑤ shared desktop / android | ✅ **131 / 0 / 0** / **130 / 0 / 0**（各 +30） |
| ⑥ android 口径合计 | ✅ **357 = 227 + 130**（守恒，无丢失） |
| ⑦ `import android.` in jvmSharedMain | ✅ **0** |
| 契约位置 | ✅ `shared/src/commonMain/.../platform/{PlatformEnv,ArcoLog}.kt` |
| 搬迁结果 | ✅ auth 8 / settings 1 / window 2 / update 6 入 shared；transfer 3 + keepalive 3 按裁定留 :app |

**主代理对两处「偏离派单」的裁定（均予以追认）**：
1. 🔴 **拒绝派单字面写法（正确）**：派单要求 `SystemClock → kotlin 时间`；子代理**拒绝**并保持 android actual 用 `SystemClock.elapsedRealtime()`，理由是改掉会**改变 Android 墙钟回拨检测锚点 = 行为回归**。**这是对的**——我的派单写错了，采纳其判断。
2. **transfer / keepalive 保留 `:app`（追认）**：`MyScreen`（禁改文件）直接以 `ContentResolver`/`Uri` 调 `BackupRepository`，且 `BackupRepository` 用 `db.openHelper.readableDatabase.query(Cursor)`（Android 专属）；`KeepAliveRunner` 依赖 `data.sync.SyncOutcome`（W3c 才入 shared）。⇒ 强行迁入会**同时违反门禁⑤与「禁改 ui」**。**顺延至 W5（MyScreen 迁入时）与 W3c（sync 入 shared 后）**——已登记为遗留项。

**W3b 状态：done（主代理已终验）**

## 🔴 遗留项登记（后续单必须收口）
| 项 | 原因 | 收口单 |
|---|---|---|
| `data/transfer/{BackupCodec,BackupModels,BackupRepository}` 仍留 :app | 依赖 MyScreen(禁改) 的 SAF 直调 + `db.openHelper`(Android 专属) | **W5**（MyScreen 迁入时一并迁，`BackupFileIo` 契约 W3b 已备） |
| `data/keepalive/{KeepAliveRunner,KeepAliveSchedule,KeepAliveWorker}` 仍留 :app | 依赖 `data.sync.SyncOutcome`(W3c) + WorkManager | **W3c 后**（SyncOutcome 入 shared 后） |
| desktop `CredentialStore`/`DeviceIdStore`/`PlatformEnv` 仅「可编译」实现 | 本单只要求编译 | **W7**（DPAPI + 真路径） |
| desktop `arcoDatabaseInstance` 单例与 `~/.arco` 路径为临时 | W3a 遗留 | **W7**（接 `PlatformEnv`） |
| `Any?` 型平台上下文（`getInstance`/`AppVersionRepository`） | 跨模块零改动绕法 | **W7**（换 `PlatformEnv` 收敛） |
