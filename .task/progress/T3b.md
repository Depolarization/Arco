# T3b 探针 · M3 设计系统组件（ResultTag + KPI + 图表）

- 状态：🔄 doing（2026-10-08 派发）
- 派单：`.task/dispatch/T3b.txt`
- 独占：`ui/components/` 下 ResultTag.kt / KpiTile.kt / SegmentedBar.kt / ArcoCharts.kt / Modifiers.kt（新建 5 文件）

## 步骤
- [x] Step1 Modifiers(tnum) + ResultTag 五态 —— Modifiers.kt 提供 ArcoSpacing/ArcoShapes + `TextStyle.tabularNumbers()`（fontFeature 属 TextStyle，Modifier 无法向子 Text 注入字形，故收在 TextStyle 上）；ResultTag 五态矢量图标 + 文字，虚线用 drawBehind+PathEffect，semantics role=Label
- [x] Step2 KpiTile + SegmentedBar —— KpiTile：Card 12dp / padding 16dp、value headlineMedium+tnum、label labelMedium onSurfaceVariant、可选 icon；SegmentedBar：Canvas 高 12dp 四段按计数比例、0 段不占位、N=0 不画、段间 1dp 分隔、完成/未完成用 onSurfaceVariant 100%/50% 两档（口径注释齐）、无图例文字
- [ ] Step3 ArcoCharts 五图（柱/折线/活跃/分段/色块）
- [ ] Step4 assembleDebug 自检
- [ ] done

## 收工摘要
（待填）
