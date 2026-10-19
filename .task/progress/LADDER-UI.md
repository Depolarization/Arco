---
status: done
owner: LADDER-UI
updated: 2026-10-19 21:26:56
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderScreen.kt
---

# LADDER-UI

## 改动
1. 常量：头像 40→44dp、徽章 32→36dp；新增 `LADDER_PLATE_SIZE=40dp`、`LADDER_PLATE_CORNER=10dp`、
   对称锚点 `LADDER_SYMMETRIC_GAP=ArcoSpacing.sm`（含指定注释）；前三名名次牌色写成本文件 private 常量。
2. 行容器卡片化：`RoundedCornerShape(ArcoShapes.card)` + `surfaceVariant`，内边距 12/10，行间 `spacedBy(8dp)`；
   删除行间 `HorizontalDivider`；本人行 `primary.copy(alpha=0.12f)` + 左侧 3dp `drawBehind` 竖条。
3. 行内布局：名次牌(40) 10dp 头像(44, 2dp pop 描边) 8dp 昵称/UID(weight+省略号) / 右侧段位+星、分数堆叠 8dp 徽章(36)；
   两处 8dp 共用 `LADDER_SYMMETRIC_GAP`。
4. 底部「我的成绩」固定条：56dp、顶部 1dp outlineVariant 分割线、surface 底；排名取 mine 行 index+1，
   未入榜显示「暂未进入」；无 mine 行时段位/分数不渲染；空态/错误态不显示。
5. 头部：Row(赛季卡 weight(1f) + `Icons.Outlined.Refresh` IconButton→`vm.refresh()`，垂直居中，右边距随 Row end padding)。
6. 平台分叉：新增 `LadderScrollHost`；Android 才走 `PullToRefreshBox`，桌面用普通 Box 包 LazyColumn。
7. 删除 `LaunchedEffect(Unit) { vm.refreshOnReentry() }` 及其注释。

## commit
5ba46a0（仅含 LadderScreen.kt）

## evidence（自查）
1. `refreshOnReentry` 出现 0 次。
2. `LADDER_SYMMETRIC_GAP` 定义 1 次，行内 `spacedBy` 用于头像→文字与文字→徽章（同一条 Row 的间距）。
3. `ladder_my_score` / `ladder_my_rank` / `ladder_my_rank_none` / `ladder_score_points` 均有引用（页脚/行内）。
4. `Icons.Outlined.Refresh` 存在，`IconButton(onClick = vm::refresh)`。
5. `PullToRefreshBox` 调用仅位于 `LadderScrollHost` 的 `if (isAndroid)` 分支。
6. 无 `HorizontalDivider` 组件调用（import 已删，仅注释提及其不再使用）。
7. `git diff --quiet` 改前闸门通过（EXIT=0）；未跑 gradle、未改其它文件。

## summary
天梯行改为官方材料式卡片（名次牌/双行堆叠/对称间距/段位徽章），新增固定「我的成绩」条与头部刷新按钮，
Android 保留下拉、桌面关闭下拉，并移除重入重拉调用。仅改 LadderScreen.kt。
