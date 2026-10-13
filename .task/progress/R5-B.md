# R5-B · 趋势三图独立为三卡（各图自测 gutter）

状态：done
开始：2026-10-13

## 前置

- [x] 改前闸门 `git diff --quiet -- <五个独占文件>` → gate_exit=0（干净）
- [x] 必读：R5-UI-SIMPLIFY.md §2 全文 + §4 裁决（顺序 场次→胜率→KDA；同意删死代码）
- [x] 现状实读：HomeScreen L618-707 / L117；ArcoCharts L244-282；HomeContract L43；strings L115
- [x] 符号使用点：SegmentedButton/SegmentedButtonDefaults/SingleChoiceSegmentedButtonRow/rememberTextMeasurer/LocalDensity 仅 TrendSection 使用（改后成死 import）；ExperimentalMaterial3Api 另有 L135/L416 ⇒ 保留
- [x] 间距写法基准：LazyColumn `verticalArrangement = spacedBy(ArcoSpacing.md)`（L167）；多卡 section 既有范本 = RhythmSection 的 `Column(verticalArrangement = spacedBy(ArcoSpacing.md))`（L718）⇒ 三卡沿用 Column+md，不自创间距

## 步骤

- [x] 1. HomeScreen.kt：`TrendSection` 整块重写为三张独立 `SectionCard`（顺序 场次→胜率→KDA，§4 裁决）；容器用既有范本 `Column(verticalArrangement = spacedBy(ArcoSpacing.md))`（同 RhythmSection L718，未自创间距）；三图 data/域/刻度/Wilson 带/baseline=0.5/KDA 小数分支逐字搬运；各图 contentDescription 改自身小标题；`val empty = ChartEmpty()` 保留共享。删除：SegmentedButton 整块、selectedIndex/rememberSaveable(趋势内)、metrics 遍历、gutterMeasurer/gutterLabelStyle/yGutterFloorPx、`WIN_RATE_TICK_LABELS`(原 L117)、`metricLabelRes()`、`@OptIn(ExperimentalMaterial3Api)`(本函数级) — diff 见 `git diff -- HomeScreen.kt`（-109/+... 净 -40 行）
- [x] 2. HomeContract.kt：删 `enum class TrendMetric`（原 L43，其上无专属注释）
- [x] 3. ArcoCharts.kt：删 `yGutterFloorPx` 参数；`plotLpx = yLabelWidth + labelGap`（纯自测）；注释改写为「各图自测 gutter，KDA/场次同档」；`kotlin.math.max` 变死 import ⇒ 删除（grep 确认全文件无裸 `max(`）。BarChart 未动
- [x] 4. strings.xml：删 `home_section_trend`
- [x] 5. R4-CHART-GEOMETRY.md：§2.2 尾（紧贴 §2.3 上方）+ §4-B 下方各追加一条 🔴 作废标注，原文一字未改
- [x] 6. 零引用 grep（app/src）：TrendMetric / home_section_trend / yGutterFloorPx / WIN_RATE_TICK_LABELS / metricLabelRes ⇒ **全部零命中**（唯一残留 SingleChoiceSegmentedButtonRow 在禁区 MyScreen，属其自有功能，不动）
- [x] 7. 权威判据：`testDebugUnitTest assembleRelease` → **BUILD SUCCESSFUL in 1m13s**（81 tasks，36 executed）
- [x] 8. 单跑 ChartGeometryTest：`--tests "...ChartGeometryTest"` → BUILD SUCCESSFUL，XML: `tests="7" skipped="0" failures="0" errors="0"`（7 项全绿，未改测试文件）

## 结论

状态：done

- files（5，全部独占清单内）：
  - app/src/main/java/com/gimw/arco/ui/screens/home/HomeScreen.kt
  - app/src/main/java/com/gimw/arco/ui/screens/home/HomeContract.kt
  - app/src/main/java/com/gimw/arco/ui/components/ArcoCharts.kt
  - app/src/main/res/values/strings.xml
  - .agent_work/R4-CHART-GEOMETRY.md
- evidence：BUILD SUCCESSFUL（testDebugUnitTest + assembleRelease）；ChartGeometryTest tests=7/failures=0；五符号零引用 grep；`git show --stat HEAD` 仅上述五文件
- summary：趋势区取消「趋势」大标题与 Toggle Group，三图各自成卡（场次/胜率/KDA 各带小标题），LineChart 左沟回归纯自测 ⇒ KDA("15") 与场次("40") 同档、胜率("100%") 最宽；死代码（enum/常量/函数/参数/import）全清；R1/R2/R3/R4 几何逻辑零改动
- 待主代理：装机做 R5-UI-SIMPLIFY §2.6 六条像素判据（尤其判据 2/3：KDA 左沟与场次差 ≤8px、胜率宽于 KDA ≥40px）
