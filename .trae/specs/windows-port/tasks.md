# Arco Windows 版移植 - 实施计划

> **修订记录**
> - 2026-10-09 初稿（基线：Android 0.1.x / 165 单测 / CloudBase）
> - **2026-10-14 修订**（基线：Android **1.0.0** / **341 单测** / **Supabase**）：
>   ① 云盐（`ARCO_CLOUD_SALT`）相关步骤全部删除——换库后客户端不再派生任何盐；
>   ② 测试基线 165 → **341**（各 Task 的 TR 判据同步更新）；
>   ③ 新增平台 actual 面：导出/导入（SAF ↔ 桌面文件对话框）、二维码存相册（MediaStore，桌面端不移植）；
>   ④ 功能走查清单补：段位页 / 赛季页 / 导出导入 / 同玩者 / 强制更新 / 云频率四档；
>   ⑤ 明确 NavigationRail 在 Android 已不可达（R11 锁竖屏），桌面端是其唯一使用场景。
> - **2026-10-16 修订**（基线：Android 1.0.0 + 热度/详情页批次 / **356 单测 / 137 main 文件 / Room v6 10 实体**）：
>   ① 测试基线 **341 → 356**（新增 `HeatParserTest` 8 例 + `DetailParserTest` 6 例 + 其它 1 例；各 Task 的 TR 判据同步更新）；
>   ② Room 实体 **9 → 10**（+`LevelHeatEntity`/`LevelHeatDao`，DB version **5 → 6**，含 `MIGRATION_5_6` 与 schema 基线 `6.json`）；
>   ③ 需迁移的新目录：`data/heat/**`（3）、`data/detail/**`（5）、`ui/screens/detail/**`（3）、`ui/screens/my/MyHeatCard.kt`；
>     前两者**不含 android import**，可直接入 jvmSharedMain；两个 `createXxxRepository(context)` 工厂需 expect/actual 或共享 ServiceLocator 化；
>   ④ 云侧新增 `arco_level_heat` 表 + `arco_sample_heat` / `arco_heat_series` 两个 RPC；**桌面端只读序列，不做后台累积**（累积由 CI `heat-sample.yml` 负责）；
>   ⑤ 🔴 **FR-11 奇域热度 / FR-12 奇域详情页 不移植**（用户 2026-10-16 裁决「暂不移植已被隐藏的功能」）：
>      `data/heat/**`、`data/detail/**`、`data/gateway/{LevelHeatClient,CommentClient,StageDetailClient}.kt`、
>      `ui/screens/detail/**`、`MyHeatCard`、`DetailEntryRow` **全部保留在 `:app`，不入 `:shared`**；
>      `ArcoNavHost` 的 `ROUTE_DETAIL` composable 已注释停用（2026-10-16）。
>      🔴 **死代码纪律：任何「未使用符号」清理不得删除这些文件**（隐藏 ≠ 废弃，用户明示未来可能加回）。
>      ⇒ Task 3 / Task 5 / Task 8 相应内容全部改为「确认不含」（见 AC-9）。
>   ⑥ Task 8 走查清单补 AC-9 四项检查；Task 3 实体数、Task 9 统计口径同步。

源集布局（:shared）：
- `commonMain`：expect 平台契约、纯 KMP 代码
- `jvmSharedMain`（androidMain/desktopMain 共同 dependsOn 的 JVM 族中间源集）：现有 **120 个 main 文件中除平台壳外的绝大部分**
- `androidMain`：Keystore/SharedPreferences actual、WorkManager 保活、Intent/Toast、Room Context builder、DataStore 路径、SAF 导出、MediaStore 存图
- `desktopMain`：DPAPI actual(JNA)、协程定时同步、java.awt Desktop、Room 文件 builder、DataStore 路径、ZXing actual、AWT 文件对话框
- 测试同理（jvmSharedTest + android unit test）；基线 **41 个测试文件 / 356 用例**

## Task 1: 多模块 Gradle 脚手架
- **Status**: `pending`
- **Priority**: high
- **Depends On**: None
- **Description**:
  - settings.gradle.kts 增加 `:shared`、`:desktop`。
  - 新建 `:shared`（kotlin multiplatform + android library + compose + serialization + KSP）：androidTarget()、jvm("desktop")；创建 jvmSharedMain/jvmSharedTest 中间源集并让两端 defaultSourceSet.dependsOn；JDK 17 对齐（工程当前 jvmTarget 17）。
  - 新建 `:desktop`（org.jetbrains.compose plugin + application）：空窗口 main 入口。
  - 改造 `:app` 为依赖 `:shared` 的壳（先保留源码不搬，验证依赖接线）。
  - 统一仓库镜像（阿里云 + central，照抄现有 settings.gradle.kts）。
- **Acceptance Criteria Addressed**: AC-1
- **Test Requirements**:
  - `rule` TR-1.1: `:shared` 元数据/构建脚本评估通过、`:desktop` 空窗口可 `:desktop:run` 启动、`:app` 可 assembleDebug；证据：Gradle 成功输出
- **Notes**: 脚手架阶段不搬业务代码；KSP 版本需匹配 Kotlin 2.1.20。

## Task 2: domain 层迁入 jvmShared
- **Status**: `pending`
- **Priority**: high
- **Depends On**: Task 1
- **Description**:
  - 将 domain（`ArcoConstants`、time/GameDay、stats/MatchStats、model、sync/CloudSyncPolicy、rank/*、season/*、util/ChartMath 等）迁入 `:shared` jvmSharedMain，包名保持 com.gimw.arco。
  - 对应测试迁入 jvmSharedTest（JUnit4）。
  - `:app` 删除已迁源码，改引用 shared。
- **Acceptance Criteria Addressed**: AC-1, AC-2
- **Test Requirements**:
  - `rule` TR-2.1: domain 测试在 shared JVM 测试任务全绿；`:app` assembleDebug 成功；证据：测试统计
  - `rule` TR-2.2: 迁入用例数与迁移前 domain 测试数一致；证据：前后数量比对

## Task 3: data 层迁入与平台契约 expect 化
- **Status**: `pending`
- **Priority**: high
- **Depends On**: Task 2
- **Description**:
  - data 全部（auth 模型/HTTP/AuthManager、gateway、cloud、peers、season、settings、window、sync、update、local entities/dao、LocalRepository）迁入 jvmSharedMain。
  - Room 升级 2.8.5、kapt→KSP：ArcoDatabase 改为 KMP 形式，`expect fun arcoDatabaseBuilder(): RoomDatabase.Builder<ArcoDatabase>`；androidMain actual（Context）、desktopMain actual（文件路径 + sqlite-bundled 驱动）；schema 导出保持。**现有 10 实体 / 10 DAO 全量迁移**（2026-10-16 +`LevelHeatEntity`/`LevelHeatDao`，DB version = **6**，MIGRATION_5_6 与 `6.json` 一并迁移）。
  - 🔴 2026-10-16 用户裁决：`data/heat/**` 与 `data/detail/**`（及 `data/gateway` 的 `LevelHeatClient`/`CommentClient`/`StageDetailClient`）**不移植**，保留在 `:app`。⇒ Task 3 **不得**把这两个包移入 shared；`:app` 侧保持现状可编译。
  - 🔴 桌面端热度/详情：**既无 UI 也无数据层**（用户明示本版不含）；`heat-sample.yml` 与云表属 CI/云侧资产，与桌面端解耦，保持运行。
  - DataStore 改 preferences-core（DataStoreFactory + PreferencesSerializer），路径由 PlatformEnv 提供；**三个设置键（天分界/忽略完成对局/云频率档位）与窗口选择键语义不变**。
  - 定义 commonMain expect 平台契约：`PlatformEnv`（版本名/码、files 路径、openUrl、toast、平台标识）、`CredentialStore`、device_id 小存储、`BackupFileIo`（导出/导入文件读写）。
  - 🔴 **云端常量整组照搬 `ArcoConstants`**（`SUPABASE_URL` / `SUPABASE_ANON_KEY` publishable 公开键 / `/rest/v1` / `/functions/v1/arco-auth` / `cloud_uid = "u<gameUid>"`）；**不引入任何云盐、不做口令派生**（初稿的 ARCO_CLOUD_SALT 注入步骤已作废）。
  - CredentialStore android actual＝现有 Keystore 实现（迁 androidMain，逻辑不变）。
  - keepalive/WorkManager 整体留 androidMain；新增 desktop 协程定时同步器接口。
  - 测试（含 MockWebServer 云层、落库层）迁入；Room 相关测试以 sqlite-bundled 在 JVM 运行。
- **Acceptance Criteria Addressed**: AC-1, AC-2, AC-8
- **Test Requirements**:
  - `rule` TR-3.1: shared JVM 测试全绿且用例总数 ≥ 迁移前（356）；证据：测试 XML 统计
  - `rule` TR-3.2: KSP 在 android 与 desktop 两个目标均成功生成 Room 代码；证据：编译输出
  - `rule` TR-3.3: `:app` 单测 356 保持全绿、assembleRelease 可签名；证据：Gradle 输出
  - `rule` TR-3.4: 共享层源码 grep `android.*`/`androidx.*` 为 0（平台壳除外）；证据：grep 结果

## Task 4: Compose 资源迁移
- **Status**: `pending`
- **Priority**: high
- **Depends On**: Task 1
- **Description**:
  - strings.xml 迁入 `:shared` composeResources，全部 `R.string.*` / `stringResource(R.string…)` 改 `Res.string.*`。
  - drawable（千星头像占位图 900001/900002/900003、段位徽章、图标等）迁入 composeResources，引用改 Res.drawable。
  - androidManifest 用的 label/主题 XML 保留 `:app`（或 androidMain res）。
  - 两端编译验证。
- **Acceptance Criteria Addressed**: AC-2, AC-8
- **Test Requirements**:
  - `rule` TR-4.1: shared 两端（android/desktop）编译均通过，无 R 类引用残留；证据：编译输出 + grep 结果
  - `rule` TR-4.2: 迁移键数与原 strings.xml 一致（无丢失）；证据：键数比对

## Task 5: ui 共享层迁入与入口改造
- **Status**: `pending`
- **Priority**: high
- **Depends On**: Task 3, Task 4
- **Description**:
  - ui/theme、components、screens（**home / records / rank / my / season**）、about、sync、update、login 界面迁入 jvmSharedMain（含 ArcoCharts 图表组件、ArcoAvatar、GameCard、详情对话框）。
  - Coil 2 → Coil 3（ArcoAvatar 等），网络图片在两个目标可用（千星头像 CDN）。
  - navigation 改 org.jetbrains.androidx.navigation:navigation-compose（API 对齐 2.9）；ArcoNavHost 行为不变（**底部导航 + NavigationRail（≥840dp）+ 四 Tab：游玩/逐局记录/段位/我的**）。
  - ViewModel 改 org.jetbrains.androidx.lifecycle 2.9 的 ViewModel/viewModelScope；GateViewModel 去 AndroidViewModel/Application，经 PlatformEnv 与各 actual 接线（共享 ServiceLocator）。
  - AppGate 保留组合树结构（CompositionLocal、登录覆盖层、更新对话框宿主、强制更新分支）。
  - 二维码生成 expect：android/desktop actual 均用 ZXing core。
  - 🔴 `QrImageSaver`（二维码存相册，MediaStore）不迁共享层：Android 保留，桌面端不提供该动作（或改存文件）。
  - 🔴 `ui/screens/detail/**`、`ui/screens/my/MyHeatCard.kt`、`HomeScreen` 内的 `DetailEntryRow` **不迁**（用户 2026-10-16 裁决：暂不移植已隐藏功能）⇒ 迁入 screens 清单为 **home / records / rank / my / season**（不含 detail）；`ArcoNavHost` 的 `ROUTE_DETAIL` composable 保持注释状态一并迁入。
- **Acceptance Criteria Addressed**: AC-1, AC-2, AC-3, AC-8
- **Test Requirements**:
  - `rule` TR-5.1: 含 VM/Contract 测试在内的 shared JVM 测试全绿（≥356）；`:app:lintDebug` 0 error；证据：Gradle 输出
  - `rule` TR-5.2: 共享层无 android.* import；证据：grep 扫描结果
  - `rubric` TR-5.3: 接线自然度（ServiceLocator/平台契约清晰度）；scale 1-5；anchors 1=手工 new 散落各处/3=可用但边界模糊/5=装配集中、契约最小；threshold >= 4；证据：代码评审

## Task 6: Android 壳重组
- **Status**: `done`（2026-10-16 主代理验证；TR-6.2 真机冒烟并入 Task 8）
- **Priority**: high
- **Depends On**: Task 5
- **Description**:
  - 🔴 **2026-10-16 更正**：本节原写「`:app` 保留 android 平台 actual 实现（PlatformEnv android、CredentialStore Keystore、Toast、openUrl Intent、Room builder、DataStore 路径、WorkManager 保活、自启、SAF 导出、MediaStore 存图）」——
    **该描述与 spec 自身的三模块架构相矛盾**：这些 android actual 属于 **`:shared` 的 `androidMain`**（实测 **20 文件**已就位），`:app` 不该有它们。
  - **实际结果**：`:app` 收敛为 **17 文件** = 壳 2（`ArcoApp` / `MainActivity`）+ 不移植清单 15（`data/detail` 5 / `data/heat` 3 / gateway 三 client / `ui/screens/detail` 3 / `MyHeatCard` 1）。
    `ArcoApp` 只做 `ArcoRuntime.install(AndroidPlatformEnv(this))`；`MainActivity` 只做 `setContent { ArcoTheme { AppGate() } }`。
  - BuildConfig 字段（版本名/码）由 :app 生成；🔴 **无云盐字段**（实测 grep = 0）。
  - Manifest 保持既有纪律：`MainActivity` 带 `android:screenOrientation="portrait"`（R11 锁竖屏，移植不得改回）——**实测保留**。
  - BuildConfig 字段（版本名/码）由 :app 生成；🔴 **无云盐字段**。
  - Manifest 保持既有纪律：`MainActivity` 带 `android:screenOrientation="portrait"`（R11 锁竖屏，移植不得改回）。
  - 真机冒烟：启动/登录态保持/同步/四 Tab。
- **Acceptance Criteria Addressed**: AC-1
- **Test Requirements**:
  - `rule` TR-6.1: `:app:testDebugUnitTest` 356 全绿、lint 0 error、assembleRelease 成功（体积 4–6 MB 量级）；证据：Gradle
  - `rule` TR-6.2: 真机启动且登录态保留；证据：截图（真机操作遵守既有纪律：只做装包/截图/点按/拉日志类可逆操作）

## Task 7: Desktop 壳与平台 actual 实现
- **Status**: `pending`
- **Priority**: high
- **Depends On**: Task 5
- **Description**:
  - `:desktop` main：application { Window } 标题 Arco，默认 420×900、最小 360×640，应用图标。
  - desktop actual：DPAPI CredentialStore（JNA jna-platform，Crypt32/Crypt32Util，密文存 ~/.arco）、device_id 文件、Room 文件 builder（sqlite-bundled）、DataStore 文件路径、openUrl（java.awt Desktop）、toast（窗口内提示）、ZXing 二维码 actual、**30 分钟协程定时同步（窗口存活期间）**、**导出/导入文件对话框（AWT FileDialog）**。
  - 🔴 **不注入任何云盐**（换库后客户端无盐）；只读 `ArcoConstants` 的公开键。
  - 强制更新：桌面端同样呈现不可关闭对话框并打开下载链接（无自动下载安装）。
- **Acceptance Criteria Addressed**: AC-2, AC-3, AC-4
- **Test Requirements**:
  - `rule` TR-7.1: `:desktop` 测试与 run 均成功；证据：Gradle/运行截图
  - `rule` TR-7.2: 登录后凭据文件为 DPAPI 密文（非明文），跨 Windows 用户解密失败，重启自动登录；证据：文件内容检查 + 两项验证记录
  - `rule` TR-7.3: 导出产物可被 Android 端导入（容器格式双向兼容）；证据：两端文件互导记录
  - `rubric` TR-7.4: 桌面交互自然度（鼠标、滚轮、窗口缩放、密度）；scale 1-5；anchors 1=明显错位/3=可用但生硬/5=符合桌面习惯；threshold >= 4；证据：多尺寸截图评估

## Task 8: 桌面端全量功能走查与云端 E2E
- **Status**: `pending`
- **Priority**: high
- **Depends On**: Task 6, Task 7
- **Description**:
  - 按 AC-3 清单逐项走查：扫码登录、自动/手动/定时同步、时间窗口条（昨天/赛季合并行）、总览 KPI + 总/场均 KDA、趋势三图、节奏两卡、逐局记录（peek/palette/选天/翻日/卡片/详情/同玩者）、**段位页（含历届赛季）**、**赛季页**、多账号、**云频率四档（含「永不」⇒ 云入口消失 + 同玩者残留清除）**、**导出/导入**、天分界重算、忽略完成对局、关于、检查更新（普通 + `force` 强制）；亮/暗各一份截图。
  - AC-5：桌面端上云 E2E + 空目录云端恢复；PostgREST 侧独立核对行数。
  - 问题就地修复并回归。
- **Acceptance Criteria Addressed**: AC-3, AC-5, AC-7, **AC-9**
- **Test Requirements**:
  - `rule` TR-8.1: 功能清单 100% 勾选；证据：走查记录 + 亮暗截图
  - `rule` TR-8.2: 上云成功且恢复行数与云端一致；证据：应用内状态 + 独立查询
  - `rule` TR-8.4: **AC-9 四项**——`:shared`/`:desktop` grep `data.heat`/`data.detail`/`ui.screens.detail`/`MyHeatCard`/`DetailEntryRow`/`ROUTE_DETAIL`/`StageDetailScreen` **全部为 0**；`:app` 中这些文件仍在（12 个）；Windows 端 UI 无「奇域详情」入口与「奇域热度」卡片；`.github/workflows/` 三个 workflow 仍在。证据：grep 清单 + `:app` 文件清单 + 桌面截图
  - `rubric` TR-8.3: UI 适配（亮/暗、缩放、Rail）；scale 1-5；anchors 按 AC-7；threshold >= 4；证据：截图与评估

## Task 9: 绿色 ZIP 打包与项目收尾
- **Status**: `pending`
- **Priority**: medium
- **Depends On**: Task 8
- **Description**:
  - 执行 `:desktop` packageDistributionForCurrentOS（含 JRE 的 Windows ZIP）；核对 ZIP ≤ 80MB。
  - 干净环境（Windows 虚拟机或用户提供机器）解压双击验证；若环境不可得则记录为用户自测项并说明。
  - 更新 .task 看板（START-HERE/任务清单/PITFALLS/progress），写入移植事件与新坑。
- **Acceptance Criteria Addressed**: AC-6, AC-8
- **Test Requirements**:
  - `rule` TR-9.1: ZIP 产出且 ≤ 80MB，解压目录含运行时；证据：产物大小与目录清单
  - `rule` TR-9.2: 干净环境启动成功；证据：截图（或用户自测确认记录）
  - `rubric` TR-9.3: 最终架构健康度复核（共享比例、actual 清单收敛）；scale 1-5；anchors 按 AC-8；threshold >= 4；证据：模块/源集统计与评审
