# Arco Windows 版移植 - 产品需求文档

> **修订记录**
> - 2026-10-09 初稿（基线：Android 0.1.x，94 文件 / 165 单测 / CloudBase 后端）
> - **2026-10-14 修订**（基线：Android **1.0.0**，120 文件 / **341 单测** / **Supabase 后端**）：
>   ① 云端从腾讯云 CloudBase 换为 **Supabase**（PostgREST + Edge Function），**云盐机制整条删除**；
>   ② 云端 schema 精简（migration 008，`arco_matches` 9 列 / `result_raw` 数字态）；
>   ③ 功能面新增段位页、赛季页、数据导出导入、同玩者、强制更新、云同步四档、忽略完成对局；
>   ④ Android 端已锁竖屏（R11），NavigationRail 在 Android 上不再可达（桌面端仍可用）；
>   ⑤ 全部规模/版本数字按当前代码重新实测。
> - **2026-10-16 修订**（基线：Android 1.0.0 + 热度/详情页批次，**137 main 文件 / 41 测试文件 / 356 单测**）：
>   ① 新增 `data/heat/`（3 文件）、`data/detail/`（5 文件）、`ui/screens/detail/`（3 文件）、`ui/screens/my/MyHeatCard.kt`；
>   ② Room **v5 → v6**（+`LevelHeatEntity`，实体 9 → **10**）；新增 migration `MIGRATION_5_6` 与 schema 基线 `6.json`；
>   ③ 云端新增表 **`arco_level_heat`**（按天主键幂等）+ RPC `arco_sample_heat`（仅 service_role）/`arco_heat_series`（anon 可读），
>     详见「当前工程基线·云端」；新增 GitHub Actions workflow **`heat-sample.yml`**（每日 05:05 UTC 免登录采样官方热度）；
>   ④ 新增功能 **FR-11 奇域热度**、**FR-12 奇域详情页**（含评论区）；
>   ⑤ 🔴 **两项新功能 UI 已按用户裁决暂时隐藏**（隐藏 ≠ 删除，见 §「隐藏功能与本版发布范围」）；
>   ⑥ `LoginViewModel` 修复 P1（二维码过期自动重开加上限 10 轮），影响桌面端登录（AC 同步补一条）。

## Overview
- **Summary**: 将 Arco（《原神》千星奇域「元素战争：猛弓」数据助手）从 Android 单端工程改造为 Kotlin Multiplatform 多模块工程，在同一仓库内新增 Windows（JVM/Desktop）目标，功能与 Android **1.0.0** 全量对齐。
- **Purpose**: 让玩家在 PC 游玩场景下无需切换到手机即可查看战绩统计与逐局记录；一套代码两端维护，避免双份代码分叉。
- **Target Users**: 已在 Android 端使用 Arco 的玩家中，希望在 Windows 10/11 PC 上使用同一服务的用户。

## Goals
- 建立 `:shared`（commonMain + jvmShared 主体）+ `:app`（Android）+ `:desktop`（JVM）三模块结构。
- domain/data/ui 主体代码下沉共享源集，平台差异通过 expect/actual 收敛。
- Windows 端功能与 Android 1.0.0 对齐（清单见 FR-3~FR-10）。
- 凭据安全：Windows 端采用 DPAPI（绑定 Windows 用户）加密存储，安全等级对标 Android Keystore。
- 产出免安装绿色 ZIP（含运行时），解压即用。

## Non-Goals
- 不做 MSI/EXE 安装包（后续版本再补）。
- 不做开机自启、系统后台保活（WorkManager 无桌面对应物）；桌面端仅在应用窗口存活期间做定时同步。
- 不做 iOS / macOS / Linux / Web 目标。
- 不新增 Android 端功能、不改变现有 UI 视觉设计。
- 不实现 Windows 端系统通知。
- 不做 Android 端横屏适配（R11 已裁决锁竖屏，见 Assumptions）。

## Background & Context

### 当前工程基线（2026-10-16 实测）
- 单 `:app` 模块；**137 个 main Kotlin 文件 + 41 个测试文件**（test 38 + androidTest 3）；**356 单测全绿（0 failure / 0 error）**。
- Room **version = 6**，**10 个实体 / 10 个 DAO**（2026-10-16 新增 `LevelHeatEntity`；MIGRATION_5_6 与 schema 基线 `6.json` 均在库）。
- release 产物 4.35 MB 量级——R8 混淆 + 资源裁剪已开（未开时 17.7 MB）。
- 构建链：AGP 8.9.1 / Kotlin 2.1.20 / Gradle 8.14.5 / JDK 21 构建（**jvmTarget 17**）；compileSdk 36 / minSdk 24 / targetSdk 36。
- 依赖：compose-bom 2025.09.00（material3 + material-icons-extended）、activity-compose 1.8.2、navigation-compose 2.9.8、lifecycle-*-compose、datastore-preferences 1.1.1、okhttp 4.12.0、kotlinx-serialization-json 1.7.3、coil-compose 2.7.0、zxing core 3.5.3、room 2.7.1（kapt）、work-runtime-ktx 2.10.2、desugar_jdk_libs 2.1.5；测试 junit 4.13.2 + mockwebserver；androidTest runner 1.6.2（仅凭据注入取证用）。
- 里程碑：T0–T9 全部交付，另经 R1–R12 加固（首发 0.1.0 → **1.0.0**）。

### 云端（2026-10-14 已换库，与初稿完全不同）
- 后端 = **Supabase**（project ref `auvlvmmvelfdovwbhlvv`，东京 region）。
- 端点常量集中在 `domain/ArcoConstants.kt`：`SUPABASE_URL`、`SUPABASE_ANON_KEY`（**publishable 公开键，可入库**）、`SUPABASE_REST_PREFIX = "/rest/v1"`、`ARCO_AUTH_FN = "/functions/v1/arco-auth"`、`CLOUD_USERNAME_PREFIX = "u"`（`cloud_uid = "u<gameUid>"`）。
- 鉴权：`arco-auth` Edge Function（Deno，**ES256 非对称私钥**签 JWT，`sub = u<gameUid>`，`role = authenticated`）→ PostgREST 直连；🔴 **旧「云盐 + 口令派生」链整条作废**（`ARCO_CLOUD_SALT` 已从客户端删除）。
- 数据面：`arco_matches`（9 列，`result_raw` NOT NULL CHECK 0..3）、`arco_level_stats`、`arco_accounts`、`arco_seasons`、`arco_sync_log`、**`arco_level_heat`（2026-10-16 新增：`(level_id, sampled_day)` 主键 + `hot_score` / `good_rate_pct` / `raw_hot` / `raw_good` / `source`，按天主键幂等，无 PII，RLS 已启用且不授权直读 ⇒ 只能走 RPC）**；公开只读视图 `arco_public_games = (play_at, game_uid, result_raw)`；RPC `arco_sample_heat`（**仅 service_role**）/ `arco_heat_series(p_days)`（anon/authenticated/service_role）；RLS 一律以 JWT `sub` 判身份；P0 三档闸（单次 ≤500 / 每用户 ≤50000 / 全表硬闸 5,000,000 / `raw_kv` ≤4096 B）以 SQL 触发器实现。
- CI（GitHub Actions，公开仓库）：`keepalive.yml`（每 3 天）、`capacity-report.yml`（每日容量）、**`heat-sample.yml`（每日 05:05 UTC，免登录拉 `level/full/info` 的 `level_detail` ⇒ 解析 `hot_score`/`good_rate` ⇒ 调 `arco_sample_heat` 入库）**。⇒ 热度历史由 **CI 而非客户端**累积，桌面端同样只读该序列。

### 平台耦合面（2026-10-16 实测：137 个 main 文件中 **80 个** import android.*/androidx.*）
| 层 | 耦合文件数 | 代表与处置 |
|---|---|---|
| `data/local`（Room） | 20 | **10 实体 + 10 DAO**（2026-10-16 +`LevelHeatEntity`/`LevelHeatDao`）+ `ArcoDatabase`（v6）+ `LocalRepository`；KMP 需 Room 2.8.5 + KSP + sqlite-bundled，`expect` builder |
| `ui/*`（Compose） | 35 | screens(10，**+detail**)/components(8)/login(7)/theme(3)/update(2)/sync/navigation/about;迁 CMP + org.jetbrains 版 lifecycle/navigation |
| `data/auth` | 4 | `CredentialStore`（Keystore AES-256-GCM + SharedPreferences）、`DeviceIdProvider`、`AuthManager`、`QrLoginSession` |
| `data/keepalive` | 3 | `KeepAliveWorker`/`KeepAliveSchedule`/`AutostartPreference`——整体留 androidMain，桌面端改协程定时器 |
| `data/gateway` | 5 | `GatewayClient`/`OwnRecordsClient`/`LevelFullInfoClient`/`LevelHeatClient`/`CommentClient`（OkHttp，逻辑可共享，仅 UA/平台字段 actual 化） |
| 根 | 2 | `ArcoApp`（Application）、`MainActivity` |
| 其余各 1 | 11 | `cloud/CloudResultStore`、`settings/SettingsPreferences`、`window/WindowPreferences`（DataStore）、`sync/SyncOrchestrator`、`peers/PeerRepository`、`transfer/BackupRepository`（SAF）、`update/AppVersionRepository`、`ui/about`（ACTION_VIEW）、**`data/heat/*`（3，纯 Kotlin 无 android import，可直接进 jvmShared）**、**`data/detail/*`（5，同左）**、**`ui/screens/my/MyHeatCard.kt`** |
- 另有两个**初稿未列**的 Android 专属面：`ui/login/QrImageSaver`（二维码存相册，MediaStore）与 `androidTest` 的 `DebugCredentialInjector`（仅取证，不移植）。
- 🔴 **2026-10-16 新增注意**：`data/heat/` 与 `data/detail/` 共 8 个文件**不含 android import**（纯 OkHttp + kotlinx.serialization + org.json 仅出现在 Android 运行路径）⇒ 可直接入 jvmSharedMain；
  但 `data/heat/HeatRepository.kt` 与 `data/detail/DetailRepository.kt` 里各有一个 `createXxxRepository(context)` 工厂（取 Room DAO / applicationContext）⇒ 需 expect/actual 化或改由共享 ServiceLocator 提供 DAO。

### 🔴 新开发量清单（2026-10-16 补，此前缺失；按「搬迁/重构/新开发」三分账）

> 起因：原文档只做了「文件计数」（80 个文件 import android.*），未量化**平台能力数**，
> 导致工作量被系统性低估。见 `ARCO-Windows移植-工作量估算不一致性说明-2026-10-16.md`。

**① 搬迁（文件挪位置 + 改引用，业务逻辑零改写）—— 已完成**
`jvmSharedMain` 103 文件 / `androidMain` 15 文件（平台 actual）；domain 15 + data ~60 + 资源（209 文案 / 17 图）+ theme/components 11。
单测 357 全绿守恒（自 356 起逐单校验）。

**② 重构（必须改代码结构才能跨平台）—— 进行中**
| 项 | 实测规模 |
|---|---|
| `AndroidViewModel` → `ViewModel` | **3 个**（`AppGate` / `LoginViewModel` / `SeasonViewModel`） |
| `LocalContext` 收敛 | **7 个文件** |
| androidMain 工厂签名 `Context`→`Any?` 容错 | **7 个工厂** |
| `:app` 壳重组 | 约 150 行改动 |

**③ 新开发（平台侧本来不存在的实现）—— 未开始（Task 7）**
| 能力 | 现状 | 预估 |
|---|---|---|
| `CredentialStore`（DPAPI/JNA） | `NotImplementedError` 占位 | ~80 行 |
| `DeviceIdStore`（文件） | 占位 | ~40 行 |
| `PlatformEnv`（filesDir/dataStorePath/openUrl/toast/version） | 空实现占位 | ~80 行 |
| `SyncOrchestrator`（桌面装配） | `NotImplementedError` 占位 | ~50 行 |
| `PeerRepository`（桌面装配） | `NotImplementedError` 占位 | ~30 行 |
| `ArcoAvatar` 图片加载（Coil 桌面替代） | 占位图 | ~50 行 |
| `ArcoLog`（桌面日志） | stdout 占位 | ~10 行 |
| `ArcoDatabase` 路径（接 PlatformEnv） | `~/.arco` 临时 | ~20 行 |
| `:desktop` 壳（Window + NavigationRail + 30 分钟定时同步 + AWT FileDialog + ZXing 二维码） | 空窗口 | ~400–600 行 |
| `data/transfer` 收口（SAF → 桌面文件对话框） | 留 `:app` | 3 文件 |

⇒ **新开发合计约 1000–1300 行；重构改动约 400–500 行；业务逻辑零重写。**

### 版本选型依据（2026-10 核实，维持初稿结论）
- CMP 1.8.2 要求 Kotlin ≥2.1.0，配套 Material3 1.3.2 / Lifecycle 2.9.0 / Navigation 2.9.0-beta03，与现有 compose-bom 同代
  ⇒ **UI 不因「版本不兼容」而被迫改写**（W5a 已实测：CMP 1.8.2 × bom 2025.09.00 零冲突，material3 两边同钉 1.3.2，runtime/foundation/ui 抬到 1.9.1）；
  CMP 1.11+ 需 Kotlin 2.3.10，本期不升级 Kotlin。
- 🔴 **2026-10-16 作废声明**：本行原写「UI 零迁移」，是**越界表述**——把「版本兼容性结论」写成了「工作量结论」。
  实际 UI 层仍需 **3 个 ViewModel 去 `AndroidViewModel`**（`AppGate`/`LoginViewModel`/`SeasonViewModel`）+
  **7 处 `LocalContext` 收敛** + **7 个 androidMain 工厂签名容错化（`Context`→`Any?`）**。
  详见 `ARCO-Windows移植-工作量估算不一致性说明-2026-10-16.md`。
- Room 经典 API 稳定线 2.8.5（2026-09）支持 KMP，androidx.sqlite 2.7.x bundled 驱动；无需迁 room3 新包。

## Functional Requirements

- **FR-1 工程结构**：`:shared` KMP 模块承载 domain 全部、data 与 ui 的共享实现（jvmShared 源集）；`:app` 为 Android 壳（Application/Activity/Manifest/主题 XML/平台 actual/WorkManager/SAF 导出）；`:desktop` 为 JVM 桌面壳（窗口、DPAPI、协程定时同步、打包）。资源迁 Compose Multiplatform resources，两端共用。
- **FR-2 登录与多账号**：扫码登录（ZXing 生成二维码 + 轮询）、多账号添加/切换/登出、登出只删凭据不清本地战绩（硬约束）。
- **FR-3 游玩页**：时间窗口条（今天/昨天/近 7 天/近 30 天/赛季全程 + 赛季单行合并呈现）、个人信息卡（千星头像 + 昵称 + UID + 段位徽章）、总览 KPI（场次/胜率/胜负/净胜/最长连胜败/当前连胜败/KDA）、总 K/D/A、场均 K/D/A、趋势三图（场次柱状、胜率折线 + Wilson 置信带、KDA 折线，nice ticks）、节奏两卡（活跃时段、对局走势）、≥21 天未同步提醒条。
- **FR-4 逐局记录**：BottomSheet dock（peek 手柄 + 日期标题栏）、palette（日期 / 周X·N局，倒序）、选天与左右翻日、局卡片（时间/状态/分数/K/D/A）、详情对话框（头像/昵称/UID/结果/同玩者行）、同玩者资料按 uid 补源。
- **FR-5 段位页**：段位推算（当前段位/星级/分数、距下一段位进度）、历届赛季列表（含人工补录行）、赛季选择。
- **FR-6 赛季页**：赛季列表与边界展示（7.0 人工种子 + 官方公告解析行共存）。
- **FR-7 我的页**：账号管理卡（多账号切换/添加/登出）、云同步频率四档（3 天/7 天/20 天/**永不**）、上次云同步时间 + 立即同步、数据导出/导入（容器文件）、忽略完成对局开关、天分界 0/4 时切换、开机自启开关（Android 专属，桌面端不呈现）、关于入口。
- **FR-8 云端上云与恢复**：进主界面自动同步；窗口存活期间按档位定时上云（默认 7 天）；手动「立即同步」；云端恢复（换机场景）；云端状态显示；**「永不」档 ⇒ 云端入口整体消失且同玩者残留一并清除**（对齐关于页文案）。
- **FR-9 关于与更新**：关于页（版本号、作者 @Dexphase、段位说明、云端数据说明、反馈跳转 B 站）；启动自动检查 + 手动检查；**四镜像**依次尝试（jsDelivr / gh-proxy.com / ghfast.top / ghproxy.net，路径 `arco-update.json`）；**强制更新**（清单 `force=true` ⇒ 不可关闭对话框、单按钮「立即更新」）；普通更新对话框可关闭；下载链接取清单 `links`（系统浏览器打开）。
- **FR-10 数据导出/导入**：导出为加密容器文件（口令派生，KDF 常量内置）；导入合并（三表主键 IGNORE，事务全成或全败）；Android 用 SAF，桌面端改系统文件对话框。
- **FR-11 奇域热度**（2026-10-16 新增）：「我的」页「奇域热度」卡片 = 当前热度（官方 `hot_score` 原值，**不归一化**）+ 推荐率（官方 `good_rate`，`"--"`⇒ 不出该指标）+ 热度趋势折线（云端 `arco_heat_series` 的日序列，**`NULL` 断点禁插值禁补 0**）+ 来源脚注。诚实性：官方无数据 ⇒ 「官方暂未提供该数据」；读取失败 ⇒ 「读取失败，请稍后重试」，**两者不得混**。
  - 数据源：官方 `level/full/info` 的 `level_detail`（**免登录**，仅需 `Referer` + `x-rpc-*` 头）。
  - 历史累积由 CI（`heat-sample.yml`）负责，两端均只读 `arco_heat_series`，**桌面端不做后台轮询累积**。
- **FR-12 奇域详情页**（2026-10-16 新增）：二级页（`detail/{levelId}`）= 关卡信息（封面/名称/玩法类型/标签/人数限制）+ 简介（`level_intro` 优先，空则 `desc`）+ 更新日志（`developer_news_response.update_list[]`：`version`+`content`，**官方 content 可能是空串**）+ 热度/推荐率 + **玩家评论区（核心）**。
  - 评论：`web/api/reply/list`（**免登录**，`uid="0"`）；`cursor{next,size,sort_type}` 翻页；条目含 `user_info{uid,avatar,nickname}`、`reply_id/floor_id`、`is_recommend`、`is_owner`、`content`、`reply_stat{like_count,reply_count}`（**官方是字符串数字，解析失败 ⇒ null 不补 0**）、`sub_replies[]`（**官方预览，非完整楼中楼**）。
  - 评论区纪律：**本地排序**（默认时间倒序，重排已加载集合，脚注「排序在本机完成，并非官方排序」常驻）；只取到部分 ⇒ 「当前只取到部分评论」；读取失败 ⇒ 「评论读取失败」**不得**显示「这个奇域还没有评论」；子回复展示须配非全量提示。
  - 🔴 **PII**：他人 uid/昵称/头像**只展示不持久化**；`client_ip`/`r_user`/`self_operation` 一律不取。

### 🔴 隐藏功能与本版发布范围（2026-10-16 用户裁决）

FR-11 与 FR-12 的**代码、数据层、云侧、CI 已在 Android 端落地并通过 356 单测 + 真机冒烟**，但**入口 UI 已按用户裁决暂时隐藏**：

| 项 | Android 端现状 | Windows 移植范围 |
|---|---|---|
| 奇域详情页入口 | `HomeScreen.kt` 中 `item(key="detail_entry") { DetailEntryRow(...) }` **已注释** | 🔴 **不移植** |
| `ROUTE_DETAIL` 路由 | `ArcoNavHost.kt` 的 `composable(ROUTE_DETAIL){…}` **已注释**（2026-10-16 随之停用） | 🔴 **不移植** |
| 我的页热度卡片 | `MyScreen.kt` 中 `item(key="heat") { MyHeatCard() }` **已注释** | 🔴 **不移植** |

**不移植的文件清单（保留在 `:app`，不删、不入 `:shared`）**：
`data/heat/**`（3）· `data/detail/**`（5）· `data/gateway/{LevelHeatClient,CommentClient,StageDetailClient}.kt`（3）· `ui/screens/detail/**`（3）· `ui/screens/my/MyHeatCard.kt` · `HomeScreen.kt` 内的 `DetailEntryRow()`。

- 🔴 **死代码纪律（对移植与后续所有清理生效）**：上述文件**一律不得移除**——隐藏/停用 ≠ 废弃；用户明示未来可能加回。
- **Windows 端补回路径（将来）**：把上述文件移入 `shared` 对应源集 → 取消 `ArcoNavHost` 的 `ROUTE_DETAIL` composable 注释 → 取消 `HomeScreen`/`MyScreen` 的入口注释 → 两端各加入口呈现。
- 🔴 **本版（Windows 首发）口径**：更新内容**不含**这两项功能；关于页/更新日志不得宣称包含；桌面端同样**不呈现**这两个入口。
- 云端 `arco_level_heat` 表 + `heat-sample.yml` 属**云侧/CI 资产，与 Windows 端无关**，保持运行（Android 端将来恢复入口时直接可用）。
- 🔴 **AC-9 随之改为「Windows 端确认不含」**：`:shared`/`:desktop` 中 grep `data.heat` / `data.detail` / `ui.screens.detail` / `MyHeatCard` / `DetailEntryRow` / `ROUTE_DETAIL` **必须为 0**；`:app` 中这些文件仍在。

## Non-Functional Requirements
- **NFR-1 不回归**：改造后 Android 端 **356 单测**（2026-10-16 基线）保持全绿、lint 0 error、release 可签名产出、真机功能不回归。
- **NFR-2 桌面测试**：迁移后的纯逻辑/数据测试在 JVM 目标可运行且全绿，用例总数不减少（≥356）。
- **NFR-3 安全**：凭据与 device_id 在磁盘上不得以明文存在；DPAPI 密文绑定 Windows 用户，换用户不可解密；签名口令不入库、不进日志。
- **NFR-4 性能**：Windows 端冷启动至登录/主界面 ≤ 5 秒（中端 PC）；同步、数据库操作不阻塞 UI 线程。
- **NFR-5 兼容性**：Windows 10（x86-64）及以上；随包捆绑 Java 运行时，目标机器无需预装 JRE。
- **NFR-6 包体**：绿色 ZIP ≤ 80 MB。

## Constraints
- **Technical**: Kotlin 2.1.20 / AGP 8.9.1 / Gradle 8.14.5 / JDK 21 构建；CMP 1.8.2；Room 2.8.5 + KSP（替换 kapt）；sqlite-bundled；DataStore preferences-core；Coil 3；org.jetbrains.androidx lifecycle/navigation；JNA（仅 desktop）。
- **共享策略（用户 2026-10-08 裁决，维持）**：androidTarget 与 jvm("desktop") 之间建立 JVM 族中间共享源集（jvmSharedMain/jvmSharedTest），现有 java.time / OkHttp 代码零重写迁入；commonMain 仅放 expect 声明与纯 KMP 代码。保留 OkHttp 不换 Ktor、保留 java.time 不换 kotlinx-datetime（两个目标均为 JVM，未来若加 iOS 再重构）。
- **云端（2026-10-14 更新）**：同一 Supabase 项目与同一套 RLS/闸门；客户端只带 **publishable 公开键**，无任何派生盐或服务端口令；Edge Function 地址与表名/列名与 Android 端逐字一致（`result_raw` 数字态）。🔴 **初稿的「云盐注入 ARCO_CLOUD_SALT」作废——桌面端无需注入任何盐**。
- **Business**: 只服务 level_id=7027512957；UI/文案与 Android 端保持一致（中文）；应用闭源（GitHub 仓库仅承载更新清单与运维 workflow，不承载源码——移植不得改变该纪律）。

## Assumptions
- 桌面窗口默认尺寸 420×900（手机比例，保证现有布局直接可用），最小 360×640；宽窗口（≥840dp）自动使用现有 NavigationRail 逻辑（🔴 **该分支在 Android 上已因锁竖屏不可达，桌面端是它唯一的实际使用场景**，见 FR/AC-7）。
- 桌面端定时同步间隔与云档位解耦：桌面仅「窗口存活期间每 30 分钟尝试一次」，是否真正上云仍由用户档位决定；关闭窗口即停止。
- device_id 与 client_type 沿用安卓标识（服务端未做严格校验；若拒绝由错误码暴露）。
- 迁移现有测试到 `:shared` 的 JVM 测试源集（保留 JUnit4 API，最低迁移成本）；Room/DataStore 测试在 JVM 上以 sqlite-bundled + 临时目录运行。
- 强制更新（`force=true`）在桌面端同样生效（对话框不可关闭 + 打开下载链接）；不做自动下载安装（无更新框架）。
- Android 锁竖屏（R11）是 Android 端策略，**不影响桌面端**；桌面端不做方向概念。

## Acceptance Criteria

### AC-1: Android 端零回归
- **Type**: `rule`
- **Given**: 多模块改造完成
- **When**: 执行 `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease`
- **Then**: **356 用例**全绿；lint 0 error；release APK 签名产出（体积 4–6 MB 量级）
- **Pass Condition**: 三条命令全部成功，测试数与改造前一致（356）
- **Evidence**: Gradle 输出与测试结果 XML 统计

### AC-2: 桌面端测试套件全绿
- **Type**: `rule`
- **Given**: 现有测试随代码迁移到 :shared
- **When**: 执行桌面/JVM 测试任务
- **Then**: 全部用例通过，用例总数 ≥ 356（含 `HeatParserTest` 8 例、`DetailParserTest` 6 例等 2026-10-16 新增批次）
- **Pass Condition**: 0 failure，且测试总量不减少
- **Evidence**: JVM 测试 XML/控制台统计

### AC-3: 桌面端全量功能走查通过
- **Type**: `rule`
- **Given**: :desktop 可启动
- **When**: 在 Windows 窗口按清单逐项操作：扫码登录 → 自动/手动同步 → 时间窗口条（含昨天/赛季合并行）→ 总览 KPI + 总/场均 KDA → 趋势三图 → 节奏两卡 → 逐局记录（peek/展开 palette/选天/翻日/卡片/详情/同玩者）→ **段位页（含历届赛季）** → **赛季页** → 多账号切换 → 云频率四档（含「永不」⇒ 云入口消失 + 同玩者残留清除）→ **导出/导入** → 天分界 0/4 时切换重算 → 忽略完成对局开关 → 关于页 → 检查更新（普通 + `force` 强制）
- **Then**: 每一项行为与 Android 1.0.0 一致，无崩溃
- **Pass Condition**: 清单全部勾选，附关键界面截图
- **Evidence**: 走查记录与截图（亮/暗各一份）

### AC-4: DPAPI 凭据保护
- **Type**: `rule`
- **Given**: Windows 端完成一次登录
- **When**: 检查凭据落盘文件内容；并以另一 Windows 用户身份尝试读取解密
- **Then**: 文件内容为 DPAPI 密文（不可读、非明文 JSON）；另一 Windows 用户解密失败；当前用户重启应用可自动登录
- **Pass Condition**: 三项全部成立
- **Evidence**: 凭据文件十六进制/文本检查 + 跨用户解密验证 + 重启登录验证

### AC-5: 桌面端云端上云与恢复 E2E
- **Type**: `rule`
- **Given**: 桌面端已登录（Supabase 通道可用）
- **When**: 桌面端同步触发上云；随后清空本地数据（或新目录）执行云端恢复
- **Then**: 云端状态显示成功；恢复后局数与资料与云端一致；PostgREST 侧独立核对行数一致
- **Pass Condition**: 上云成功且恢复行数一致（以 `arco_matches` 实际行为准）
- **Evidence**: 应用内状态 + PostgREST 侧独立查询

### AC-6: 绿色分发包可用
- **Type**: `rule`
- **Given**: 执行桌面打包任务
- **When**: 解压产出 ZIP 到无 JRE 的干净 Windows 环境并双击启动
- **Then**: 应用正常启动；ZIP ≤ 80 MB
- **Pass Condition**: 干净环境（或虚拟机）启动成功
- **Evidence**: ZIP 产物大小 + 干净环境启动截图

### AC-7: 桌面 UI 适配质量
- **Type**: `rubric`
- **Dimension**: 窗口缩放/密度适配、**NavigationRail 切换（桌面端专属分支）**、BottomSheet 行为、亮/暗主题、字体与鼠标交互的自然度
- **Scale**: 1-5
- **Anchors**: 1 = 布局错乱/组件不可用；3 = 功能完整但缩放或宽窗口表现生硬；5 = 任意窗口尺寸与亮/暗主题下均自然，鼠标交互符合桌面习惯
- **Pass Threshold**: >= 4
- **Evidence**: 多尺寸/亮暗截图与人工评估

### AC-8: 多平台架构健康度
- **Type**: `rubric`
- **Dimension**: jvmShared 共享源集的代码共享比例、expect/actual 边界最小且清晰、平台类型不泄漏进共享层、构建脚本可维护
- **Scale**: 1-5
- **Anchors**: 1 = 两端大量拷贝/边界混乱；3 = 可工作但 android/desktop actual 面过大；5 = 共享层零 `android.*` import、平台边界收敛于少数接口
- **Pass Threshold**: >= 4
- **Evidence**: 模块结构、expect/actual 清单、代码评审

### AC-9: 隐藏功能确认不含于 Windows 版（2026-10-16 用户裁决后改写，🔴 硬约束）
- **Type**: `rule`
- **Given**: 多模块改造完成，用户已裁决「暂不移植已被隐藏的功能」
- **When**: 对 `:shared` 与 `:desktop` 做符号扫描，并检查 `:app` 保留情况
- **Then**: ① `:shared` / `:desktop` 中 grep `data.heat`、`data.detail`、`ui.screens.detail`、`MyHeatCard`、`DetailEntryRow`、`ROUTE_DETAIL`、`StageDetailScreen` **全部为 0**；
  ② `:app`（androidMain）中上述文件**仍然存在**（12 个文件，见 §「隐藏功能与本版发布范围」清单）；
  ③ Windows 端 UI 无「奇域详情」入口、无「奇域热度」卡片（截图确认）；
  ④ `.github/workflows/` 三个 workflow 仍在（heat-sample.yml 属云侧资产，与桌面端解耦）。
- **Pass Condition**: 四条全部成立
- **Evidence**: grep 清单 + 桌面端截图 + `ls :app` 文件清单

## Open Questions
- [ ] 桌面端是否需要文件菜单（文件→添加账号/退出、帮助→检查更新/关于）？默认：不做，保持与手机端一致的纯界面；如用户要求再补。
- [ ] 桌面端定时同步 30 分钟间隔是否合适（与云档位 3/7/20 天解耦）？
- [ ] 干净环境验证用哪台机器/虚拟机（当前另一台 Redmi Note 7 是安卓设备，与本项无关；可能需要用户提供 Windows 虚拟机或由用户自测 ZIP）。
- [ ] 导出/导入在桌面端用哪种文件对话框（AWT FileDialog 原生但样式旧 / Swing JFileChooser / 自绘 Compose 对话框）？倾向 AWT FileDialog（零依赖）。
- [ ] 桌面端是否复用「开机自启」概念（Windows 启动项/计划任务）？当前 Non-Goals 定为不做。
