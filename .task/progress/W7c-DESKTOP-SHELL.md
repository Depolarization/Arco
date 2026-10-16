# W7c-DESKTOP-SHELL ｜ 状态：**done（除登录后导航 rail：阻塞待裁定，见「🔴 导航阻塞」）**

> 2026-10-17 ｜ JAVA_HOME=`C:/Users/oscur/.jdks/ms-21.0.12.1` ｜ 全程 `--offline`

## 结论
`:desktop` 应用壳成型：窗口 420×900 / min 360×640 / 图标 / SyncTicker 30min / toast→窗口内 Snackbar / 退出不清库不删凭据；
内容 = `ArcoTheme { DesktopAppRoot() = owner + AppGate }`，**与 MainActivity 同一棵组合树，壳内零 UI/业务复制**。
两处 no-op 归属已按主代理裁定落地（备份→打开所在文件夹；桌面隐藏二维码存相册）。
**未登录（登录墙）分支已真跑并离屏截图取证**（见下）。
🔴 **登录后主界面（ArcoNavHost 的 rail / 底部导航）在 CMP 1.8.2 下运行期必崩**——androidx navigation-compose 的 JVM 变体是抛异常的 jvmStubs 桩，**这不是本壳的实现缺陷，是导航库缺桌面实现**，需架构级裁定（见「🔴 导航阻塞」）。

## Commits
- `decd54e` 桌面应用壳（窗口/SyncTicker/toast→Snackbar/退出；swing Main provider；排除 Google androidx.compose.* 桩）
- `09beaa0` 桌面组合根 DesktopAppRoot（补 ViewModelStore/Lifecycle owner）
- `64dc499` 两处 no-op 归属落地 + 桌面码面尺寸上限
- `f8b1fd6` 离屏截图 harness（ImageComposeScene 渲窗口原件）
- （本 commit）探针

## 门槛①–⑧（实测）
| # | 判据 | 实测 |
|---|---|---|
| ① | `:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :desktop:compileKotlin` | ✅ BUILD SUCCESSFUL（仅 deprecation 警告） |
| ② | `:app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| ③ | 三套测试 0 失败/0 错误 + 守恒 | ✅ app **51/0/0/0** + shared(android) **306/0/0/0** ⇒ **守恒 357**；shared(desktop) **329/0/0/0**；skipped 全 0 |
| ④ | `:desktop:run` 真启动 + 截图（rail≥840 / 底部<840） | 🟡 **部分**：真启动 + 未登录墙离屏渲染取证（3 尺寸）；🔴 **rail/底部导航截图不可得**——ArcoNavHost 运行期崩（导航阻塞），见下 |
| ⑤ | 多窗口尺寸（min/default/large）不崩 | 🟡 **部分**：登录墙 360×640 / 420×900 / 1200×900 三张真渲染（含宽窗码面锁 320dp）；登录后各尺寸待导航裁定 |
| ⑥ | 退出清理：关窗后 SyncTicker 停止 | ✅ 代码级：`LaunchedEffect(Unit)` 绑组合，`exitApplication`→离开组合→协程取消，`finally` 记「SyncTicker 已随窗口关闭取消」；不清库/不删凭据。**真关窗日志取证列入人工复测** |
| ⑦ | `grep "import android\." jvmSharedMain+commonMain` = 0 | ✅ **0**（全项目 `import android.` 仅出现在 androidMain 平台壳） |
| ⑧ | 桌面壳零 UI/业务复制 | ✅ `:desktop` 只有 `Main.kt`(壳) + `ScreenshotHarness.kt`(验证件)；被渲染的 AppGate/NavHost/Screen 全是共享层原件 |

## 🔴 导航阻塞（关键发现，需主代理/用户裁定）
**现象**：登录后 AppGate 进入 `GateState.Main` → `ArcoNavHost()` → 首帧即
`kotlin.NotImplementedError: Implemented only in JetBrains fork.`（`rememberNavController`，ArcoNavHost.kt:121）。

**根因（已举证，非猜测）**：
- 工程 CMP 插件钉 **1.8.2**（`build.gradle.kts:7`）。
- `androidx.navigation:navigation-compose:2.9.8` 的 Gradle 模块元数据只发布 **android(AAR) / jvmStubs / linuxx64Stubs / metadata** 四变体，**没有真实 desktop/jvm 实现**（W5d 当年「有 JVM 变体」只验了 `compileKotlinDesktop` 能解析，把**编译期能过**误当成**运行期能用**）。
- 反编译 `navigation-*-jvmstubs-2.9.8.jar`：抛点不止一个——`rememberNavController`、`NavGraphBuilderKt.composable`、`NavHostController`、`NavController$Companion`、`NavComposeUtils_nonAndroidKt`、`BackEventCompat`、`WeakReference` 全部 `Implemented only in JetBrains fork`。
- Maven Central 查 `org.jetbrains.compose.navigation` ⇒ **numFound 0**：**根本没有可消费的 JetBrains 导航 fork**。官方桌面导航要到 **CMP 1.10（Navigation 3）** 才有。

**⇒ 结论**：CMP 1.8.2 + navigation-compose 2.9.8 下，androidx 导航在桌面**运行期不可用**，且无「改一行依赖」的银弹。登录墙不受影响（不碰导航，已真跑）。

**三条出路（都触及硬约束，须裁定，子代理不擅自动 Android 导航代码路径）**：
| 方案 | 做法 | 代价 / 违反 |
|---|---|---|
| A 升 CMP→1.10+ | 用官方 Navigation 3 桌面支持 | **违反「不改依赖版本」**；Nav3 是另一套 API，要重写 ArcoNavHost；动 Android 依赖，风险高 |
| B 第三方 KMP 导航 | Voyager/Appyx/Precompose + ArcoNavHost 拆 expect/actual（Android actual 保留 navigation-compose 不动） | **新增依赖需举证**；共享导航重写量大；两端逻辑分叉 |
| **C 桌面自写导航壳（推荐）** | desktopMain 落一个 state 驱动的 `ArcoNavHost` actual（`remember(mutableStateOf)` 选页 + 复用同一批共享 Screen + material3 Scaffold/Rail/Bar）；jvmSharedMain 的 ArcoNavHost 改 `expect`，androidMain 落**逐字不变**的现实现作 actual | 不引依赖、**Android 行为逐字不变**、符合「桌面只写平台实现」；但 ~90 行导航壳逻辑桌面侧重复（属平台实现非业务复制），且**要把现 ArcoNavHost 从 jvmSharedMain 迁到 androidMain**（虽行为不变仍触及 Android 导航代码路径）⇒ 需批准 |

**推荐 C**，但因它跨模块改共享导航骨架（含把 Android 侧 ArcoNavHost 原样搬到 androidMain），**请主代理/用户拍板后我再执行**；不批则 W7c 交付即「壳 + 登录 + 平台实装 + 两处 no-op」，登录后主界面留待导航方案。

## 截图清单（离屏真渲染，工作树内，未入库以免 binary 膨胀）
目录 `D:\AndroidStudioProjects\Arco\.task\progress\W7c-screens\`
- `login-min-360x640.png` — 登录墙最小窗
- `login-default-420x900.png` — 默认窗：顶栏「Arco」+「扫码登录」+ 二维码卡（离线转圈）+ **仅「刷新」按钮（「保存到相册」已按归属②隐藏）**
- `login-large-1200x900.png` — 宽窗：二维码卡锁 ~320dp 居中不溢出（桌面 widthIn 生效）
> 复跑：`JAVA_HOME=… ./gradlew --offline :desktop:run --args="--screenshot <dir>"`（harness 渲完自动退出）。

## 人工复测清单（本机不可自动化）
1. **🔴 登录后导航**：待方案 C 落地后，真登录 → 拉宽窗口验 rail(≥840)/底部(<840)、切 tab 保状态（V39-C 的 NavGraph 稳定性）。
2. **真关窗验 SyncTicker 取消**：`:desktop:run` 起来 → 点关闭 → 看日志出现「SyncTicker 已随窗口关闭取消」且其后无定时同步痕迹；确认库/凭据文件仍在。
3. **真点「打开所在文件夹」**：桌面导出备份成功 → Snackbar 点动作 → Windows 资源管理器打开到导出目录（`Desktop.open` 需真实桌面会话，headless 不可验）。
4. **真扫码登录**：桌面显示二维码 → 手机米游社扫码 → 登录成功（离线 harness 只能到转圈态）。
5. **TR-7.3 双端互导**：桌面导出↔Android 导入各真跑一次。
6. **DPAPI 跨用户解密失败**：需两个 Windows 账户，本机不可自动验。
7. **TR-7.4 交互自然度**：多尺寸真窗口目视（鼠标/滚轮/缩放/密度），rubric≥4。

## 新增依赖举证
`:desktop` 加 `runtimeOnly("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")`：桌面 JVM 无 `Dispatchers.Main` provider ⇒ AppGate 的 `viewModelScope` 抛「Module with the Main dispatcher is missing」。swing 是桌面标准 provider（Main→EDT），版本对齐运行时已收敛的 coroutines core 1.8.1 ⇒ **不新增版本轴**；`runtimeOnly` 不进编译类路径。
（另：`desktop/build.gradle.kts` 按组 **exclude** Google `androidx.compose.*`——非新增，是排除与 JetBrains fork 同包冲突的 jvmstubs 桩，桌面启动必需。）

## 两处 no-op 归属（已实现）
1. **备份分享**：`copyBackupForShare`=null 保留（无 FileProvider 对等物、契约可编译）；`rememberBackupShare` 桌面 actual = `Desktop.open(父目录)`，失败 toast「无法打开所在文件夹：<原因>」；MyScreen 动作标签 windows→「打开所在文件夹」/其余→「分享」。**Android 逐字不变。**
2. **二维码存相册**：`QrAlbum.desktop` 的 save/delete no-op **保留**（契约）；LoginScreen 桌面**隐藏**「保存到相册」按钮（手机相册语义无对等物）。**Android isDesktop=false，行为不变。**

---

## ✅ 主代理独立终验（2026-10-17 00:1x）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :desktop:compileKotlin :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`

| 门槛 | 主代理实测 |
|---|---|
| 编译（含 `:desktop:compileKotlin`） | ✅ 全 BUILD SUCCESSFUL |
| 三套测试 | ✅ app **51/0/0**、shared desktop **329/0/0**、shared android **306/0/0**；**守恒 51+306 = 357** |
| ⑥ 门禁 | ✅ 代码级通过 |
| ⑦ 平台泄漏 | ✅ `jvmSharedMain`+`commonMain` `import android.` = **0** |
| ⑧ 壳零复制 | ✅ `desktop/src/main/kotlin/.../` 只有 `Main.kt` + `ScreenshotHarness.kt` |

**🔴 用户报的「二维码太大需滚动」已修好并目视确认**：`.task/progress/W7c-screens/login-large-1200x900.png`（1200×900 宽窗）显示二维码卡是**居中的有界方块**（~320dp）、不再被 `fillMaxWidth()` 拉宽撑爆；下方仅剩「刷新」按钮（「保存到相册」已按归属②在桌面隐藏）。⇒ **用户反馈已闭环。**

**主代理对导航阻塞的独立核实（不采信自述）**：
- `:shared:dependencies --configuration desktopCompileClasspath` ⇒ `androidx.navigation:navigation-compose:2.9.8` **只解析到 `navigation-compose-jvmstubs:2.9.8`**（桩）；本地缓存里该 artifact 确为 `navigation-compose-jvmstubs`。
- Maven Central 检索 `g:org.jetbrains.compose AND a:navigation` ⇒ **`numFound: 0`，不存在**。
⇒ 🔴 **spec 的 Task 5 假设本身是错的**（原文写「navigation 改 `org.jetbrains.androidx.navigation:navigation-compose`」——该坐标不存在，官方桌面导航要到 CMP 1.10 / Navigation 3）。**这是第 4 处 spec/派单被实测证伪。**

**主代理裁决：方案 C**（理由：A 要升 CMP ⇒ 违反「不改依赖版本」+ Nav3 重写；B 要引第三方导航 ⇒ 新增依赖 + 共享导航大改；C 只把**路由层**按平台分开、**页面内容全部复用共享 Screen**，零新依赖、Android 逐字不变、可逆）。
⇒ 已派 **W7d-DESKTOP-NAV**。

**W7c 状态：done（已交付：桌面壳 + SyncTicker + 两处 no-op + 码面上限修复 + 登录墙三尺寸离屏取证；导航阻塞转 W7d）**
