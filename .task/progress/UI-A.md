---
task: UI-A 记录页边距 30dp + dock 高度重分配
status: done
updated: 2026-10-12 17:19
---

## 改动点（RecordsScreen.kt）
- L1 头注释：peek 88/手柄 40/标题栏 48 → peek 80 = 手柄 24 + 标题栏 56
- L109 `sheetPeekHeight = 80.dp`（原 88）
- L111-126 新增 `sheetDragHandle`：Box(fillMaxWidth, height 24dp, Center) 内 32×4dp 圆角条（onSurfaceVariant alpha 0.4）
- L129-130 展开公式 `- 40f` → `- 24f`；`coerceAtLeast(48f)` 同步 → `56f`（下限即标题栏高）；注释改「手柄 24 + 标题栏 56 = peek 80」
- L182 `RecordsDockTitleBar` `.height(56.dp)`（原 48）
- L355/356 `edgeInnerPad = 8.dp` / `edgeOuterPad = 0.dp`（原 10/12）；L357/358 leftInset/rightInset 计算式未改，注释 28dp → 14dp（0+6+8=14，每侧总缩进 16+14=30）
- L394 / L461 外层 `padding(horizontal = ArcoSpacing.lg)` 未动

## 改动点（RecordsColumnMetricsTest.kt）
- L62-71 新增 `edgeBarSitsOnPageHorizontalMargin()`：断言 `m.edgeOuterPad.value == 0f`，KDoc 写明色条左缘 = 页面水平边距 16dp
- 既有 5 条未动；预算式收敛后 210dp ≤ 244dp（H_PADDING_TOTAL_DP=32 注释仍成立）

## 自检
peek 80 == 手柄 24 + 标题栏 56 ✓；仅改这 2 个文件、零新增用户可见文案 ✓
