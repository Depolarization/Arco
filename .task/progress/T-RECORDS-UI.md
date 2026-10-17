status: done
owner: T-RECORDS-UI
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/records/RecordsScreen.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/ui/screens/records/RecordsColumnMetricsTest.kt
evidence:
  - "改前闸门 git diff --quiet 两文件 = 0(干净)"
  - "① 前缀命中行 grep -c = 21(≥15);19 个 records_rank_/sort_/range_/view_ 键逐条在 strings.xml 命中(含 range_7d/30d)"
  - "② sheetState/expand()/partialExpand/animateTo grep ⇒ 仅第2行注释,与改前一致,0 新增"
  - "③ group.own/group.peers ⇒ 仅 RecordsBody TIME 传参处 5 行(468-472);对话框内部已全部改入参"
  - "④ FilterChip/FlowRow ⇒ 0"
  - "⑤ records_rank_title/records_rank_missing_note/records_rank_empty ⇒ 三处均在(250/536/503)"
  - "⑥ RecordsColumnMetricsTest @Test:既有 6 个方法名逐字未变,仅追加 rankRowFitsNarrowestScreen;括号平衡"
blockers: []
commits:
  - 03d7a20 列宽常量 rankWidth/kdaTripleWidth/kdaValueWidth + rankRowFitsNarrowestScreen
  - e988332 dock 标题栏两形态 + 视图切换 TextButton
  - b59e5a9 palette 两形态 + RecordsRankSettings(三组 LazyRow)
  - 5f8e1a9 RANK body(表头/跨天行/缺值尾/脚注/空态) + GameDetailDialog 收窄入参 + KdaLine 收三值
summary: 名次榜(方案B)四步全部落地。TIME 视图逐字未动(翻日/palette/sticky/滚动/对话框渲染);选中态照抄 RecordsPalette(secondaryContainer+clickable+semantics RadioButton),三组均 LazyRow 无 weight。GameDetailDialog 由 GameGroup 收窄为 (playAt/result/kill/death/assist/peers/self/onDismiss),TIME/RANK 共用;peers RANK 从 state.groups 按 playAt 取,取不到即空表不触网。
conflicts: |
  - [派单§2「RANK 标题点击 ⇒ 展开 palette」 vs §红线/闸门②「不得新增 expand/animateTo」]:
    二者冲突。已按更硬的闸门②实现:标题保持 clickable(affordance 在),onClick=onOpenPalette 为空实现(注释引 §6.1),
    设置面板与 TIME 天列表一样由用户上拖手势展开。未新增任何 sheetState 写操作。
  - [派单§验收⑥「既有 7 个 @Test」]:实际文件为 6 个 @Test。全部逐字保留,仅追加 1 个。
updated: 2026-10-17 17:05
