# T3c 探针 · M3 首页四分区 + 窗口条 + HomeViewModel

- 状态：✅ done（2026-10-08 收工，assembleDebug SUCCESSFUL + testDebugUnitTest 25/25）
- 派单：`.task/dispatch/T3c.txt`
- 前置：T3a/T3b 已收工复算（25 单测全绿）
- 独占：`ui/screens/home/**`、`data/window/WindowPreferences.kt`、MatchDao/LocalRepository(加方法)、strings.xml(加键)

## 步骤
- [x] Step1 DAO + Repository 窗口 Flow；WindowPreferences —— `MatchDao.observeWindow/observeEarliest`（Room 编译期校验通过）、`LocalRepository.observeMatchesWindow/observeEarliest`（Flow 直委托，无 withContext）；新建 `data/window/WindowPreferences.kt`：`WindowPreset{TODAY,LAST_7,LAST_30,ALL,CUSTOM}` + `WindowSelection` + `selection: Flow` / `suspend set`，DataStore 文件名 `arco_window.preferences_pb`，默认 LAST_30；纯函数 `resolveWindow(sel, today, earliest)` 负责「全部」下界=最早记录日、CUSTOM 端点缺失/反序就地纠正。构建 `:app:assembleDebug` 绿
- [x] Step2 HomeContract + HomeViewModel —— `HomeContract.kt`：`HomeUiState` / `TrendBucket` / `granularityFor`（≤60天/≤365天/月，§8.0.4）/ `buildTrendBuckets`（周桶首日早于窗口首日时左界裁剪）/ `groupByDay`（Asia/Shanghai 自然日）/ 格式化纯函数（胜率 1 位小数、净胜带 +/-、场均 x.x/x.x/x.x、KDA 2 位、占比按 N、`prettyRawKv` 解析失败原样回显）。`HomeViewModel`：`combine(selection, earliest) → flatMapLatest(observeMatchesWindow)`，实体→`Match`→`summarize`，`visibleCount` 初 20 每次 +20 且按窗口记录数夹紧，`hasAnyLocalRecord = earliest != null`，`currentHour/today` 走可注入 `Clock`（Asia/Shanghai）。不碰网络/Orchestrator/AuthManager，factory(app, gameUid) 照 LoginViewModel 写法
- [x] Step3 HomeScreen 窗口条 + 四分区 —— 单条 LazyColumn：窗口条（Card：⌖ 预设名 + `yyyy/MM/dd - yyyy/MM/dd` + ▾）→ `ModalBottomSheet` 五预设（无赛季项，选中即 set 并关闭）+ CUSTOM 走 `rememberDateRangePickerState`/`DatePickerDialog`；A 6 块 KpiTile 2列 + 分隔线 + `SegmentedBar` + 图例（标签+计数+百分比，未知单列）+ W-22/W-23/W-21 三条口径脚注；B `SingleChoiceSegmentedButtonRow` 三场（BarChart / LineChart baseline=0.5 / LineChart）；C `ActivityHoursChart`+`ResultTimeline`(ASC,「共N局」)+ 连段三格（null 全显 —）；D 按天 `stickyHeader`「MM-dd 周x · N局」+ `ResultTag`/HH:mm/K·D·A（无战绩显 — +「本局无战绩」）+ 点击展开 pretty rawKv（mono、横向滚动、默认收起）+ [加载更多]；底部完整性脚注；`PullToRefreshBox` → `LocalSyncActions.syncNow()`。strings 新增键 + `weekday_short` 数组（未改任何既有键值）
- [x] Step4 六种状态 + 下拉刷新 + strings —— 态1 全屏进度+「正在同步…」（首帧未到 / 全库0且 Running）；态2 Running 且有数据 → 2dp 细条、卡片保持旧值；态3 全库0非 Running → 图标+「还没有数据」+首次同步说明+[立即同步]；态4 全库有、窗口0 → 图标+「这段时间没有游玩记录」+当前窗口+[换个时间范围]（开同一张 Sheet）；态5 Failed → 顶部内联卡（原因按 FailureKind 复用 sync_failed_retry/format + [重试]=syncNow + 标「离线数据」），本地照常显示；态6 登录失效 → 本页留白不崩（`current==null` 分支）。`PullToRefreshBox.isRefreshing` 直接读 `LocalSyncState`。strings 再补空态/失败态键。自检：`assembleDebug` 绿、`testDebugUnitTest` **25/25**、无中文字面量（脚本扫 home/*.kt + WindowPreferences.kt = 0 命中）
- [x] Step5 自检 + 收工口 —— `./gradlew :app:assembleDebug` **BUILD SUCCESSFUL**；`./gradlew :app:testDebugUnitTest` **25 tests / 0 fail**（与 T3a 基线一致，未新增测试文件：测试目录不在本派单独占清单）。strings.xml：52 个新键 + 1 个 `weekday_short` 数组，`git diff` 零删除行（既有键值未动）。
  - 口径修正（Step5 自审时改）：未知局原本跟着四态出百分比 ⇒ 违反 §6.1「未知不进任何分母」，改为「未知 101」式单列（新键 `home_legend_count`），四态图例仍按 N 出百分比。

## 真实数值（当前库 101 条，uid 261958214 / level 7027512957，Asia/Shanghai）
派单写的「93 条」已过时：并行棒又同步了一轮，`adb` 拉出的 `/data/data/com.gimw.arco/databases/arco.db` 现有 **101 条**（min playAt 2026-10-01 16:27 ~ max 2026-10-08 01:12）。默认窗口「近 30 天」= 全库覆盖，故四分区渲染口径为：
- A：N=101｜胜率 48.2%｜胜/负 40/43｜净胜 −3｜场均 7.0/6.8/7.1（n=83，ΣK/D/A=577/563/588）｜KDA 2.07；四态 40/43/17/1、未知 0
- B：窗口 ≤60 天 ⇒ 按天粒度（TimeWindow.days=30）
- C：活跃时段 24 桶 `20,17,8,0,0,0,0,0,0,0,0,0,0,0,0,0,7,8,6,0,0,2,17,16`｜对局走势 101 块｜最长连胜 6 · 最长连败 7 · 当前 −2（最新一局是败局）
- D：可见 20 条 / 101，按天 stickyHeader，活跃天数 6
（上表由拉出的 live DB 按 §6.1 口径复算得到；页面数字全部来自同一个 `summarize()` 纯函数，该函数本体已由 T3a 的 25 条 §8.3 基准单测锁死。**不是**读屏所得，见下条 blocked。）

## blocked / 派单外登记（不动手）
- 🔴 **真机渲染取证 blocked**：机上装的是 **release 签名**产物（`dumpsys package` flags 无 DEBUGGABLE、16.4MB），本工程 debug APK 是 debug 签名 ⇒ `pm install -r` = `INSTALL_FAILED_UPDATE_INCOMPATIBLE`。要出同签名产物需 `ARCO_STORE_PASSWORD` / `ARCO_KEY_PASSWORD`（本会话 env 未设置；按 build.gradle.kts 注释与 PITFALLS 纪律，不去注册表翻口令）。**唯一剩下的路子是 uninstall 重装 = 会连带删掉 101 条本地战绩**（官方只增不删、出窗永久消失）⇒ 拒绝执行。截图/dump 取证待主代理派「用 release 口令出包」那一棒时补。
- 待真机确认的观感项：LazyColumn `verticalArrangement = spacedBy(12.dp)`（§8.0.2 卡片间距）与 `stickyHeader` 并存 ⇒ 吸顶头上方有 12dp 间隙，滚动内容理论上可能在该间隙里露一线。未装机，无法判定实际是否可见。
- PITFALLS 候选（无写权，请主代理合并）：
  1. `adb push <local> //data/local/tmp/x.apk` 会「pushed 成功」但文件不存在（`//` 被当字面路径）；**push 用单斜杠**，而 `adb pull //data/...` 才需要双斜杠防 MSYS 路径改写。
  2. 装机前先 `dumpsys package <pkg> | grep flags` 判签名族（DEBUGGABLE 与否）；不匹配就先要 release 口令，**别用 uninstall 清障碍**（本工程卸载 = 不可恢复的战绩损失）。
  3. 本机 python 无 `tzdata`，`ZoneInfo("Asia/Shanghai")` 直接抛 `ZoneInfoNotFoundError` ⇒ 取证脚本用固定 `timedelta(hours=8)`（该时区无 DST，语义等价），仍禁止依赖本机默认时区（B5 同族）。

## 收工摘要
T3c done。改动：`MatchDao.kt`(+2 查询)、`LocalRepository.kt`(+2 委托)、新建 `data/window/WindowPreferences.kt`、新建 `ui/screens/home/HomeContract.kt`、新建 `HomeViewModel.kt`、重写 `HomeScreen.kt`、`strings.xml`(+52 键 +1 数组)。commit：Step1 cd6a4a8 / Step2 07cfa7b / Step3 f2d530d / Step4 2e44bc7 / Step5 bd9039b。构建 `:app:assembleDebug` SUCCESSFUL、`:app:testDebugUnitTest` 25/25 绿。真实渲染口径数值（101 条库）：N=101、胜率 48.2%、40/43/17/1/0、净胜 −3、场均 7.0/6.8/7.1(n=83)、KDA 2.07、连胜6/连败7/当前 −2。未实现项：真机截图取证（签名 blocked）；分区 D 的 Card 外壳改为 LazyColumn 直接子项以满足 §8.3 stickyHeader 要求。

## 现场查到的 API 事实（避免后人重踩）
- 本工程 compose-bom 2025.09.00 实际解析 **material3 1.3.2**（`~/.gradle/caches/.../material3-android/1.3.2`）：`PullToRefreshBox` / `ModalBottomSheet` / `DateRangePicker` 均可用；日期选择器仍是 **millis 版**签名 `rememberDateRangePickerState(initialSelectedStartDateMillis, initialSelectedEndDateMillis, …)`（**无** LocalDate 重载，官方新版文档的 LocalDate 变体在此版本不存在）。
- `DateRangePickerState.selectedStartDateMillis` = **所选日 UTC 00:00**（官方 KDoc 确认）⇒ 换算一律 `LocalDate.ofEpochDay(ms / 86_400_000)`，禁止按 Asia/Shanghai 解释（手册 §3.5 / B5 双重偏移的同族坑）。
