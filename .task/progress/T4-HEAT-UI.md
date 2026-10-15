# T4-HEAT-UI — 「我的」页奇域热度卡片

状态：**done**

## 交付（2 commits）
- `c1c108c` strings.xml 追加 8 条已审批文案（逐字；仅追加，既有行零改动，无 values-* 变体目录）
- `90b8c13` MyHeatCard.kt 新建 + MyScreen.kt 插入 item(key="heat")（cloud_sync 之后）；
  SectionCard private→internal 以复用（同包最小改动，未重构其它分区）

## 验收
- ① `:app:assembleDebug` ⇒ BUILD SUCCESSFUL（app-debug.apk 20:52 重建）
- ② `:app:testDebugUnitTest` ⇒ 356 tests / 0 failures（无回归）
- ③ grep -c 8 键 == 8 ✓
- ④ 红线词（历史最高/第 N 名/排名）== 0 ✓
- ⑤ MyHeatCard.kt 全文无 `.dp` 裸值（间距/尺寸全走 ArcoSpacing；图表 160dp 在 LineChart 内部，非本文件）✓
- ⑥ `val points: List<Double?> = series.map { it.hotScore?.toDouble() }` null 原样透传给 LineChart（断点、不插值、不补 0）✓

## 状态机实现
- 载入：Screen 级 remember(createHeatRepository) + LaunchedEffect(fetchOfficial → refreshCloud(30))，与 MyScreen 既有习惯同款；seriesFlow 经 collectAsStateWithLifecycle 观察。
- 空态/失败态（审批清单诚实纪律）：
  - snapshot != null 且某字段 null ⇒ KPI 只画有值瓦片 + heat_note_no_data 小字。
  - snapshot == null ⇒ 本地序列非空 ⇒ heat_note_no_data；本地也空 ⇒ heat_load_failed。
  - 趋势：非空 hotScore ≥2 ⇒ LineChart（null 日断点）；<2（含仅 1 天首用）⇒ heat_empty（亦作 emptyContent 兜底）。
- 🔴 MyContract.kt 不存在 ⇒ 独占清单第 4 项跳过（MyScreen 无 VM/状态容器，沿用 Screen 级模式）。

## 未碰
data/**、ui/screens/heat/**（不存在亦未建）、navigation/**、测试文件、其它 strings 条目。

