# T3c 探针 · M3 首页四分区 + 窗口条 + HomeViewModel

- 状态：🔄 doing（2026-10-08 派发）
- 派单：`.task/dispatch/T3c.txt`
- 前置：T3a/T3b 已收工复算（25 单测全绿）
- 独占：`ui/screens/home/**`、`data/window/WindowPreferences.kt`、MatchDao/LocalRepository(加方法)、strings.xml(加键)

## 步骤
- [x] Step1 DAO + Repository 窗口 Flow；WindowPreferences —— `MatchDao.observeWindow/observeEarliest`（Room 编译期校验通过）、`LocalRepository.observeMatchesWindow/observeEarliest`（Flow 直委托，无 withContext）；新建 `data/window/WindowPreferences.kt`：`WindowPreset{TODAY,LAST_7,LAST_30,ALL,CUSTOM}` + `WindowSelection` + `selection: Flow` / `suspend set`，DataStore 文件名 `arco_window.preferences_pb`，默认 LAST_30；纯函数 `resolveWindow(sel, today, earliest)` 负责「全部」下界=最早记录日、CUSTOM 端点缺失/反序就地纠正。构建 `:app:assembleDebug` 绿
- [ ] Step2 HomeContract + HomeViewModel（combine/映射/summary/分桶/分页）
- [ ] Step3 HomeScreen 窗口条 + 四分区
- [ ] Step4 六种状态 + 下拉刷新 + strings
- [ ] Step5 assembleDebug + testDebugUnitTest
- [ ] done

## 现场查到的 API 事实（避免后人重踩）
- 本工程 compose-bom 2025.09.00 实际解析 **material3 1.3.2**（`~/.gradle/caches/.../material3-android/1.3.2`）：`PullToRefreshBox` / `ModalBottomSheet` / `DateRangePicker` 均可用；日期选择器仍是 **millis 版**签名 `rememberDateRangePickerState(initialSelectedStartDateMillis, initialSelectedEndDateMillis, …)`（**无** LocalDate 重载，官方新版文档的 LocalDate 变体在此版本不存在）。
- `DateRangePickerState.selectedStartDateMillis` = **所选日 UTC 00:00**（官方 KDoc 确认）⇒ 换算一律 `LocalDate.ofEpochDay(ms / 86_400_000)`，禁止按 Asia/Shanghai 解释（手册 §3.5 / B5 双重偏移的同族坑）。

## 收工摘要
（待填）
