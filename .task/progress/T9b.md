# T9b 探针：P1 设置/窗口枚举 + 设计 §2 对话框提前

状态：✅ 完成（代码落库，未跑构建/单测 —— 交由主代理串行验证）

## 改前闸门
- `git status --short`：仅 T9.md / 任务清单-main.md 修改 + .agent_work、.qoder、.task/dispatch、T9b.md、设计文档等条目，均不碰本阶段归属文件 ⇒ 判定无外溢，开工。
- 全程未执行任何 gradlew / 构建命令（按派单禁令）。

## 完成项
1. **新建** `data/settings/SettingsPreferences.kt`：DataStore `arco_settings.preferences_pb`，`dayBoundaryHour: Flow<Int>`（缺省回落）+ `setDayBoundaryHour`；顶层 `DEFAULT_BOUNDARY_HOUR = 4`（D12）。
2. **改** `data/window/WindowPreferences.kt`：
   - `WindowPreset` 收敛为 `TODAY, YESTERDAY, LAST_7, LAST_30, ALL, SEASON`；`isSeasonPreset = this == SEASON`；`WindowSelection` 去 customFrom/customTo。
   - 新增纯函数 `mapPresetOrNull`：旧名 CUSTOM / SEASON_WHOLE / SEASON_PLAY 及脏串 ⇒ null（走默认三规则，不做键值映射）；explicitSelection 改用它。
   - Keys 删 CUSTOM_FROM/CUSTOM_TO（历史残键留在 pb 文件里无害）；SEASON_KEY 仅赛季选择写、否则 remove。
   - `resolveWindow / effectiveSelection / seasonCoversToday` 增 `boundaryHour`；今天/昨天/近 N 天锚定游戏天，ALL 下界 = `gameDay(earliest)`，SEASON 走 `windowOfEndpoints(wholeStart, wholeEnd)`，缺端点降级近 30 天；删私有 endpointWindow / epochToLocalDate / last30(today) 旧形。
   - SeasonShape 保留 playStart/playEnd（不改映射层）。
3. **改** `HomeViewModel`：注入 `settings.dayBoundaryHour`，windowFlow 四参 combine；`today(boundaryHour) = gameDay(clock…)`；初始 state 窗口按 `DEFAULT_BOUNDARY_HOUR` 解析；`buildState` 里 buildTrendBuckets 的 today 用 `plan.window.boundaryHour` 取（函数本体未动）。requestedCount / loadMore / currentHour 原样保留。
4. **改** `HomeScreen`（仅窗口对话框相关）：删 `customPickerOpen` / `CustomRangeDialog` / `onRequestCustom` / `toUtcDayMillis` / `utcDayMillisToDate`（仅该对话框使用，一并删；`MILLIS_PER_DAY` 仍被 staleDays 用，保留）；固定区顺序 今天/昨天/近7/近30/全部且 onClick 去 when；赛季区每赛季一行 + `SheetRow(label, subtitle, selected, onClick)` 副文本 = `gameDay(whole端点, boundaryHour)` 区间；尾标改 `Icons.Outlined.Check`，「当前」文字移除（`account_current` 键保留，MyScreen 仍在用）。删 seasonOptionLabel* 与相关 import，新增 Check / gameDay import。
5. **strings.xml**：新增 `home_preset_yesterday`（紧邻 today）；删 `home_preset_custom` / `home_season_option_whole` / `home_season_option_play`（全工程 grep 无引用后删）；122 条 XML 解析通过、无重名。
6. **新建** `test/data/window/WindowResolveTest.kt`（纯 JVM + JUnit4，today=2026-03-02，epoch 全部经 `ArcoConstants.ZONE` 换算）：7 个用例覆盖新旧枚举、b=0/4 端点、ALL 下界、SEASON 端点与降级、默认三规则、游戏天覆盖判定。

## commit
- `daec289` 设置层（SettingsPreferences）
- `5d35810` 枚举重构 + §2 对话框 + HomeViewModel + strings（枚举改动波及 UI，合成一个可编译单元）
- `b7633d0` WindowResolveTest

## 遗留项 / 连带登记（P3、P7、P8）
- **P3**：`HomeContract.addBucket` 仍 `TimeWindow(start, end)` 无 boundary ⇒ 趋势桶端点回到 0 点口径；`buildTrendBuckets` 本体与桶锚点透传 boundaryHour 待 P3（本阶段按派单未动）。summarize 已随 `plan.window.boundaryHour` 生效（activeDays 走 gameDay）。
- **P7**：MyScreen「天的分界」`SingleChoiceSegmentedButtonRow（0时/4时）` 接 `SettingsPreferences.setDayBoundaryHour` 尚未做（D8）。
- **P8**：`home_window_confirm` 随 CustomRangeDialog 下线成为孤儿键（本阶段按「其余 key 一律不动」保留），资源清点时裁决。
- **真机**：DataStore 读写无 JVM 单测（工程无 Robolectric），P7/P8 验证「切 0/4 → 杀进程重启 → 保持」；§2 对话框亮/暗截图归 P3。
- **派单勘误**：§六第 7 条写「wholeStart=今天 02:00 ⇒ 断言 today 不被覆盖」——起端游戏天为昨天时 `from ≤ today`，实际仍覆盖；测试按止端（wholeEnd=今天 02:00 ⇒ 不覆盖 / 05:00 ⇒ 覆盖）实现该判别，并补「明天 03:00 起端」在 b=4 覆盖、b=0 不覆盖的对称用例。
- **未验证**：编译与单测均未执行（禁止 gradlew）；请主代理串行跑 `gradlew :app:testDebugUnitTest` 复核。
