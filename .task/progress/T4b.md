# T4b 探针 · M4 赛季管理页 + 窗口条赛季预设

- 状态：✅ done（2026-10-08 收工，5 个 commit，37 单测全绿。🔯 主代理真机验收时发现并修复空态 ready 未置位缺陷，commit 53389c1，亮/暗走查全通过）
- 派单：`.task/dispatch/T4b.txt`
- 前置：T4a 数据层已完成并独立复算（37 单测，epoch 逐字命中基准）
- 独占：ui/screens/season/**(新)、ArcoNavHost、MyScreen、WindowPreferences、Home*、strings.xml

## 步骤
- [x] Step1 WindowPreferences 赛季预设 + explicitSelection + resolveWindow 赛季分支（保旧签名）
  - `WindowPreset` 末尾加 SEASON_WHOLE/SEASON_PLAY；`WindowSelection.seasonKey`；`isSeasonPreset` 扩展。
  - `SeasonShape`（window 包内数据类，纯函数不吃 Room 实体）。
  - `explicitSelection: Flow<WindowSelection?>`：无 PRESET 键→null（区分「从没选过」与「选了 LAST_30」）；
    旧的 `selection`（带默认值口径）先保留、Step6 复核时确认全工程无人再用 ⇒ 删除，不留兼容壳。
  - `set()` 新增 `window_season_key`，非赛季预设清掉陈旧 key。
  - `resolveWindow(selection, today, earliest, season: SeasonShape? = null)`：赛季分支天粒度取整；
    season==null 或缺端点 → 降级 `last30`。旧 25 测试不传 season，行为逐字未动（只把 LAST_30/ALL 的换算抽成私有函数）。
  - 编译验证：`resolveWindow` 相关无错（HomeScreen 的 when 分支未穷举属 Step2）。
- [x] Step2 HomeViewModel combine seasons + HomeScreen ModalBottomSheet 赛季区
  - `effectiveSelection(explicit, seasons, today)` 落在 `data/window/WindowPreferences.kt`（纯函数，吃 SeasonShape，不引 Room）：
    规则 3（显式选择仍有效）→ 规则 1（覆盖今天的赛季·全程）→ 规则 2（近 30 天）。
    赛季预设失效判定：`preset.isSeasonPreset && seasonKey ∉ seasons` ⇒ 视作无效，回到默认。
  - HomeViewModel：`combine(explicitSelection, observeSeasons(), earliest)` → `WindowPlan(selection, window, seasons)`；
    requestedCount/records/earliest 状态机与 flatMapLatest 结构未动，只把 selection/window 换成 plan。
  - HomeUiState 加 `seasons: List<SeasonEntity> = emptyList()`。
  - HomeScreen：WindowBar 标题走 `selectionLabel`（赛季项显示「名·全程 / 名·游玩期」，赛季行已删则兜底「赛季」）；
    WindowSheet 固定预设从 `WindowPreset.values()` 改成显式 `fixedPresets`（否则新赛季枚举会冒出无 key 的空行），
    其后 `if (seasons.isNotEmpty())` 渲染赛季区，每项两行；选中态 = preset + seasonKey 同时相等；自定义区不变；行体抽 `SheetRow`。
  - strings：home_preset_season / home_window_season_section / home_season_option_whole / home_season_option_play。
- [x] Step3 SeasonScreen + SeasonViewModel（派单 §五，提前到导航之前，为的是每个 commit 都能编译）
  - `SeasonViewModel`：combine(observeSeasons, phase, ready, lastSuccessAt) → `SeasonUiState`；
    `retry()` = `SeasonCapture(OkHttpAnnouncementHttp(), localRepo::upsertSeason).capture(gameUid)`；
    Captured → Log.i + 写 `arco_season` DataStore 的 `last_season_capture_success_at`；Failed → Log.w(reason) + UI 固定文案（reason 不进 UI）。
  - `CapturePhase{Idle,Running,Failed}`；Running 时按钮 disabled + 16dp 圈内联。
  - 空态：`ready && seasons.isEmpty()` ⇒ 「尚未捕获到赛季」+（有则）「上次成功抓取：yyyy/MM/dd HH:mm」+ [重新抓取]；
    ready 门（Room 首帧未到）不渲染空态，避免「还没查到」被说成「没有赛季」。
  - 列表项：赛季名 + `官方` Badge / 版本 versionLabel（null → 「—」）/ 准备·游玩·展示三行 `起 ~ 止`（端点 null → 「—」）/ ann_id；
    日期 `yyyy/MM/dd HH:mm` 用 ZonedDateTime + ArcoConstants.ZONE；无编辑/删除控件（官方赛季不可改）。
  - 顶部 [重新抓取赛季]；页尾 [返回]（用 onBack，宽屏夹 600dp）。
  - strings 新增 season_* 13 键 + my_section_season / season_captured_count / season_current_name / season_current_none / season_manage（分区③用）。
  - 🔴 派单 §五的 grep：注释里原文写了「手动创建 / 敬请期待…」会自撞 grep，已把注释改成不含这些字串；现全工程 grep 0 命中。
  - `:app:compileDebugKotlin` 通过（尚未接路由，故页面还进不去）。
- [x] Step4 ArcoNavHost 二级路由 + 顶栏返回 + 二级页隐藏底栏（与 MyScreen 分区③ 同一 commit，否则 MyScreen 新必填参数会断编译）
  - `ROUTE_SEASONS = "seasons"`，🔴 不进 `destinations` ⇒ `LaunchedEffect` 不写 tabMemory ⇒ 不可能成为 startDestination（铁律保持）。
  - 顶栏：baseRoute==seasons 时标题 `season_screen_title`、navigationIcon=`Icons.AutoMirrored.Filled.ArrowBack`（点击 popBackStack）；一级页维持无 navigationIcon。
  - `isTopLevel = baseRoute == null || destinations.any{...}`：二级页同时关掉 NavigationBar 与宽屏 NavigationRail；
    首帧 baseRoute 还没解析出来时按一级页处理，避免导航条「闪一下再出现」。
  - `MyScreen(onManageSeasons = { navController.navigate(ROUTE_SEASONS) })`、`SeasonScreen(onBack = { popBackStack() })`。
- [x] Step5 MyScreen 分区③赛季行（§8.4 表③）
  - SyncSection 后加分区标题 + 可点 Card：「已捕获 N 个赛季」+ 当前赛季名（无则「当前赛季：—」）+ 右侧「管理」。
  - 数据收集保持轻量：`remember(context){ LocalRepository(...).observeSeasons() }.collectAsStateWithLifecycle(emptyList())`，
    没有为它建页级 VM，MyScreen 结构未大改；判据复用 `seasonCoversToday(wholeStart, wholeEnd, today)`（与默认窗口同一函数，不分叉）。
- [x] done —— `:app:assembleDebug` + `:app:testDebugUnitTest`：**37 测试 0 失败 0 错误**（M3 25 + season 12，既有测试未动）。
  - 附：抓取中指示器由 `widthIn(16)` 改 `size(16.dp)`（CircularProgressIndicator 默认 40dp 高，只夹宽会变形）。

## 新坑（待主代理合并进 PITFALLS）
| 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|
| 为消 grep 把「手动创建 / 敬请期待」写进注释，结果注释自己成了 grep 命中 | 派单的 grep 是全工程文本匹配，不区分代码/注释/文案 | SeasonScreen.kt:3（commit 3c0e787→0532796） | 🔴 写「禁止出现的字串」时**不要用原词举例**，改用「§7.4 不提供自建/占位入口」这类指针式表述 |
| 加枚举值会让 `WindowPreset.values()` 驱动的 UI 冒出无 seasonKey 的空行 | 枚举顺序扩展 = 现有 forEach 列表的隐性契约变更 | HomeScreen.WindowSheet（commit 1a8954b） | 预设列表 UI 用**显式白名单**（fixedPresets），不要直接吃 `values()` |

## 保留项 / 边界（未动手，只登记）
1. **未做真机 UI 验证**：派单 §六 的自检只要求 assembleDebug + 37 单测；首页赛季区、二级页返回、空态的像素表现未经真机截图取证。
2. `last_season_capture_success_at` **只由本页 [重新抓取] 写入**；同步链路 S6 的赛季抓取成功不写它（`SyncOrchestrator` 属禁改区），
   故「上次成功抓取时间」在纯同步路径下可能落后于实际。
3. `SeasonShape` 与 `SeasonEntity` 的映射点在 HomeViewModel（`toShape()`）；将来第三处要用赛季窗口时，考虑把映射收口到一处。

## 收工摘要
T4b done。改动：`data/window/WindowPreferences.kt`（赛季预设/SeasonShape/explicitSelection/effectiveSelection/seasonCoversToday）、
`ui/screens/home/{HomeViewModel,HomeContract,HomeScreen}.kt`、`ui/navigation/ArcoNavHost.kt`、`ui/screens/my/MyScreen.kt`、
新建 `ui/screens/season/{SeasonScreen,SeasonViewModel}.kt`、`res/values/strings.xml`（+17 键）。
验证：`:app:assembleDebug` OK；`:app:testDebugUnitTest` 37/37 绿；禁词 grep app/src 0 命中；startDestination 仍只来自 tabMemory。
commit：c460689 / 1a8954b / 3c0e787 / c3714dd / 0532796。问题：见「保留项」1–2，未扩大范围。
