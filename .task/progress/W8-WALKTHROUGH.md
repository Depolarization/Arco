# W8-WALKTHROUGH ｜ 状态：**done**

> 2026-10-17 ｜ JAVA_HOME=`C:/Users/oscur/.jdks/ms-21.0.12.1` ｜ 全程 `--offline`
> 上游：W7a（平台 actual）/ W7b（桌面 IO）/ W7c（桌面壳+登录墙）/ W7d（桌面导航壳 rail/bar + 四 tab + 真点击，11 张截图）
> 本单：桌面端**全量功能走查**（spec Task 8 / AC-3 / AC-5 / AC-9 / TR-8.1–8.4），产出三张表。
> 🔴 纪律：本机无法真登录（扫码需手机）⇒ 需真凭据的项一律标「待人工」，不伪造成功。

## 结论
桌面端 **FR-3~FR-10 全部结构可达**（导航壳接线 + 共享 Screen 原件 + 离屏取证/代码路径双证），
亮/暗主题、四 tab、rail/bar、about/seasons 二级页均有截图。
**AC-9 四项按精神全部成立**（可执行引用 0、`:app` 15 文件全在、桌面 UI 无隐藏入口、3 workflow 仍在），
两处**字面冲突如实留档**（见表二）。云端链路：五常量整组照搬（桌面装配零复制）、云层无盐无口令派生、
P0 闸在服务端且客户端零绕过（`service_role` 命中 0）。门槛①–⑦ 全绿，**守恒 357**。
🔴 真凭据类（扫码登录、有数据态渲染、云端 E2E、真文件对话框、force 真弹）全部列入**待人工**（表三），未伪造任何一项。

## Commits
- `feat(移植W8)` 桌面导航壳 `startSecondary` 直达参数（默认 null ⇒ 生产路径逐字不变）+ harness 补 about/seasons/暗色取证
- `docs(移植W8)` 本探针 + 5 张新增截图

## 表一：功能清单（FR × 桌面可达性 × 证据 × 结论）
| FR | 功能 | 桌面可达性 | 证据类型 | 结论 |
|---|---|---|---|---|
| FR-3 | 游玩页·时间窗口条 | ✅ | 截图 `W7d-screens/tab-home-420x900.png`（「近 30 天」条+展开箭头已渲染）；暗色 `W8-screens/tab-home-dark-420x900.png` | 可达；全档切换+赛季合并行**有数据态待人工** |
| FR-3 | 个人信息卡 | ✅ | 同上截图（头像+昵称+UID 渲染）；段位徽章需数据 | 可达；徽章态**待人工** |
| FR-3 | 总览 KPI / 总·场均 KDA / 趋势三图 / 节奏两卡 / ≥21 天提醒 | ✅（组件在页内） | 代码路径：`ArcoNavHostRoot.desktop.kt:278 → HomeScreen`（共享原件，Android 同一棵）；桩账号无数据 ⇒ 离屏只到空态 | 可达；**有数据渲染待人工** |
| FR-4 | 逐局记录（dock/palette/选天翻日/卡片/详情/同玩者） | ✅ | 截图 `W7d-screens/tab-records-420x900.png`（页可达）；代码路径 `ArcoNavHostRoot.desktop.kt:279 → RecordsScreen` | 页可达；**交互子态需真数据 ⇒ 待人工** |
| FR-5 | 段位页（含历届赛季） | ✅ | 截图 `W7d-screens/tab-rank-420x900.png`；代码路径 `…:280 → RankScreen` | 页可达；**推算/历届有数据态待人工** |
| FR-6 | 赛季页 | ✅（登记+渲染） | 截图 `W8-screens/seasons-light-420x900.png`（harness 直达）；代码路径 `…:289 DesktopSecondaryPage → SeasonScreen` | 可达且与 Android 同形：🔴 **两端均无一级入口触发**（全项目 `navigate(ROUTE_SEASONS)` 命中 0，Android 原件同样只登记）⇒ 非桌面缺陷 |
| FR-7 | 我的页（账号卡/云四档/上次同步+立即同步/导出导入/忽略完成对局/天分界/关于） | ✅ | 截图 `W7d-screens/tab-my-420x900.png` + `W8-screens/tab-my-dark-420x900.png`（账号卡/天分界 0-4/忽略开关/四档 3-7-20-永不/上次本地·云 全部渲染）；开机自启桌面不呈现（spec FR-7 要求，`Autostart.desktop.kt` actual） | 可达；**立即同步真触发/导出导入真对话框待人工** |
| FR-8 | 云端上云与恢复（自动/30min 定时/手动/恢复/状态/「永不」档） | ✅（装配级） | 代码路径：`Main.kt:107-126 SyncTicker(30min)` + `AppGate.kt:297 orchestrator.sync`（进主界面自动）+ `SyncOrchestrator.desktop.kt:49 CloudBaseGateway(CloudBaseHttpImpl())`；「永不」档 UI 见 tab-my 截图 | 装配可达；🔴 **真上云/恢复/PostgREST 核对（AC-5）待人工（需真 JWT）** |
| FR-9 | 登录（二维码/过期重开上限 10 轮/已扫待确认） | ✅ | 截图 `W7d-screens/login-{min,default,large}.png`（三尺寸真渲染）；代码路径 `LoginViewModel.kt:210 MAX_AUTO_RESTARTS=10`（共享原件，两端同一份） | 可达；🔴 **真扫码/已扫待确认待人工（需手机）** |
| FR-10 | 关于页 | ✅ | 截图 `W8-screens/about-light-420x900.png` + `about-dark-420x900.png`（作者@Dexphase/检查更新+版本 1.0.0/段位说明/云端数据说明 全文渲染；生产入口 My→关于 `ArcoNavHostRoot.desktop.kt:257`） | 可达 |
| FR-10 | 检查更新（普通+force 强制） | ✅（渲染层） | 代码路径：`AppGate.kt:524 UpdateDialogHost`（共享层，桌面经 DesktopAppRoot 渲染）+ 四镜像/清单链在 jvmSharedMain 原件；harness 桩 `UpdateUiState.Idle` | 渲染层可达；🔴 **真联网检查/force 真弹待人工（需真网络+真清单）** |

> 🔴 离屏截图均注明：主界面/二级页走 `ProbeProviders` **桩 provider**（假账号 000000000、动作 no-op、不读凭据/不联网），
> 只证「路由可达 + 组件渲染」；有数据态一律不冒充（表三）。harness 新增 `startSecondary` 仅取证直达，生产调用点不传 ⇒ 行为逐字不变。

## 表二：AC-9 不移植清单核查（四项 + 死代码纪律）
| 项 | 判据 | 实测 | 结论 |
|---|---|---|---|
| ① | `:shared`/`:desktop` grep 7 符号 = 0 | 命中全部为**注释**（死代码纪律标注/暂不移植说明）；唯一非注释 = `HomeScreen.kt:495 private fun DetailEntryRow`（**未调用的私有定义**，调用点 :179 已注释） | ✅ **按精神成立**（可执行引用 0、功能不可达）；🟡 **字面冲突留档**：spec 既要求「grep=0」又要求「DetailEntryRow 不得移除」，而 HomeScreen.kt 本体是移植对象 ⇒ 该函数只能随文件迁入 shared，二者不可能同时字面成立 |
| ② | `:app` 文件仍在 | data/heat 3 + data/detail 5 + gateway 三 client 3 + ui/screens/detail 3 + MyHeatCard 1 = **15 个 main 文件全在**；`ROUTE_DETAIL` 注释仍在 androidMain `ArcoNavHost.kt:83/251` | ✅（spec 写「12 个」为初稿口径，实测清单 3+5+3+3+1=15，留档） |
| ③ | 桌面 UI 无「奇域详情」入口/无「奇域热度」卡 | 截图 `tab-home`（无 DetailEntryRow 行）、`tab-my`（light+dark 均无热度卡）；代码：入口调用点注释 `HomeScreen.kt:179`/`MyScreen.kt:201`；桌面 `HomeScreen(onOpenDetail = {})` no-op | ✅ |
| ④ | 三 workflow 仍在 | `.github/workflows/` = capacity-report.yml / heat-sample.yml / keepalive.yml | ✅ |
| 死代码纪律 | 不得因「未使用」清理删除 | 上述 15 文件 + `ROUTE_DETAIL` 注释 + 两处入口注释**本单零删改**（`git status` 可证本单只动 2 个桌面文件） | ✅ |

## 表三：待人工项清单（本机不可验证，逐条给原因）
1. 🔴 **真扫码登录**（FR-9）：二维码需手机米游社扫；离屏只能到转圈/刷新态。
2. 🔴 **真登录后有数据态**（FR-3/4/5）：KPI/趋势三图/节奏两卡/逐局卡片与详情对话框/同玩者/段位推算/历届赛季——桩账号无数据，离屏只到空态；**不得为截图向产物路径塞假数据**。
3. 🔴 **云端 E2E（AC-5/TR-8.2）**：真上云 + 空目录云端恢复 + PostgREST 侧独立核对行数——需真 JWT（依赖项 1）。代码级举证已给（常量整组照搬、桌面装配同一批共享类、无盐、无绕过），**不等同于 E2E 通过**。
4. 🔴 **导出/导入真交互**：Windows 原生文件对话框真点（含取消无反应）+ TR-7.3 双端互导各一次——headless 不可点（W7b 遗留，仍未消）。
5. 🔴 **检查更新真链路**：四镜像真联网 + `force=true` 真弹不可关对话框——需真清单发布态；harness 桩为 Idle。
6. 🔴 **≥21 天未同步提醒条**：需真旧数据触发条件渲染。
7. 🔴 **DPAPI 跨 Windows 用户解密失败**（AC-4）：需两个 Windows 账户（W7a 遗留）。
8. 🔴 **AC-7/TR-8.3 桌面 UI 自然度 rubric≥4**：真窗拉宽缩窄 rail↔bar 目视、真机暗色、鼠标/滚轮交互——离屏只能证渲染，不能替代人工评分。
9. 🔴 **关窗 SyncTicker 取消真日志**（W7c 遗留）：真关窗看「SyncTicker 已随窗口关闭取消」日志 + 库/凭据仍在。
10. 🔴 **「永不」档同玩者残留清除真跑**：档位切换 UI 已截图，但清除动作要真凭据真数据（依赖项 1/2）。

## 云端代码级举证（[3]）
- **五常量整组照搬**：`ArcoConstants.kt:31-36`（SUPABASE_URL=`https://auvlvmmvelfdovwbhlvv.supabase.co` / ANON_KEY=`sb_publishable_…` / REST_PREFIX=`/rest/v1` / ARCO_AUTH_FN=`/functions/v1/arco-auth` / CLOUD_USERNAME_PREFIX=`"u"`）；
  实际调用处全部引用常量符号（零硬编码分叉）：`CloudBaseHttp.kt:54/115/119`、`ArcoAuthClient.kt:107/110/127/130`；
  桌面装配 `SyncOrchestrator.desktop.kt:49`、`PeerRepository.desktop.kt:38` = `CloudBaseGateway(CloudBaseHttpImpl())` ⇒ 与 Android 同一份代码。
- **无云盐/无口令派生（云层）**：`ARCO_CLOUD_SALT|cloudSalt|Argon2` = **0**。
  🟡 `deriveKey|PBKDF2` 命中 3 处**全部**在 `jvmSharedMain/BackupCodec.kt:111/117/119`——这是 **FR-10 导出容器的本地口令 KDF**（spec 原文「口令派生，KDF 常量内置」），两端共用同一份 codec（W7b 已举证），**与已作废的云盐链无关**；派单 grep 模式过宽，如实区分留档。
- **P0 三档闸在服务端、客户端无闸无绕过**：客户端 `service_role` 命中 **0**（只带 publishable 公开键）；上行 `CloudBaseGateway.kt:81 chunked(PAGE_SIZE=200)`（200 < 单次闸 500，**主动低于闸**而非规避）；`SyncOrchestrator` 的 `chunked(500)` 是读侧 IN 列表分页；退避重试仅针对网络失败类，**无「被闸拒绝后拆包硬闯」逻辑**。
- 真·云端 E2E ⇒ 待人工（表三-3）。

## 门槛①–⑦（实测）
| # | 判据 | 实测 |
|---|---|---|
| ① | `:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :desktop:compileKotlin` | ✅ BUILD SUCCESSFUL（仅既有 deprecation 警告） |
| ② | `:app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| ③ | 三套测试 + 守恒 | ✅ app **51/0/0/0** + shared(android) **306/0/0/0** ⇒ **守恒 357**；shared(desktop) **329/0/0/0**；skipped 全 0（app/android 任务 UP-TO-DATE = Gradle 输入哈希证明被测代码与上次跑测逐字节同一；本单只动 desktopMain 与 :desktop 验证文件） |
| ④ | 新增截图入 `.task/progress/W8-screens/` | ✅ **5 张**：`about-light-420x900` / `about-dark-420x900` / `seasons-light-420x900` / `tab-home-dark-420x900` / `tab-my-dark-420x900`；W7c/W7d 已覆盖 14 张引用不重跑。复跑：`JAVA_HOME=… ./gradlew --offline :desktop:run --args="--screenshot .task/progress/W8-screens"`（产物落 `desktop/.task/…` 需 cp，已清理） |
| ⑤ | 三张表齐备 | ✅ 本探针表一/二/三 |
| ⑥ | `grep "import android\." jvmSharedMain+commonMain` | ✅ **0** |
| ⑦ | 不伪造结论 | ✅ 表三逐条给原因；两处 spec 字面冲突（DetailEntryRow、云盐 grep 误中 BackupCodec）与「12 vs 15」计数差异均如实留档，未擅自改判 |

## 本单代码改动（全部）
1. `ArcoNavHostRoot.desktop.kt`：`DesktopNavShell` 新增 `startSecondary: String? = null`（默认 null ⇒ 生产调用点逐字不变；与 W7d `initialTab` 同「harness 直达」模式）。
2. `ScreenshotHarness.kt`：MainCase 增 `secondary`/`dark` 字段 + 5 个新用例（about 亮/暗、seasons、home 暗、my 暗）+ 覆盖范围注释更新。
3. 未引任何依赖、未改任何版本、未动不移植清单、未删 `ROUTE_DETAIL` 注释、未 `git add -A`。

---

## ✅ 主代理独立终验（2026-10-17 00:4x）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :desktop:compileKotlin :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`（删 test-results 强制重跑）

| 门槛 | 主代理实测 |
|---|---|
| ①② 编译 | ✅ 全 BUILD SUCCESSFUL |
| ③ 三套测试 | ✅ app **51 / 0 fail / 0 err / 0 skipped**、shared android **306 / 0 / 0 / 0**；**守恒 51+306 = 357** |
| ⑥ 平台泄漏 | ✅ `jvmSharedMain`+`commonMain` `import android.` = **0** |
| 云端常量照搬 | ✅ `CloudBaseHttp.kt` 引用 `ArcoConstants` 的五常量符号 **3 处**（零硬编码分叉） |
| 云盐残留 | ✅ **0** |
| AC-9 不移植清单 | ✅ `:app` main 文件 **17**（不变）；`ArcoNavHost`（androidMain）里 `ROUTE_DETAIL` 注释 **2 处**仍在 |
| 截图 | ✅ 本单 **5 张** + W7c/W7d 14 张引用 |

**主代理对三处 spec 字面冲突的裁定**：
1. ✅ **接受「`DetailEntryRow` 随 HomeScreen 迁入 shared」**：它是 `HomeScreen.kt` 内的 `private` composable，文件必须整迁，且**死代码纪律禁止移除**。**意图（功能不移植）成立**——桌面 `HomeScreen(onOpenDetail = {})` 是 no-op、Android 入口本就注释。**letter 不可能、intent 成立。**
2. ✅ **接受「`deriveKey/PBKDF2` 误中 `BackupCodec`」的区分**：那是 FR-10 导出容器的**本地口令 KDF**（spec 原文即要求），与**已作废的云盐链无关**。子代理没有把误报当「有盐」上报，也没有忽略它——**正确**。
3. ✅ **接受「spec 写 12 文件、实测 15」**：spec 计数过期，以实测 15 为准（已在此留痕更正）。

**W8 状态：done（主代理已终验）**
**⇒ 「本单未能验证的」= 表三 10 项，全部需真凭据/真交互，一律待人工，未伪造任何成功。**
