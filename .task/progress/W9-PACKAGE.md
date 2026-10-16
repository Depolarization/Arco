# W9-PACKAGE ｜ 状态：**done**（末单，项目收官）

> 2026-10-17 ｜ JAVA_HOME=`C:/Users/oscur/.jdks/ms-21.0.12.1` ｜ 上游 W8（done，主代理已终验）
> 本单：spec Task 9 + §Goals「免安装绿色 ZIP（含运行时），解压即用」+ §Non-Goals「不做 MSI/EXE 安装包」+ NFR-6「ZIP ≤ 80MB」。

## 结论
绿色 ZIP 已产出并**在全新临时目录里真启动成功**：
`desktop/build/greenZip/Arco-1.0.0-windows-x64.zip` = **71,932,006 B（68.6 MiB / 71.93 MB）≤ 80MB**，
含 `Arco.exe` + 自带 jlink 运行时（156 条目）+ 64 个 jar + `README.txt`，230 条目、零临时产物/零凭据。
打包走 **jpackage `--type app-image`**（经 CMP 插件 `TargetFormat.AppImage`），**未产出任何 MSI/EXE 安装包**。
体积从 103MB 收敛到 71.93MB 的唯一手段是**按字节码引用裁剪图标库**（37MB→45KB 子集），**零功能删减、零依赖变更**。
门槛①–⑧ **全绿**；守恒 **357**（app 51 + shared-android 306）；`assembleRelease` **用真实环境变量签名**通过。
🔴 本机不可自动化的（无 JDK 客户机、TR-7.4 交互自然度 rubric）连同 W8 表三 10 项一并列入「待人工」，未伪造任何一项。

## Commits
- `3cb55cb` `feat(移植W9)`：`:desktop` app-image + 图标子集 + 绿色 ZIP 打包链（`desktop/build.gradle.kts`）+ 打包素材（`desktop/packaging/arco.ico`、`README.txt`）
- `docs(移植W9)`（本探针所在提交，hash 见 `git log -1`）：本探针 + 干净环境取证 3 张（`W9-screens/`）+ ZIP 内容清单（`W9-zip-listing.txt`）+ `PITFALLS` B48–B51

---

## 1. 打包链路与复现命令

```bash
JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1" \
  ./gradlew --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix
# → desktop/build/greenZip/Arco-1.0.0-windows-x64.zip
```
三段任务（全部在 `desktop/build.gradle.kts`，无新插件/无新依赖）：
1. `:desktop:createDistributable` = CMP 插件调 **`jpackage --type app-image`** ⇒ `app/Arco/`（exe + `runtime/` + `app/*.jar`），未压缩 **170MB**。
2. `:desktop:subsetMaterialIconsJar` = 图标子集（见 §2）。
3. `:desktop:packageGreenZip`（Gradle 内置 `Zip`）= app-image 目录 + `README.txt` ⇒ ZIP，**顶层目录名带版本/OS/架构**（`Arco-1.0.0-windows-x64/`）。

**三处踩坑与处置（都是本单新增的坑，值得留档）**
| 现象 | 根因 | 处置 |
|---|---|---|
| `:downloadWix` 在 `--offline` 下**连 onlyIf 都抛**（`Unable to download file 'wix311.zip' in offline mode`） | 默认 `targetFormats` = 当前 OS 全部格式（Windows ⇒ Msi+Exe），把 WiX 拉进任务图；而 WiX 只有安装包才用 | `targetFormats(TargetFormat.AppImage)`（= `--type app-image`）；插件要求集合非空 ⇒ 不能留空 |
| 只剩 AppImage 后，`createDistributable` 仍报输入目录 `build/wix311` 不存在 | 插件在 Windows 上**无条件**把 `wixToolsetDir` 声明成 jpackage 任务输入，app-image 根本不碰它 | `prepareWixPlaceholder` 建空目录占位 + `dependsOn` 前置（**必须靠任务顺序**：Gradle 在执行前就快照/校验输入，`doFirst` 补来不及）⇒ 不必为打绿色包下载 WiX |
| `:desktop:checkRuntime` 需要 `org.jetbrains.compose:gradle-plugin-internal-jdk-version-probe:1.8.2`，离线缓存里没有 | CMP 插件的 jlink 探针构件（**不是项目依赖**，不改任何版本） | 🔴 **本单唯一一次破例不 `--offline`**（仅 `:desktop:createDistributable` 那一次），拉取后已进本机 Gradle 缓存；此后全流程 `--offline` 复跑通过（见「干净复跑」）。除此之外全程离线。 |

**运行时来源**：本机 MS JDK 21 带 70 个 `jmods` ⇒ 用插件的 `createRuntimeImage`（**jlink**）生成精简运行时，
实际模块集（写在 `runtime/release` 的 `MODULES=`）= `java.base java.datatransfer java.xml java.prefs java.desktop java.logging jdk.crypto.ec`
⇒ 已经是 AWT/Skiko 所需的最小闭包（无 `jdk.localedata` 等大块头），未再手工裁剪（再裁就要动 `java.desktop` ⇒ 会砍功能）。
`runtime/bin` 里**没有 `java.exe`**（jlink `--strip-native-commands`）⇒ 该运行时只能由同目录的 `Arco.exe` 经 `jvm.dll` 拉起，天然不可能借用系统 JRE。

**图标**：`desktop/packaging/arco.ico` 由现有 `shared/src/desktopMain/composeResources/drawable/application_icon.png`（192×192）
包一层 ICO 容器（PNG-payload ICO，Vista 起合法）得到；重生成 = 把该 PNG 按 `ICONDIR(6)+ICONDIRENTRY(16)+PNG` 拼头（10,211 B）。

## 2. 体积收敛（103MB → 71.93MB，零功能删减）
- 事实：`material-icons-extended-desktop-1.7.3.jar` 单包 37MB / **11,105 个图标类**，压进 ZIP 后**原样占 36,063,552 B**（jar 已 deflate，ZIP 再压只省 5%）⇒ 整包 103.0MB，超 NFR-6。
- 处置（dispatch 指定的 jdeps 路线）：**扫 class 常量池取真实引用**，只保留命中的类 ⇒ 子集 jar **44,998 B**，当前 **14 个类**（`outlined/{Article,CalendarMonth,ChevronLeft,ChevronRight,Circle,ExpandMore,Inbox,MyLocation,QueryStats,RadioButtonUnchecked,ReceiptLong,WorkspacePremium}Kt` + `automirrored/outlined/{HelpOutline,Logout}Kt`）。
- 🔴 **为什么不是砍功能**：凡代码引用到的类必然进常量池 ⇒ 必然进子集；`Icons` 本体与 `Check/Add/Close/Person/ArrowBack` 等 8 个引用落在 `material-icons-core`（**整包保留、未动**）。
- 🔴 **不是手工清单**：素材与引用方**都取自已产出的 `app-image/app/`**（“扫的就是要发的”），子集每次构建重算 ⇒ 以后新增图标自动跟上；扫描时排除 extended 自身（其 `AllIcons` 聚合会自引用 11,118 处，否则子集退化成整包）。
- 兜底断言：引用命中 0 ⇒ 任务直接 `GradleException` 停住，绝不产出「图标全崩」的包。
- 依赖声明：**`:app`/`:shared` 一字未改**（Android 照旧拿完整库）；`runtimeClasspath` 也未动 ⇒ `:desktop:run` 与开发路径行为不变，裁剪只发生在 ZIP 装配（同名替换，`app/Arco.cfg` 的 classpath 行零改动）。
- 体积账：103.0 − 36.06 + 0.045 ≈ **67MB** 理论值，实测 **71.93MB**（差值 = 子集 jar 重压 + 时间戳）。

## 3. ZIP 产物与内容清单（门槛④⑥）
- 路径：`desktop/build/greenZip/Arco-1.0.0-windows-x64.zip`；交付副本已拷 `.agent_work/out/`（**ZIP 不入库**，`.gitignore` 已覆盖 `.agent_work/**/out/`、`*.zip`）。
- 体积：**71,932,006 B = 68.6 MiB = 71.93 MB** ≤ 80MB ✅
- `unzip -l` 全量 235 行已存 `.task/progress/W9-zip-listing.txt`。摘要：
```
230 个条目；含 runtime/ 的条目 156 个（证明自带运行时在包里）
Arco-1.0.0-windows-x64/Arco.exe            452,096   ← 双击这个
Arco-1.0.0-windows-x64/README.txt            1,728   ← 启动方式/系统要求/数据目录
Arco-1.0.0-windows-x64/runtime/release         125   ← MODULES=java.base … java.desktop …
Arco-1.0.0-windows-x64/runtime/lib/modules 53,304,989 ← jlink 镜像
Arco-1.0.0-windows-x64/runtime/bin/awt.dll  1,488,896
Arco-1.0.0-windows-x64/app/*.jar 共 64 个（含 material-icons-core 878,084 与
   子集后的 material-icons-extended-desktop-…jar 44,998）
可疑条目 grep（.task / session.json / stoken / .keystore / device_id / .db）= **0**
```
- 干净复跑：删 `desktop/build/{greenZip,iconSubset,compose/binaries}` + `build/wix311` 后整链重跑 ⇒ BUILD SUCCESSFUL，12s，产物 71,932,006 B（与首跑差 2 B = ZIP 时间戳）。

## 4. 解压即用证据（门槛⑤，全新临时目录）
解压到 `C:\Users\oscur\AppData\Local\Temp\arcow9.ttxV5c`（`mktemp -d` 新建，非工程目录），
启动时 **`env -u JAVA_HOME` + 从 PATH 剥掉 Oracle java8 目录**（本机 PATH 上确有 `java`，剥掉以证不借系统 JRE），
并把 `APPDATA` 指到临时子目录（证不读工程/真实凭据）。

| 证据 | 实测 |
|---|---|
| **真窗口起来** | 无参数启动 `Arco.exe` ⇒ 15s 后 `Get-Process Arco` → `Id=40264 MainWindowTitle=Arco Responding=True`（真窗口标题、消息循环未卡死；另有子进程 40520）⇒ 之后 `taskkill /IM Arco.exe /F` 收工 |
| **首启数据目录自建** | 临时 `APPDATA\Arco\` 下新生成 `arco.db` / `-shm` / `-wal` / `.lck` / `device_id`；真实 `%APPDATA%\Arco`（含 `avatar_http_cache`）**未被读写** ⇒ 不依赖工程目录、不依赖既有凭据 |
| **登录墙渲染** | `Arco.exe --screenshot <临时目录>` ⇒ 退出码 0，**16/16 张 PNG 全部产出**（3 登录墙尺寸 + 13 主界面/二级页/暗色）；`login-default-420x900.png` 见「Arco / 扫码登录 / 正在生成二维码…」 |
| **图标子集充分性** | 同一批 PNG 覆盖全部有图标的页面：`tab-my` 里 ✓ 选中、+ 添加账号、登出、四 tab 的 游玩/逐局记录/段位/我的 图标**全部正常绘制**（缺类会在合成期抛 ⇒ 该张 PNG 不会出现） |
| 取证副本 | `.task/progress/W9-screens/cleanroom-{login-wall,tab-my-icons,tab-home}-420x900.png`（3 张） |

> 🔴 离屏 16 张走的是 harness 桩 provider（假账号、动作 no-op、不联网），只证「打包产物可启动 + 路由/渲染成立 + 图标不缺」，
> **不**等同于真凭据有数据态（沿用 W8 表三口径）。真窗口那一次是**无参数生产路径**（登录墙 ⇒ 与桩无关）。

## 5. 门槛①–⑧（实测）
| # | 判据 | 实测 |
|---|---|---|
| ① | 三编译任务 | ✅ BUILD SUCCESSFUL（`:shared:compileKotlinDesktop`/`:shared:compileDebugKotlinAndroid`/`:desktop:compileKotlin`） |
| ② | `:app:assembleDebug :app:assembleRelease` | ✅ BUILD SUCCESSFUL（2m16s）；口令取自环境变量 `ARCO_STORE_PASSWORD`/`ARCO_KEY_PASSWORD`/`ARCO_KEY_ALIAS`（**三者均已 SET**，非伪造）；产物 `app-debug.apk` 32,535,256 B、`app-release.apk` 4,515,086 B |
| ③ | 三套测试 + 守恒 | ✅ 删 `test-results` 强制重跑：**app 51 / 0 / 0 / 0** + **shared(android) 306 / 0 / 0 / 0 ⇒ 守恒 357**；shared(desktop) **329 / 0 / 0 / 0**；failures/errors/skipped 全 0 |
| ④ | ZIP 路径 + 体积 ≤80MB | ✅ §3，71.93MB（ZIP 未入库，副本在 `.agent_work/out/`） |
| ⑤ | 解压即用证据 | ✅ §4（全新临时目录 + 真窗口标题 + 16/16 离屏 + APPDATA 隔离） |
| ⑥ | ZIP 内容清单（含运行时） | ✅ §3，全量清单入 `W9-zip-listing.txt`，`runtime/` 条目 156 |
| ⑦ | `import android.` in jvmSharedMain/commonMain | ✅ **0** |
| ⑧ | 版本一致性 | ✅ `:app` `versionName "1.0.0" / versionCode 3`（`app/build.gradle.kts:44-45`）== `PlatformEnv.desktop` `DESKTOP_VERSION_NAME "1.0.0" / DESKTOP_VERSION_CODE 3`（`PlatformEnv.desktop.kt:11-12`）⇒ **本单零改动即已一致**（W7a 裁决③落地） |
| 附 | 云盐 | ✅ `ARCO_CLOUD_SALT|cloudSalt` = **0**（本单未引入、未修改任何盐） |
| 附 | Non-Goals | ✅ 无 MSI/EXE 安装包产物（`build/compose/binaries` 下只有 `app/`，无 `msi`/`exe` 目录） |

## 6. 🔴 以后改版本要同步的地方（本单结论）
1. `app/build.gradle.kts` `defaultConfig.versionName` / `versionCode` —— **权威**（Android APK + 桌面版本号的唯一来源，裁决③）。
2. `shared/src/desktopMain/.../PlatformEnv.desktop.kt` 的 `DESKTOP_VERSION_NAME` / `DESKTOP_VERSION_CODE` —— 桌面运行期「关于页/检查更新」读这里，**必须与 1 同值**。
3. `desktop/build.gradle.kts` 的 `arcoVersionName` —— **派生值**（仅 jpackage 包体元数据 + ZIP 顶层目录名 `Arco-<版本>-windows-x64`），改 1 时同步改它，否则交付物目录名会停在旧版本。
（`versionCode` 不进桌面打包脚本：jpackage 的 `packageVersion` 只接受 `x.y.z` 形态，用 versionName。）

## 7. 待人工复测（本机不可自动化）
> 🔴 逐项「步骤/预期/不通过记什么」由 **WT-SMOKE** 单收口成 `.task/progress/WT-SMOKE-LIST.md`（18 项，已派单）。
> 本节只登记 **W9 新增**的人工项 + 一条对 WT-SMOKE 的输入：**「方式 A 一键启动」现在真的可用**，
> ZIP = `.agent_work/out/Arco-1.0.0-windows-x64.zip`（双击 `Arco-1.0.0-windows-x64\Arco.exe`）。

1. 🔴 **真·干净机器（无 JDK/JRE 的 Windows）解压双击**：本机装有 JDK ⇒ 只能证明「ZIP 自带运行时存在且 `Arco.exe` 只认它（`runtime/bin` 无 `java.exe`、启动时已剥 `JAVA_HOME`/PATH 上的 java）」，**无法**证明客户机零 JRE 场景。需一台干净 Windows 或虚拟机。
2. 🔴 **TR-9.3 架构健康度 rubric ≥4** 与 **TR-7.4/AC-7 桌面交互自然度 rubric ≥4**：真窗目视（rail↔bar 拉宽缩窄、鼠标/滚轮、暗色、文件对话框）。本机离屏只能证渲染。
3. 🔴 **SmartScreen**：本包未做代码签名 ⇒ 首启会有「已保护你的电脑」提示（README 已写明处置）。需真机确认提示文案与流程可接受。
4. 🔴 **W8 表三 10 项全部沿用**（真扫码登录、有数据态渲染、云端 E2E、导出/导入真对话框、检查更新真链路+force、≥21 天提醒、DPAPI 跨用户、UI 自然度、关窗 SyncTicker 取消日志、「永不」档残留清除）——本单未触碰任何一项，均未验证。

## 8. 本单改动清单
- `desktop/build.gradle.kts`：`nativeDistributions`（AppImage 目标 + 图标 + 版本/vendor/description）、`prepareWixPlaceholder`、`subsetMaterialIconsJar`、`packageGreenZip`。
- 新增 `desktop/packaging/arco.ico`（10,211 B，由现有 PNG 包 ICO 容器）与 `desktop/packaging/README.txt`（1,728 B，进 ZIP 根）。
- 新增 `.task/progress/W9-PACKAGE.md`（本文件）+ `W9-screens/` 3 张 + `W9-zip-listing.txt`。
- `.task/PITFALLS.md` 追加 **B48–B51**（WiX onlyIf 离线抛 / `wixToolsetDir` 输入校验 / 插件内部探针构件离线缺失 / 图标库体积真凶）。
- 🔴 `START-HERE.md §3` 与 `任务清单-main.md` 的 W1–W9 收口**本单未动**：按 START-HERE §5「以 git log 为准」+ PITFALLS C2「同文件串行」，留给主代理统一收口（含 `windows-port-plan.md` §收尾必做 的 WD-REVIEW / WT-SMOKE / 最终报告三项）。
- 🔴 未引入/未修改任何云盐；未引新依赖、未改任何依赖版本；未动不移植清单；未删 `ROUTE_DETAIL` 注释；未 `git add -A`；ZIP 与 app-image 产物不入库。

---

## ✅ 主代理独立终验（2026-10-17 02:0x）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :desktop:compileKotlin :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`

| 门槛 | 主代理实测 |
|---|---|
| ① 编译 | ✅ 三编译任务 BUILD SUCCESSFUL |
| ③ 三套测试 | ✅ app **51/0/0** + shared(android) **306/0/0** = **守恒 357** |
| ⑦ 平台泄漏 | ✅ `jvmSharedMain`+`commonMain` `import android.` = **0** |
| ④ **ZIP 体积** | ✅ `Arco-1.0.0-windows-x64.zip` = **71,932,006 B（71.93 MB ≤ 80MB）**；`desktop/build/greenZip/` 与 `.agent_work/out/` 两份同大小 |
| ⑥ **ZIP 内容** | ✅ **230 条目**：`Arco.exe`(452,096B) + **`runtime/` 156 条目**（jlink 精简运行时）+ **65 jar** + README.txt；解压后合计 133.0 MB |
| Non-Goals | ✅ `desktop/build/compose/binaries/` 下只有 `main`，**无 msi/exe 安装包产物** |
| 附 ZIP 未入库 | ✅ `git ls-files | grep -i zip` = **0** |
| 附 版本一致性 | ✅ `:app` `1.0.0/3` == `PlatformEnv.desktop` `DESKTOP_VERSION_*` `1.0.0/3` |

**W9 状态：done（主代理已终验）**

**🎉 W1–W9 全部码务完成。** 版本同步的三个收口点子代理已查明（`:app` defaultConfig 权威 · `PlatformEnv.desktop` 常量 · `desktop/build.gradle.kts` 派生值），已记入探针 §6。

**W9 新增人工项**：① 无 JDK 干净客户机双击（本机有 JDK，只能证 ZIP 自带运行时且 exe 只认它）② **SmartScreen 提示**（本包未代码签名）③ TR-9.3 / TR-7.4 两个 rubric ≥4 真窗目视。
