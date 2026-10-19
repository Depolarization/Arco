---
status: done
owner: LADDER-UI2
updated: 2026-10-19 22:00:25
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderScreen.kt
---

# LADDER-UI2

## 背景
用户批评上一轮「端外天梯」做过头：要的是**对齐材料布局**，不是完整 UI 设计。
本单全部回退过度设计，只改 `LadderScreen.kt`。

## 改动（5 处）
1. **页内刷新按钮与 Row 包装删除**：赛季卡直接由 `Box(...padding(top=lg, bottom=lg))` 包裹（LadderScreen.kt:209-218）；
   LazyColumn `contentPadding.top = 0.dp`（:238），避免与卡片下边距叠加成 28dp。
   删除 `Icons.Outlined.Refresh` / `IconButton` / `home_action_refresh` 引用。
2. **行背景与间距**：他人行无 `.background`/`.clip`（仅 `mine` 走 :492-500）；
   LazyColumn `verticalArrangement = Arrangement.spacedBy(0.dp)`（:242）；行内上下 padding 仍为 10dp（:505）。
   我的行保留 `primary.copy(alpha = 0.12f)` 圆角色带（:496），左侧 3dp `drawBehind` 色条已删。
3. **名次纯文本**：删除 `RankPlate` / `rankPlateColors` / `LADDER_PLATE_SIZE` / `LADDER_PLATE_CORNER`
   及金银铜 9 个颜色常量；改为 `Text`（:513-524），`padding(end=4.dp).width(24.dp)`（:515-518），
   前三名 `primary` + Bold，其余 `onSurfaceVariant` + Normal。行水平 padding 改 `LADDER_ROW_H_PADDING = 12.dp`（:149）。
   对称等式已写注释（:510-512）。
4. **底部「我的成绩」常驻条**：删除 `MyScoreBar` Composable 及调用点，同时移除 `myRowIndex`/`myRow`；
   `ladder_my_score` / `ladder_my_rank` / `ladder_my_rank_none` 不再被本文件引用。
   `ladder_score_points` 保留在行内右侧第二行（:568）。
5. **顶栏刷新接收端**：`LaunchedEffect(Unit) { LadderRefreshBus.ticks.drop(1).collect { vm.refresh() } }`（:186-188），
   `import kotlinx.coroutines.flow.drop`；未加按钮、未碰导航壳。

## evidence（逐条核对 8 条验收）
1. `IconButton` / `Icons.Outlined.Refresh` / `home_action_refresh` 出现 **0 次**。
2. 赛季卡外层 `top`（:215）与 `bottom`（:216）均为 `ArcoSpacing.lg`；`contentPadding.top = 0.dp`（:238）。
3. 他人行无 `.background(`；`.background(scheme.primary.copy(alpha = 0.12f))` 仅 1 处，位于 `if (mine)` 分支（:496）。
4. `drawBehind` 出现 **0 次**（import 与调用均删）。
5. `RankPlate` / `rankPlateColors` / `LADDER_PLATE` 出现 **0 次**；名次为纯 `Text`（:513）且 `width(RANK_COLUMN_WIDTH)`（:518）。
6. `LADDER_ROW_H_PADDING = 12.dp`（:149）；名次文本 `padding(end = 4.dp)`（:517）。
7. `MyScoreBar` / `ladder_my_score` / `ladder_my_rank` 出现 **0 次**；`ladder_score_points` 行内仍用（:568）。
8. `LadderRefreshBus.ticks.drop(1).collect` 出现 1 次（:187）。

## 闸门记录
- 改前 `git diff --quiet -- LadderScreen.kt` ⇒ EXIT=0，通过。
- 未跑 gradle；未改其它文件；git 仅 add/commit 本文件。

## commit
7d3d4d1（仅含 LadderScreen.kt）

## summary
只对齐材料布局：去掉页内刷新按钮/赛季卡挤窄、他人行卡片底色与行距、名次色块、底部成绩条、我的行左侧色条；
名次改 24dp 居中纯文本并保证左右留白对称；接上导航壳顶栏刷新信号（drop(1)）。仅改 LadderScreen.kt。
