status: done
owner: L6-LADDER-UI
files: [shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderScreen.kt, shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderViewModel.kt]
evidence:
  - "闸门: git diff --quiet 两文件 => exit=0（开工时无他人未提交改动）"
  - "§1 done: SeasonRow 追加 playStartSec/playEndSec/wholeStartSec/wholeEndSec 四个 Long?（VM:38-41），toSeasonRows() 逐个从 SeasonEntity.playStart/playEnd/wholeStart/wholeEnd 赋值（VM:139-142）。selectedSeason / refresh / fetch / currentSeasonOf 判据全未动。"
  - "§2 done: HeaderCard 三明治（标题行 + 刷新 IconButton + 芯片行）整体删除，替换为 SeasonWindowCard（Screen:154-193），逐行照 HomeScreen.WindowBar(453-498) 范式：Card(surfaceVariant) > Row(padding lg) > Icon(EmojiEvents, tint=primary, end=sm) + Column(weight 1f) > Text(titleMedium, maxLines=1, Ellipsis) + Text(bodySmall.tabularNumbers(), onSurfaceVariant)。"
  - "SeasonWindowCard 不可点击：modifier 仅 fillMaxWidth()，无 onClick、无 ExpandMore 箭头（不可点就别给可点暗示）。"
  - "区间回落（Screen:202-218，注释已写入代码）: ① playStart/playEnd 均非空 ⇒ playFrom..playTo ② 否则 wholeStart/wholeEnd 均非空 ⇒ wholeFrom..wholeTo ③ 都缺 ⇒ 返回 null ⇒ 整行不渲染（不是「—」，不编造边界）。"
  - "秒→日期: Instant.ofEpochSecond(sec).atZone(ArcoConstants.ZONE).toLocalDate().format(rangeDateFormatter)（Screen:220-221），rangeDateFormatter = yyyy/MM/dd Locale.US（Screen:65），与首页 HomeScreen:107 同款。"
  - "文案: stringResource(Res.string.home_window_range, from, to)；ended==true 时标题附 ladder_season_ended_suffix；未选中赛季回落 ladder_title。"
  - "SeasonChip 保持原样（primaryContainer/surfaceVariant 配色不动），移出卡片成为 LazyColumn 独立 item（Screen:115-130），上下间距由 LazyColumn 的 spacedBy(ArcoSpacing.md) 提供。"
  - "刷新入口: 卡内 IconButton(Icons.Outlined.Refresh) 已删，HeaderCard 的 refreshing/onRefresh 参数与调用点已删；PullToRefreshBox 保留（Screen:100-105），isRefreshing = loading && rows.isNotEmpty() 判据未变，onRefresh 仍为 vm::refresh（只重拉榜单，不触发战绩同步）。未碰两端导航壳，未往标题栏加任何东西。"
  - "§3 done: LoadingBody（Screen:359-373）改为 Column(fillMaxWidth().padding(top=xxl), horizontalAlignment=CenterHorizontally, verticalArrangement=spacedBy(md)) { CircularProgressIndicator(); Text(ladder_loading, bodyMedium, onSurfaceVariant) }，与 RankScreen.LoadingBody(387-400) 同构。"
  - "§4: EmptyBody 原有 spacedBy(ArcoSpacing.md) 已符合规范，结构/文案/图标未动，且未加任何操作按钮（符合裁决）。"
  - "§5: ErrorBody（sync_failed_retry + 全宽 home_action_retry）未动。"
  - "验收1 ✅: Select-String 'IconButton|Icons.Outlined.Refresh' LadderScreen.kt => 零命中"
  - "验收2 ✅: PullToRefreshBox 命中 2 处（import:34, 调用:100）"
  - "验收3 ✅: EmojiEvents(24,168) / home_window_range(214) / ladder_loading(368) / rangeDateFormatter(65,221) 四项各 >=1"
  - "验收4 ✅: LadderViewModel playStartSec/wholeStartSec 字段(38-41) + toSeasonRows 赋值(139-142)"
  - "验收5 ✅: SeasonWindowCard/seasonRangeText/formatRangeDay(149-221) 与 LoadingBody(359-373) 最终代码已完整读取核对"
  - "验收6 ✅: git show --stat HEAD => 仅 LadderScreen.kt(136 行变更) + LadderViewModel.kt(9 行变更)，共 2 files changed, 102 insertions(+), 43 deletions(-)"
  - "strings.xml 未改动（Select-String 核对：ladder_loading / ladder_empty / ladder_season_ended_suffix / home_window_range 四键均已存在，无需新增键 ⇒ 无需向主代理申请新键）"
blockers: []
summary: "commit de1cfaa。顶部三明治卡 → 赛季区间卡（图标+赛季名+区间，照 WindowBar 范式、不可点）；SeasonChip 行移出卡片独立成项；卡内刷新 IconButton 删除，仅留下拉刷新；加载态补 ladder_loading 副文案。未跑 gradle。"
updated: 2026-10-18T19:45:00
