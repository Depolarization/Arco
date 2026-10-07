# T3c 探针 · M3 首页四分区 + 窗口条 + HomeViewModel

- 状态：🔄 doing（2026-10-08 派发）
- 派单：`.task/dispatch/T3c.txt`
- 前置：T3a/T3b 已收工复算（25 单测全绿）
- 独占：`ui/screens/home/**`、`data/window/WindowPreferences.kt`、MatchDao/LocalRepository(加方法)、strings.xml(加键)

## 步骤
- [x] Step1 DAO + Repository 窗口 Flow；WindowPreferences —— `MatchDao.observeWindow/observeEarliest`（Room 编译期校验通过）、`LocalRepository.observeMatchesWindow/observeEarliest`（Flow 直委托，无 withContext）；新建 `data/window/WindowPreferences.kt`：`WindowPreset{TODAY,LAST_7,LAST_30,ALL,CUSTOM}` + `WindowSelection` + `selection: Flow` / `suspend set`，DataStore 文件名 `arco_window.preferences_pb`，默认 LAST_30；纯函数 `resolveWindow(sel, today, earliest)` 负责「全部」下界=最早记录日、CUSTOM 端点缺失/反序就地纠正。构建 `:app:assembleDebug` 绿
- [x] Step2 HomeContract + HomeViewModel —— `HomeContract.kt`：`HomeUiState` / `TrendBucket` / `granularityFor`（≤60天/≤365天/月，§8.0.4）/ `buildTrendBuckets`（周桶首日早于窗口首日时左界裁剪）/ `groupByDay`（Asia/Shanghai 自然日）/ 格式化纯函数（胜率 1 位小数、净胜带 +/-、场均 x.x/x.x/x.x、KDA 2 位、占比按 N、`prettyRawKv` 解析失败原样回显）。`HomeViewModel`：`combine(selection, earliest) → flatMapLatest(observeMatchesWindow)`，实体→`Match`→`summarize`，`visibleCount` 初 20 每次 +20 且按窗口记录数夹紧，`hasAnyLocalRecord = earliest != null`，`currentHour/today` 走可注入 `Clock`（Asia/Shanghai）。不碰网络/Orchestrator/AuthManager，factory(app, gameUid) 照 LoginViewModel 写法
- [x] Step3 HomeScreen 窗口条 + 四分区 —— 单条 LazyColumn：窗口条（Card：⌖ 预设名 + `yyyy/MM/dd - yyyy/MM/dd` + ▾）→ `ModalBottomSheet` 五预设（无赛季项，选中即 set 并关闭）+ CUSTOM 走 `rememberDateRangePickerState`/`DatePickerDialog`；A 6 块 KpiTile 2列 + 分隔线 + `SegmentedBar` + 图例（标签+计数+百分比，未知单列）+ W-22/W-23/W-21 三条口径脚注；B `SingleChoiceSegmentedButtonRow` 三场（BarChart / LineChart baseline=0.5 / LineChart）；C `ActivityHoursChart`+`ResultTimeline`(ASC,「共N局」)+ 连段三格（null 全显 —）；D 按天 `stickyHeader`「MM-dd 周x · N局」+ `ResultTag`/HH:mm/K·D·A（无战绩显 — +「本局无战绩」）+ 点击展开 pretty rawKv（mono、横向滚动、默认收起）+ [加载更多]；底部完整性脚注；`PullToRefreshBox` → `LocalSyncActions.syncNow()`。strings 新增 36 键 + `weekday_short` 数组（未改任何既有键值）
- [x] Step4 六种状态 + 下拉刷新 + strings —— 态1 全屏进度+「正在同步…」（首帧未到 / 全库0且 Running）；态2 Running 且有数据 → 2dp 细条、卡片保持旧值；态3 全库0非 Running → 图标+「还没有数据」+首次同步说明+[立即同步]；态4 全库有、窗口0 → 图标+「这段时间没有游玩记录」+当前窗口+[换个时间范围]（开同一张 Sheet）；态5 Failed → 顶部内联卡（原因按 FailureKind 复用 sync_failed_retry/format + [重试]=syncNow + 标「离线数据」），本地照常显示；态6 登录失效 → 本页留白不崩（`current==null` 分支）。`PullToRefreshBox.isRefreshing` 直接读 `LocalSyncState`。strings 再补 7 键（累计 43 新键 + 1 数组，既有键值零改动）。自检：`assembleDebug` 绿、`testDebugUnitTest` **25/25**、无中文字面量（脚本扫 over home/*.kt + WindowPreferences.kt = 0 命中）
- [ ] Step5 assembleDebug + testDebugUnitTest
- [ ] done

## 现场查到的 API 事实（避免后人重踩）
- 本工程 compose-bom 2025.09.00 实际解析 **material3 1.3.2**（`~/.gradle/caches/.../material3-android/1.3.2`）：`PullToRefreshBox` / `ModalBottomSheet` / `DateRangePicker` 均可用；日期选择器仍是 **millis 版**签名 `rememberDateRangePickerState(initialSelectedStartDateMillis, initialSelectedEndDateMillis, …)`（**无** LocalDate 重载，官方新版文档的 LocalDate 变体在此版本不存在）。
- `DateRangePickerState.selectedStartDateMillis` = **所选日 UTC 00:00**（官方 KDoc 确认）⇒ 换算一律 `LocalDate.ofEpochDay(ms / 86_400_000)`，禁止按 Asia/Shanghai 解释（手册 §3.5 / B5 双重偏移的同族坑）。

## 收工摘要
（待填）
