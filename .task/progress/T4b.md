# T4b 探针 · M4 赛季管理页 + 窗口条赛季预设

- 状态：🔄 doing（2026-10-08 派发）
- 派单：`.task/dispatch/T4b.txt`
- 前置：T4a 数据层已完成并独立复算（37 单测，epoch 逐字命中基准）
- 独占：ui/screens/season/**(新)、ArcoNavHost、MyScreen、WindowPreferences、Home*、strings.xml

## 步骤
- [x] Step1 WindowPreferences 赛季预设 + explicitSelection + resolveWindow 赛季分支（保旧签名）
  - `WindowPreset` 末尾加 SEASON_WHOLE/SEASON_PLAY；`WindowSelection.seasonKey`；`isSeasonPreset` 扩展。
  - `SeasonShape`（window 包内数据类，纯函数不吃 Room 实体）。
  - `explicitSelection: Flow<WindowSelection?>`：无 PRESET 键→null（区分「从没选过」与「选了 LAST_30」）；
    `selection` 保留 = explicit ?: DEFAULT（旧调用口径不变）。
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
- [ ] Step4 ArcoNavHost 二级路由 + 顶栏返回 + 二级页隐藏底栏（与 MyScreen 分区③ 同一 commit，否则 MyScreen 新必填参数会断编译）
- [ ] Step5 MyScreen 分区③赛季行
- [ ] done（构建 + 37 测试仍全绿）

## 收工摘要
（待填）
