# child1 — Arco 工程模块结构、构建体系与依赖技术栈（技术交接素材）

调研日期：2026-11-05。范围：根构建配置、四模块构建脚本、源码树入口、CI、更新清单。
所有路径为绝对路径。密钥/口令一律以 <REDACTED> 代替（出处见条目）。

---

## ① 精确版本链（一手代码证据）

### 插件链（root `D:\AndroidStudioProjects\Arco\build.gradle.kts`，无 libs.versions.toml，版本直接写脚本）
| 组件 | 版本 | 备注 |
|---|---|---|
| Gradle | 8.14.5 | `D:\AndroidStudioProjects\Arco\gradle\wrapper\gradle-wrapper.properties` distributionUrl 指向 aliyun 镜像（macports/distfiles/gradle） |
| AGP（application & library） | 8.9.1 | |
| Kotlin（android/multiplatform/jvm） | 2.1.20 | |
| Kotlin plugin.compose / plugin.serialization | 2.1.20 | 与 Kotlin 同版本 |
| Compose Multiplatform（org.jetbrains.compose） | 1.8.2 | |
| KSP | 2.1.20-1.0.32 | 注释：「KSP 与 Kotlin 2.1.20 严格匹配（1.0.32 是该编译器版本对应的 KSP 发布线）」 |
| AndroidX Compose BOM | 2025.09.00 | 仅 :app，`androidx.compose:compose-bom` |

### SDK / JVM
- compileSdk 36 / targetSdk 36 / minSdk 24（:app 与 :shared 一致）
- Java 17：source/target Compatibility 17 + Kotlin jvmTarget 17（四模块全一致）；core library desugaring 开启，`com.android.tools:desugar_jdk_libs:2.1.5`
- 不用 toolchain：`D:\AndroidStudioProjects\Arco\shared\build.gradle.kts` 注释「不启 toolchain，本机只有 JDK 11/21」；桌面 JavaCompile 显式钉回 17（否则取运行 JDK 21 报 Inconsistent JVM-target）
- 版本号：:app versionCode 59 / versionName 1.0.4；:desktop 派生同一版本（三处同步点：app defaultConfig、`PlatformEnv.desktop` 的 DESKTOP_VERSION_*、desktop 脚本常量 arcoVersionName）；:brokerprobe versionName "1.0.3-probe" / versionCode 1

### 关键三方库（含版本注释习惯）
| 用途 | 坐标:版本 | 出处 |
|---|---|---|
| 网络 | com.squareup.okhttp3:okhttp 4.12.0（测试 mockwebserver 4.12.0） | :app / :shared jvmSharedMain |
| 序列化 | org.jetbrains.kotlinx:kotlinx-serialization-json 1.8.1 | 注释：room-migration 2.8.5 的运行时下限；kspPluginClasspath 里 KSP 自带 1.6.3 会 AbstractMethodError ⇒ 已显式钉 1.8.1 |
| DB | androidx.room 2.8.5（KMP：kspAndroid/kspDesktop 双路挂 room-compiler；schemaLocation=$projectDir/schemas）；androidx.sqlite:sqlite-bundled 2.7.1（desktop）；org.json:json 20240303（桌面补 JVM 类路径） | `D:\AndroidStudioProjects\Arco\shared\build.gradle.kts` |
| DI | 无框架（grep 全 .gradle.kts 无 hilt/koin/dagger） | 手写服务定位器 + 工厂函数，见⑤ |
| 协程 | 核心 1.8.1（随 BOM/依赖收敛）；desktop runtimeOnly kotlinx-coroutines-swing 1.8.1（Main 调度器绑 EDT）；测试 coroutines-test 1.8.1 | `D:\AndroidStudioProjects\Arco\desktop\build.gradle.kts` |
| 偏好 | DataStore preferences 1.1.1（Android）/ core + preferences-core 1.1.1（KMP） | |
| 后台 | androidx.work:work-runtime-ktx 2.10.2（KeepAliveWorker） | |
| 导航 | androidx.navigation:navigation-compose 2.9.8 | 注释：实测该版本有 JVM 变体，两端同一 artifact |
| Lifecycle | 2.9.0（shared 侧；= :app 经 BOM 实际解析值） | |
| UI 杂项 | activity-compose 1.8.2、coil-compose 2.7.0（Android-only）、zxing core 3.5.3（纯 JVM）、com.google.android.material 1.12.0 | |
| 桌面凭据 | net.java.dev.jna:jna-platform 5.19.1（DPAPI Crypt32Util） | |
| 测试 | junit 4.13.2、androidx.test:runner 1.6.2 | |

---

## ② 模块依赖图与职责

```
settings.gradle.kts: include(":app") include(":shared") include(":desktop") include(":brokerprobe")

:app (com.android.application) ──implementation──▶ :shared (KMP: androidTarget + jvm("desktop"))
:desktop (kotlin.jvm + compose.desktop) ──implementation──▶ :shared + compose.desktop.currentOs
:brokerprobe (com.android.application) ──零依赖（有意不依赖 :shared，独立复刻线协议做符合性验证）
supabase\（云侧，functions\arco-auth Edge Function；不在 Gradle 图内）
```

- **:app**（namespace `com.gimw.arco`）— Android 壳 + 残余业务：`ArcoApp`/`MainActivity` 入口、`data\detail`（StageDetail 解析/仓库）、`data\gateway\{CommentClient,StageDetailClient}`、`ui\screens\detail`。W3–W7 迁移后大部分业务/UI 已进 :shared（:app 主源码仅 12 个 .kt）。
- **:shared**（namespace `com.gimw.arco.shared`）— 全部业务核心的 KMP 模块。目标：androidTarget + jvm("desktop")；因默认层级模板不建 android+jvm 共享层，手动建 `jvmSharedMain`/`jvmSharedTest` 中间源集并显式 dependsOn（gradle.properties 相应 `kotlin.mpp.applyDefaultHierarchyTemplate=false`）。子包：`data\auth`（AuthManager/AuthHttp/DsSigner/QrLoginSession/CredentialStore）、`data\cloud`（Supabase 网关）、`data\gateway`（官方线协议客户端+ProtoCodec）、`data\local`（Room：ArcoDatabase + 11 entity/12 dao）、`data\sync`、`data\season`、`data\update`、`data\peers`、`data\transfer`（备份）、`data\keepalive`、`domain\{rank,stats,heat,sync,time}`、`platform`（PlatformEnv/ArcoLog expect-actual）、`sdk`（Broker 登录SDK：BrokerContract/BrokerCore/ArcoBrokerProvider/扫码）、`ui\{theme,login,navigation,screens\{home,ladder,rank,records,season,my},components}`。
- **:desktop**（`com.gimw.arco.desktop`）— 桌面壳：`Main.kt` 单文件装配（注释：「零 UI/业务代码复制……桌面壳只做装配+平台调用」）；devTools 源集（`-ParcoDevTools=true` 才编入：ScreenshotHarness/CredentialInjector/SyncProbe）。
- **:brokerprobe**（namespace `com.gimw.arco.probe`，applicationId `com.gimw.arco.brokerprobe`）— 登录SDK 冒烟测试独立 APK：`MainActivity.kt`/`Protocol.kt`/`TextureProbeActivity.kt`。

expect/actual 面（:shared）：platform（PlatformEnv/ArcoLog）、data（CredentialStore/DeviceIdProvider/CloudResultStore/KeepAlive/ArcoDatabase/LocalRepository/PeerRepository/SettingsPreferences/SyncOrchestrator/BackupFileIo/BackupRepository/WindowPreferences）、sdk（BrokerAdmin 等）、ui（ImageAlbum/ArcoAvatar/Autostart/SystemBack/QrAlbum/导航）——Android actual 与 desktop actual 严格成对（`.android.kt` / `.desktop.kt` 命名）。

---

## ③ 构建变体、签名、发布产物

### :app（`D:\AndroidStudioProjects\Arco\app\build.gradle.kts`）
- debug：applicationIdSuffix `.debug`（与正式版同机共存）、versionNameSuffix `-debug`、label「Arco.debug」
- release：R8 `isMinifyEnabled=true` + `isShrinkResources=true`（2026-10-11 起，用户裁决：小圈子 200-300 人 + 云端隐私数据，提高逆向门槛）；mapping.txt 每次发版必须归档并做 release 真机冒烟
- `testBuildType = "release"`：instrumentedTest 走 release 变体，用 `com.gimw.arco.debug.DebugCredentialInjector` 从 debug 包 Cookie 注入转移登录态（release 非 debuggable ⇒ run-as 不可用，须同签名）
- 签名：storeFile `../arco_release.keystore`（仓库根，另有 `.bak-20261007` 备份）；口令只从环境变量 `ARCO_STORE_PASSWORD` / `ARCO_KEY_PASSWORD` 取（<REDACTED>，值在用户环境变量，不入库）；alias 默认 `arco_key`；条件守卫：仅当任务名含 Release/Bundle/build 才校验并拦截（防 GIGI V39-A1 旧版无条件抛挡死 debug/test/lint）。:brokerprobe 同模式、同一 keystore（signature 权限按证书比对）
- R8 规则（`D:\AndroidStudioProjects\Arco\app\proguard-rules.pro`）：keep kotlin.Metadata、@Serializable 的 $$serializer/Companion、RoomDatabase 子类/@Entity、ListenableWorker 构造器、BuildConfig、枚举 values/valueOf、`kotlinx.coroutines.BuildersKt`（runBlocking 唯一保留原因：release androidTest 注入器需要，业务代码禁用 runBlocking）；已登记边界：R8 不改字符串常量 ⇒ Supabase 端点与 publishable key 在 DEX 明文（公开键，真正边界=Edge Function+RLS）

### :desktop（`D:\AndroidStudioProjects\Arco\desktop\build.gradle.kts`）
- 产物形态：`packageGreenZip` → `Arco-1.0.4-windows-x64.zip`（免安装绿色版，NFR-6 ≤80MB）＝ jpackage `--type app-image`（targetFormats 只留 AppImage，Non-Goals 明确不做 MSI/EXE）+ jlink 精简运行时（`modules("jdk.unsupported")` 修 sun/misc/Unsafe 崩溃）+ `packaging\README.txt`；WiX 占位目录任务规避 offline 下载
- 体积收敛：`subsetMaterialIconsJar` 扫 class 常量池把 material-icons-extended（37MB/11105 类）裁成按引用子集（约 45KB），空子集则构建失败
- 桌面类路径冲突两处修复（注释完整记录）：① 排除 `androidx.compose.ui:ui-graphics-jvmstubs` 与 `androidx.navigation:navigation-compose-jvmstubs`（桩 throw NotImplementedError 与 CMP 1.8.2 真实现同包同签名 ⇒ 主页滑动即崩；回归闸 `.agent_work\verify_no_stub_bindings.py`）；② `:desktop` 全 Classpath 排除 Google `androidx.compose.{animation,foundation,runtime,ui}` 组（JetBrains fork 同包名兜底）
- devTools 入口（`--screenshot` / `--inject-credential` / `--sync-now`）默认不进发布包

### 更新清单（值脱敏，只记录结构）
- `D:\AndroidStudioProjects\Arco\arco-update.json`：{versionName, versionCode, force, body, links[8]×{platform,label,url}}；`update.json` 同构 links[2]；同目录有 `arco-update.json.sig`（签名伴随文件，供客户端验签）。
- `D:\AndroidStudioProjects\Arco\local.properties`：仅一个字段 `sdk.dir`（值 <REDACTED>）。

### CI（`D:\AndroidStudioProjects\Arco\.github\workflows\`）
4 个 GitHub Actions 定时运维任务，**无构建/发布 CI**（构建全在本地，多处注释提及全程 `--offline`）：
- `keepalive.yml`（supabase-keepalive）：每 3 天 GET Supabase REST 根路径防免费档 7 天暂停
- `capacity-report.yml`（supabase-capacity-report）：每日 05:00 UTC 调 RPC `arco_capacity_snapshot()` 容量日报，80%/90% 分级建 issue
- `heat-sample.yml`（arco-heat-sample）：每日调 RPC `arco_sample_heat()` 采热度/推荐率入库
- `season-sync.yml`：每 30 分钟轮询官方公告，唯一写入 `arco_seasons`（服务端第二兜底）
- 密钥纪律：service_role/anon key 只进 GitHub Secrets，绝不入库、绝不打日志

---

## ④ 关键入口文件绝对路径清单

构建体系：
- D:\AndroidStudioProjects\Arco\settings.gradle.kts
- D:\AndroidStudioProjects\Arco\build.gradle.kts
- D:\AndroidStudioProjects\Arco\gradle.properties
- D:\AndroidStudioProjects\Arco\gradle\wrapper\gradle-wrapper.properties
- D:\AndroidStudioProjects\Arco\app\build.gradle.kts
- D:\AndroidStudioProjects\Arco\shared\build.gradle.kts
- D:\AndroidStudioProjects\Arco\desktop\build.gradle.kts
- D:\AndroidStudioProjects\Arco\brokerprobe\build.gradle.kts
- D:\AndroidStudioProjects\Arco\app\proguard-rules.pro

Android 入口与清单：
- D:\AndroidStudioProjects\Arco\app\src\main\java\com\gimw\arco\ArcoApp.kt（Application：仅 `ArcoRuntime.install(AndroidPlatformEnv(this))`）
- D:\AndroidStudioProjects\Arco\app\src\main\java\com\gimw\arco\MainActivity.kt（ComponentActivity + AppGate）
- D:\AndroidStudioProjects\Arco\app\src\main\AndroidManifest.xml（自定义 signature 权限 `com.gimw.arco.permission.BROKER_ACCESS`；provider `ArcoBrokerProvider` authority `${applicationId}.broker`；`BrokerConsentActivity`/`ScanEntryActivity`；相机权限 required=false）

平台契约 / 网络 / DB 代表：
- D:\AndroidStudioProjects\Arco\shared\src\commonMain\kotlin\com\gimw\arco\platform\PlatformEnv.kt（expect 契约：纯 String/Int 类型）
- D:\AndroidStudioProjects\Arco\shared\src\commonMain\kotlin\com\gimw\arco\platform\ArcoLog.kt
- D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\AuthHttp.kt（鉴权唯一 HTTP 出口：官方主机白名单+禁重定向+全局串行节流+异常脱敏）
- D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\DsSigner.kt（官方接口签名）
- D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\local\ArcoDatabase.kt（Room KMP）
- D:\AndroidStudioProjects\Arco\shared\src\commonMain\kotlin\com\gimw\arco\shared\HelloScaffold.kt

桌面 / 探针：
- D:\AndroidStudioProjects\Arco\desktop\src\main\kotlin\com\gimw\arco\desktop\Main.kt
- D:\AndroidStudioProjects\Arco\desktop\src\devTools\kotlin\com\gimw\arco\desktop\DevToolsMain.kt
- D:\AndroidStudioProjects\Arco\brokerprobe\src\main\java\com\gimw\arco\probe\{MainActivity,Protocol,TextureProbeActivity}.kt

云侧 / 运维：
- D:\AndroidStudioProjects\Arco\supabase\functions\arco-auth\
- D:\AndroidStudioProjects\Arco\.github\workflows\{keepalive,capacity-report,heat-sample,season-sync}.yml
- D:\AndroidStudioProjects\Arco\arco-update.json（+ .sig）、D:\AndroidStudioProjects\Arco\update.json

---

## ⑤ 工程约定

1. **注释语言与风格**：全中文注释；危险点用 🔴/⚠️ 前缀；注释携带任务编号（W3b/W4/W5a/W7c/W9…）、日期（2026-10-11 等）与规格文档章节引用（如「ARCO-产品设计规格.md §12.6」）；事故修复都在注释里写清「现象→根因→修法→回归闸」。
2. **版本注释习惯**：每个依赖版本都注一句来历——要么「与 :app 逐字一致，不新增版本轴」，要么解释下限/冲突（如 kotlinx-serialization 1.8.1=room-migration 2.8.5 下限；lifecycle 2.9.0=BOM 实际解析值）。改版本前先读注释。
3. **仓库与镜像**：pluginManagement 与 dependencyResolutionManagement 均前置 aliyun 镜像（google/central/public），`FAIL_ON_PROJECT_REPOS`（禁止模块私加仓库）；Gradle 发行版也走 aliyun。无 version catalog（无 gradle\libs.versions.toml）。
4. **DI**：无框架。平台侧 `ArcoRuntime.install(PlatformEnv)` 服务定位器（commonMain 接口 `PlatformEnv`，Android/Desktop 双 actual）；业务依赖用工厂函数（如 `createHeatRepository`）在入口装配；Context 只经 PlatformEnv 进共享层。
5. **命名**：包根 `com.gimw.arco`（:app）、`com.gimw.arco.shared`（:shared）、`com.gimw.arco.desktop`、`com.gimw.arco.probe`；expect/actual 文件后缀 `.android.kt`/`.desktop.kt`；compose resources Res 类钉死 `com.gimw.arco.shared.generated`（`publicResClass=true`）。
6. **测试约定**：jvmSharedTest 为 JVM 族共享测试层（AGP/KMP 双路挂资源）；:shared `unitTests.isReturnDefaultValues=true`（android.util.Log 未 mock）；测试资源（取证 bin/赛季 html）挂 classpath 根。
7. **安全红线**：keystore 口令只走环境变量；密钥只进 GitHub Secrets；AuthHttp 出口脱敏（消息里无 URL/token/cookie）；publishable key 是公开键不混淆。
8. **发布纪律**：桌面改版本号三处同步（见③）；改 jlink 模块集必须用 ZIP 产物复验（gradlew run 复现不了）；发版归档 mapping.txt + release 真机冒烟。

---

## 待证项（未深挖，供后续 child 跟进）
- `docs\` 约 80 份文档与任务编号（W3-W9）的对应关系未逐一核对（本次只引用了构建注释里出现的章节号）。
- `supabase\functions\arco-auth` Edge Function 的内部逻辑（ES256 JWT 签发、扫码凭据校验）属云侧 child 范围。
- `shared\schemas\` Room schema 快照数量未清点。
- 根目录 `build\`、`.agent_work\` 各历史任务产物目录（smali*、r8check、mapping 等）为排障痕迹，未纳入正文。
