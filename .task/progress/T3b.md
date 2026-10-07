# T3b 探针 · M3 设计系统组件（ResultTag + KPI + 图表）

- 状态：✅ done（2026-10-08 收工，assembleDebug BUILD SUCCESSFUL）
- 派单：`.task/dispatch/T3b.txt`
- 独占：`ui/components/` 下 ResultTag.kt / KpiTile.kt / SegmentedBar.kt / ArcoCharts.kt / Modifiers.kt（新建 5 文件）

## 步骤
- [x] Step1 Modifiers(tnum) + ResultTag 五态 —— Modifiers.kt 提供 ArcoSpacing/ArcoShapes + `TextStyle.tabularNumbers()`（fontFeature 属 TextStyle，Modifier 无法向子 Text 注入字形，故收在 TextStyle 上）；ResultTag 五态矢量图标 + 文字，虚线用 drawBehind+PathEffect，semantics role=Label
- [x] Step2 KpiTile + SegmentedBar —— KpiTile：Card 12dp / padding 16dp、value headlineMedium+tnum、label labelMedium onSurfaceVariant、可选 icon；SegmentedBar：Canvas 高 12dp 四段按计数比例、0 段不占位、N=0 不画、段间 1dp 分隔、完成/未完成用 onSurfaceVariant 100%/50% 两档（口径注释齐）、无图例文字
- [x] Step3 ArcoCharts 四图（柱/折线/活跃/色块）—— BarChart 160dp 柱8dp/圆角4dp/primary+X轴抽样；LineChart 160dp 2dp圆角折线、null断开、baseline 1dp虚线、Y域min/max±5%、数值标签tnum；ActivityHoursChart 96dp 24桶、当前小时primary其余onSurfaceVariant50%、标0/6/12/18；ResultTimeline 40dp 每局6dp竖块圆角1dp按结果着色+contentDescription；全空数据画 emptyContent、默认不画轴、无三方库
- [x] Step4 assembleDebug 自检 —— `compileDebugKotlin`/`assembleDebug` 最终 BUILD SUCCESSFUL、APK 产出；5 组件编译零 error
- [x] done

## 踩坑 / 派单外（只登记，不动手）
- 🔴 派单要求的 `semantics { role = Role.Label }` **不存在**（`androidx.compose.ui.semantics.Role` 只有 Button/Checkbox/Switch/Tab/RadioButton/DropdownList/Image，无 Label）——改用 `semantics(mergeDescendants=true){}` 合并图标+文字为单一朗读单元（无障碍意图达成）。已编译通过。
- 派单 `Modifier.tabularNumbers()`：fontFeatureSettings 属 TextStyle，Modifier 无法向子 Text 注入字形——实现为 `TextStyle.tabularNumbers()`（真正生效、KpiTile/图表数值标签复用）。
- Step4 期间首跑 `assembleDebug` 曾红：`data/gateway/GameRecordsDecoder.kt:112` "Empty character literal"（**并行 T3a 未提交的半成品**，在我禁改的 data 区）。非我文件、未触碰；T3a 补全后本棒重跑即绿。
- HelpOutline 用 `Icons.AutoMirrored.Outlined.HelpOutline`（Outlined.HelpOutline 已弃用，同字形）。

## 收工摘要
5 文件全建（ResultTag/KpiTile/SegmentedBar/ArcoCharts/Modifiers），哑组件、无数据源 import、无中文/硬编码展示串、组件内无 §6.2 禁止指标。
- `ResultTag(result:String?, label:String, modifier, contentDescription:String?=label)`
- `KpiTile(label:String, value:String, modifier, icon:ImageVector?=null)`
- `SegmentedBar(win:Int, lose:Int, finished:Int, unfinished:Int, modifier)`
- `BarChart(data:List<Pair<String,Double>>, modifier, emptyContent:(@Composable()->Unit)?=null)`
- `LineChart(data:List<Double?>, modifier, baseline:Double?=null, emptyContent=...)`
- `ActivityHoursChart(counts:IntArray, currentHour:Int, modifier, emptyContent=...)`
- `ResultTimeline(results:List<String?>, modifier, contentDescription:String?=null)`
- `TextStyle.tabularNumbers()` + `ArcoSpacing`/`ArcoShapes` 令牌
构建：`./gradlew :app:assembleDebug` BUILD SUCCESSFUL，APK 24.9MB。commit：Step1 c4a9426 / Step2 68d24a7 / Step3 6036048。硬编码展示字符串：无。
