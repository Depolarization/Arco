// 逐局记录页（T9 §6.1/§6.2）：TabRow 两页签「按时间 / 排行榜」+ **不可左右滑**的 Pager（2026-10-17 用户裁决）。
// 第 0 页＝BottomSheetScaffold 常驻 dock（peek 80 = 手柄 24 + 标题栏 56）+ 当天对局表格行；第 1 页＝排行榜（无 dock）。
// 🔴 档位由用户手势独占：本文件绝不 expand()/partialExpand()/animateTo 改 sheetState；切日只换内容。
// 🔴 scaffold 底色走 surface（本页要底色，与 GIGI 透明场景不同）；展开高系数 0.85 照 GIGI BoxWithConstraints 做法。
package com.gimw.arco.ui.screens.records

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.stats.MatchResults
import com.gimw.arco.ui.components.ArcoAvatar
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.ResultTag
import com.gimw.arco.ui.components.tabularNumbers
import com.gimw.arco.ui.login.ArcoAccount
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.theme.LocalSemanticColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun RecordsScreen() {
    val current = LocalAccounts.current.firstOrNull { it.isCurrent }
    if (current == null) {
        // 态 6 同款：登录失效由 Gate 跳墙，本页只留白，代码路径不得崩。
        Box(Modifier.fillMaxSize())
        return
    }
    val vm: RecordsViewModel = viewModel(
        key = "records_${current.gameUid}",
        factory = RecordsViewModel.factory(current.gameUid),
    )
    RecordsContent(vm, current)
}

/** 详情对话框入参:时间视图从 GameGroup 拆、名次榜从 RankedRow 拆,共用同一个对话框。 */
private data class GameDetailArgs(
    val playAt: Long,
    val result: String?,
    val kill: Int?,
    val death: Int?,
    val assist: Int?,
    val peers: List<PeerPlayer>,
)

@Composable
private fun RecordsContent(vm: RecordsViewModel, self: ArcoAccount) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<GameDetailArgs?>(null) }

    // 🔴 页签是切页的唯一入口：Pager 禁手势滑动 ⇒ 状态严格单向（点页签 → VM.viewMode → animateScrollToPage），
    //    不会「滑页 → 回写 VM → 再触发 animate」成环；两页各持自己的 sheetState，切页签互不影响档位。
    val pagerState = rememberPagerState { 2 }
    val tabIndex = if (state.viewMode == RecordsViewMode.RANK) 1 else 0
    LaunchedEffect(state.viewMode) {
        if (pagerState.currentPage != tabIndex) pagerState.animateScrollToPage(tabIndex)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tabIndex) {
            Tab(
                selected = tabIndex == 0,
                onClick = { vm.setViewMode(RecordsViewMode.TIME) },
                text = { Text(stringResource(Res.string.records_tab_time)) },
            )
            Tab(
                selected = tabIndex == 1,
                onClick = { vm.setViewMode(RecordsViewMode.RANK) },
                text = { Text(stringResource(Res.string.records_tab_rank)) },
            )
        }
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            modifier = Modifier.weight(1f),
        ) { page ->
            if (page == 0) {
                RecordsTimePage(state = state, vm = vm, onOpenDetail = { detail = it })
            } else {
                RecordsRankPage(
                    state = state,
                    onSelectMetric = vm::selectSortMetric,
                    onOpenDetail = { detail = it },
                )
            }
        }
    }

    // 对话框挂在页签容器之上：两页签点行打开的是同一个 GameDetailDialog，切页签不打断它。
    detail?.let { d ->
        GameDetailDialog(
            playAt = d.playAt,
            result = d.result,
            kill = d.kill,
            death = d.death,
            assist = d.assist,
            peers = d.peers,
            self = self,
            onDismiss = { detail = null },
        )
    }
}

/** 第 0 页「按时间」：BottomSheetScaffold 常驻 dock（手柄 24 + 翻日标题栏 56 + palette 天列表）+ 当天表格。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordsTimePage(
    state: RecordsUiState,
    vm: RecordsViewModel,
    onOpenDetail: (GameDetailArgs) -> Unit,
) {
    val dockState = rememberBottomSheetScaffoldState(
        bottomSheetState = rememberStandardBottomSheetState(),
    )
    val selectedIndex = state.days.indexOfFirst { it.day == state.selectedDay }
    // days 倒序（下标 0 = 最近一天）：左键往更早走 ⇒ 最早一天禁用；右键往更近走 ⇒ 最近一天禁用。
    val canPrev = selectedIndex in 0 until state.days.lastIndex
    val canNext = selectedIndex > 0

    BottomSheetScaffold(
        scaffoldState = dockState,
        sheetPeekHeight = 80.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        sheetDragHandle = {
            Box(
                modifier = Modifier.fillMaxWidth().height(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(4.dp)
                        .background(
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(2.dp),
                        ),
                )
            }
        },
        sheetContent = {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                // 展开态内容列高 = 0.85 容器 − 手柄 24（手柄 24 + 标题栏 56 = peek 80），下限标题栏 56
                // 2026-10-13 用户裁决：0.6 → 0.85，一屏多看约 6–7 行（13–14 行 → ≈20 行），
                // 顶部仍留少量露出以保留「可拖拽收起」的视觉暗示。
                val contentHeight = (maxHeight.value * 0.85f - 24f).coerceAtLeast(56f).dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(contentHeight),
                ) {
                    RecordsDockTitleBar(
                        selectedDay = state.selectedDay,
                        canPrev = canPrev,
                        canNext = canNext,
                        onPrev = { vm.prevDay() },
                        onNext = { vm.nextDay() },
                    )
                    RecordsPalette(
                        days = state.days,
                        selectedDay = state.selectedDay,
                        onSelect = vm::selectDay,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        content = { bodyPadding ->
            RecordsTimeBody(
                state = state,
                selectedDay = state.selectedDay,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bodyPadding),
                onOpenDetail = onOpenDetail,
            )
        },
    )
}

// ── dock：标题栏（翻日 + 当前日期）+ 展开 palette ─────────────────────────

@Composable
private fun RecordsDockTitleBar(
    selectedDay: LocalDate?,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrev, enabled = canPrev) {
            Icon(
                Icons.Outlined.ChevronLeft,
                contentDescription = stringResource(Res.string.records_prev_day),
            )
        }
        Text(
            text = selectedDay?.let {
                stringResource(Res.string.records_dock_date, it.monthValue, it.dayOfMonth)
            } ?: "",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onNext, enabled = canNext) {
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = stringResource(Res.string.records_next_day),
            )
        }
    }
}

@Composable
private fun RecordsPalette(
    days: List<DayEntry>,
    selectedDay: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier) {
        items(days, key = { it.day }) { entry ->
            val isSelected = entry.day == selectedDay
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(entry.day) }
                    .semantics {
                        selected = isSelected
                        role = Role.RadioButton
                    }
                    .then(
                        if (isSelected) {
                            Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
                        } else {
                            Modifier
                        },
                    )
                    .padding(ArcoSpacing.lg),
            ) {
                Text(
                    stringResource(
                        Res.string.records_palette_day,
                        entry.day.year,
                        entry.day.monthValue,
                        entry.day.dayOfMonth,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(Res.string.records_palette_sub, weekdayLabel(entry.day), entry.count),
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ── 时间页 body：当天对局表格行（sticky 表头 + 切天滚动归零）─────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordsTimeBody(
    state: RecordsUiState,
    selectedDay: LocalDate?,
    modifier: Modifier = Modifier,
    onOpenDetail: (GameDetailArgs) -> Unit,
) {
    // 🔴 stickyHeader 仅 LazyColumn 可用 ⇒ 由 Column+verticalScroll 改来（F8 表头吸顶）。
    val listState = rememberLazyListState()
    LaunchedEffect(selectedDay) { listState.scrollToItem(0) }
    when {
        !state.ready -> RecordsLoading(modifier)
        state.days.isEmpty() -> RecordsEmpty(modifier)
        else -> LazyColumn(
            state = listState,
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
        ) {
            stickyHeader(key = "records-header") { RecordsTableHeader() }
            items(state.groups, key = { it.playAt }) { group ->
                GameCard(
                    card = group,
                    onClick = {
                        onOpenDetail(
                            GameDetailArgs(
                                playAt = group.playAt,
                                result = group.own.result,
                                kill = group.own.kill,
                                death = group.own.death,
                                assist = group.own.assist,
                                peers = group.peers,
                            ),
                        )
                    },
                )
            }
        }
    }
}

// ── 排行榜页（第 1 页，无 dock）：范围行 + 可点排序表头 + 名次列表（改排序滚回顶）──

@Composable
private fun RecordsRankPage(
    state: RecordsUiState,
    onSelectMetric: (SortMetric) -> Unit,
    onOpenDetail: (GameDetailArgs) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (!state.ready) {
            RecordsLoading(modifier = Modifier.fillMaxSize())
        } else {
            RecordsRankHeader(
                sortMetric = state.sortMetric,
                sortDirection = state.sortDirection,
                onSelectMetric = onSelectMetric,
            )
            val rows = state.ranked
            if (rows.isEmpty()) {
                // 空态用本页专属文案(records_rank_empty),不复用首页空态。
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(Res.string.records_rank_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                val listState = rememberLazyListState()
                LaunchedEffect(state.sortMetric, state.sortDirection) {
                    listState.scrollToItem(0)
                }
                LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                    items(rows) { row ->
                        RankCard(
                            row = row,
                            onClick = {
                                // 跨天行的同玩通常未加载 ⇒ 从已加载的当天分组取,取不到就空列表(不触发网络)。
                                val peers = state.groups.firstOrNull { it.playAt == row.playAt }?.peers
                                    ?: emptyList()
                                onOpenDetail(
                                    GameDetailArgs(
                                        playAt = row.playAt,
                                        result = row.result,
                                        kill = row.kill,
                                        death = row.death,
                                        assist = row.assist,
                                        peers = peers,
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 排行榜表头：`# 32 | 时间 1f | 胜负 48 | K 34 | D 34 | A 34`，高 44dp。
 * 🔴 K/D/A 三格可点排序；状态列表头用 records_rank_col_result（「胜负」），
 *    与时间页的 records_col_result（「状态」）是两回事，不得混用。
 */
@Composable
private fun RecordsRankHeader(
    sortMetric: SortMetric,
    sortDirection: SortDirection,
    onSelectMetric: (SortMetric) -> Unit,
) {
    val m = RecordsColumnMetrics
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(m.rankHeaderHeight)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = ArcoSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderCell(stringResource(Res.string.records_rank_col_rank), Modifier.width(m.rankWidth))
        HeaderCell(stringResource(Res.string.records_rank_col_time), Modifier.weight(m.timeColumnWeight))
        HeaderCell(stringResource(Res.string.records_rank_col_result), Modifier.width(m.resultWidth))
        SortableHeaderCell(
            label = stringResource(Res.string.records_col_k),
            metric = SortMetric.KILL,
            activeMetric = sortMetric,
            direction = sortDirection,
            modifier = Modifier.width(m.rankKdaWidth),
            onClick = onSelectMetric,
        )
        SortableHeaderCell(
            label = stringResource(Res.string.records_col_d),
            metric = SortMetric.DEATH,
            activeMetric = sortMetric,
            direction = sortDirection,
            modifier = Modifier.width(m.rankKdaWidth),
            onClick = onSelectMetric,
        )
        SortableHeaderCell(
            label = stringResource(Res.string.records_col_a),
            metric = SortMetric.ASSIST,
            activeMetric = sortMetric,
            direction = sortDirection,
            modifier = Modifier.width(m.rankKdaWidth),
            onClick = onSelectMetric,
        )
    }
}

/** 可点排序的表头格：文字在上、纵向双三角在下（🔴 横向箭头在 320dp 屏必溢出）。 */
@Composable
private fun SortableHeaderCell(
    label: String,
    metric: SortMetric,
    activeMetric: SortMetric,
    direction: SortDirection,
    modifier: Modifier = Modifier,
    onClick: (SortMetric) -> Unit,
) {
    val active = metric == activeMetric
    // 🔴 2026-10-17 用户实测反馈：三角改**横向并列**（原纵向排列被判定为不对）。
    Row(
        modifier = modifier.clickable(onClick = { onClick(metric) }),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
        SortFlag(active = active, direction = direction, iconSize = RecordsColumnMetrics.sortFlagIconSize)
    }
}

/** 排序 flag：纵向双三角。非主排序列 ⇒ 两颗都淡；主排序列 ⇒ 方向对应那颗 primary、另一颗 0.38。 */
@Composable
private fun SortFlag(active: Boolean, direction: SortDirection, iconSize: Dp = 16.dp) {
    val faded = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    val up = if (active && direction == SortDirection.ASC) MaterialTheme.colorScheme.primary else faded
    val down = if (active && direction == SortDirection.DESC) MaterialTheme.colorScheme.primary else faded
    // 🔴 横向并列：▲▼ 并排放在字母右侧（用户 2026-10-17 实测：纵向排列不合预期）。
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Filled.ArrowDropUp,
            contentDescription = null,
            tint = up,
            modifier = Modifier.size(iconSize),
        )
        Icon(
            Icons.Filled.ArrowDropDown,
            contentDescription = null,
            tint = down,
            // 🔴 2026-10-20 用户实测反馈：两颗三角间距过大。Material 的 DropDown 系列图标自带
            //    左右内边距，并排时中间会出现明显空档 ⇒ 把第二颗左移 4dp 收紧（视觉间距≈0，大小不变）。
            modifier = Modifier.size(iconSize).offset(x = (-4).dp),
        )
    }
}

/** 名次榜单行：`# 32 | 时间 1f | 胜负 48 | K 34 | D 34 | A 34`（列宽与表头同一套常量）。 */
@Composable
private fun RankCard(row: RankedRow, onClick: () -> Unit) {
    val m = RecordsColumnMetrics
    val semantic = LocalSemanticColors.current
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    // 名次恒有值（无值行不进榜 ⇒ rank 1..n 连续）；前三高亮。
    val rankColor = if (row.rank <= 3) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = ArcoSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DataCell(row.rank.toString(), Modifier.width(m.rankWidth), rankColor)
        DataCell(formatDayClock(row.playAt), Modifier.weight(m.timeColumnWeight))
        // 结果列：进榜的只可能是胜/负 ⇒ 短标签「胜/负」。不用 ResultTag（带图标，48dp 装不下会折行挤压 K/D/A）。
        when (cardToneFor(row.result)) {
            GameCardTone.Win -> DataCell(stringResource(Res.string.result_win_short), Modifier.width(m.resultWidth), semantic.win)
            GameCardTone.Lose -> DataCell(stringResource(Res.string.result_lose_short), Modifier.width(m.resultWidth), semantic.lose)
            else -> DataCell("/", Modifier.width(m.resultWidth), neutral)
        }
        // 🔴 2026-10-20 用户实测反馈：表头与下方列对不齐。根因 = 表头 K/D/A 是
        //    `SortableHeaderCell`（内部 Arrangement.Center），而数据格默认左对齐 ⇒ 数字和标签错位。
        //    修法：K/D/A 数据格同样居中（列宽不变，仅改对齐）。名次/时间/胜负列保持左对齐。
        DataCell(kdaCell(row.kill), Modifier.width(m.rankKdaWidth), align = TextAlign.Center)
        DataCell(kdaCell(row.death), Modifier.width(m.rankKdaWidth), align = TextAlign.Center)
        DataCell(kdaCell(row.assist), Modifier.width(m.rankKdaWidth), align = TextAlign.Center)
    }
}

/** 加载态：读本地数据期间居中转圈（复用首页既有文案，本页不新增 string）。 */
@Composable
private fun RecordsLoading(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = ArcoSpacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            CircularProgressIndicator()
            Text(
                stringResource(Res.string.home_loading_local),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 空态：本地一天战绩都没有（无操作按钮，避免引入 syncActions 依赖）。 */
@Composable
private fun RecordsEmpty(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = ArcoSpacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            Icon(
                Icons.Outlined.Inbox,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(Res.string.home_empty_never_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(Res.string.home_empty_never_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ── 列宽单一事实源（表头 + 数据行共用同一套；余量由 RecordsColumnMetricsTest 断言，不靠截图）──

/**
 * 逐局表格定宽列 + 色条尺寸。🔴 表头 [RecordsTableHeader] 与数据行 [GameCard] 都读这里，列宽必然一致。
 * 余量估算常量（CJK/DIGIT/LATIN + 最坏位数）供 [RecordsColumnMetricsTest] 断言「定宽列装得下最坏内容
 * 且总预算容得下最窄屏」，是粗粒度口径、非像素级字体度量（GIGI 纪律：列宽靠单测钉死，不靠肉眼）。
 */
internal object RecordsColumnMetrics {
    // 双侧色条均已删（2026-10-13 用户实测裁决：左条与状态列「胜利/失败」着色冗余；
    // 右条与状态列「完成/未完成」灰字冗余）⇒ 行首/行尾直接落在页面 16dp 水平边距上，
    // 左右边距相等、各列与页面其它内容两缘齐平。
    val edgeInnerPad = 0.dp
    val edgeOuterPad = 0.dp
    val leftInset = 0.dp
    val rightInset = 0.dp

    const val timeColumnWeight = 1f
    val resultWidth = 48.dp
    // 🔴 2026-10-24 用户实测（分数显示 bug）：10020/10000 这类**五位数**被截断成四位数
    //    （「1002」「1000」）。根因：本列定宽 + 左对齐 + maxLines=1 ⇒ 文字超宽时**右侧被裁**。
    //    原 50dp 按 fontScale=1.0 估算（5 位 × 9dp + 5dp 余量），但 bodyMedium=14sp 的
    //    Roboto 等宽数字实际约 0.556em，用户字体放大后 5 位即超出 50dp。
    //    现在按 **fontScale ≤ 1.7** 取宽：0.556 × 14 × 1.7 ≈ 13.2dp/位 × 5 位 ≈ 66dp
    //    + letterSpacing(0.25sp×4×1.7 ≈ 1.7dp) ≈ 68dp，再留 MIN_MARGIN_DP ⇒ **72dp**。
    //    窄屏预算校验（NARROWEST_SCREEN_DP 320 − H_PADDING 32 = 288 可用）：
    //    48(结果) + 72(分数) + 28×3(KDA) = 196dp ⇒ 时间列仍得 92dp ≥ MIN_TIME_DP(44) ✓
    // ⚠️ 残余风险：fontScale > 1.7 且屏宽 320dp 时仍可能裁；届时应改为 weight 布局（同时间列）。
    val scoreWidth = 72.dp
    // K/D/A：数值恒在 0–40（两位 ASCII 数字）⇒ 列宽 = 2×9dp 字宽 + 10dp 余量 = 28dp。
    // 2026-10-13 用户实测：22dp（仅 4dp 余量）三列相邻时数字间距过窄、拥挤 ⇒ 加宽。
    // 2026-10-13 用户裁决：改左对齐（与分数列一致），放弃原先「DataCell 右对齐 ⇒ A 列数值右缘
    // 恒贴 16dp 页边距 ⇒ 左右边距严格相等、不随位数跳动」的特性；改后右边距随位数变化。
    val kdaWidth = 28.dp

    // —— 名次榜（方案 B）定宽列：与时间视图列宽互不影响，另起一组 ——
    val rankWidth = 32.dp          // 名次列（1..n，1–2 位数字）
    // 2026-10-17 用户裁决：排行榜取消「K/D/A 合并列 + KDA 单值列」⇒ K/D/A 各占一列，每列 34dp。
    // 2026-10-17 实测：排序三角改横向并列后，34dp 装不下「字母 + ▲▼」⇒ 40dp
    val rankKdaWidth = 40.dp
    // 表头加高到 44dp：K/D/A 三格要装下「文字 + 纵向双三角 flag」两行（原 ~32dp 装不下）。
    /** 排序三角图标边长（2026-10-20 用户实测反馈：10dp 太小，加大到 16dp）。 */
    val sortFlagIconSize = 16.dp
    val rankHeaderHeight = 44.dp

    // —— 余量估算系数（labelSmall / tabularNumbers 口径）——
    const val CJK_CHAR_DP = 14f
    const val DIGIT_CHAR_DP = 9f
    const val LATIN_CHAR_DP = 10f
    const val RESULT_CJK_CHARS = 3   // 最坏内容 = 数据「未完成」3 字（表头「状态」2 字）
    const val SCORE_HEADER_CJK_CHARS = 2
    const val MAX_SCORE_DIGITS = 5
    const val MAX_KDA_DIGITS = 2
    const val MIN_MARGIN_DP = 4f

    // 最窄支持屏与固定占位预算（列宽总预算守卫用）
    const val NARROWEST_SCREEN_DP = 320f
    const val H_PADDING_TOTAL_DP = 32f  // 左右各 ArcoSpacing.lg(16)
    const val MIN_TIME_DP = 44f

    fun cjkRun(chars: Int): Float = chars * CJK_CHAR_DP
    fun digitRun(chars: Int): Float = chars * DIGIT_CHAR_DP
    fun latinRun(chars: Int): Float = chars * LATIN_CHAR_DP
}

// ── sticky 表头：Row + surface 底色（🔴 不带底色行内容会从字缝穿出）──────────

@Composable
private fun RecordsTableHeader() {
    val m = RecordsColumnMetrics
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = ArcoSpacing.lg)
            .padding(vertical = ArcoSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 双侧色条均已删 ⇒ 无左右占位；表头与数据行都从 16dp 页面边距起排、到 16dp 收尾。
        HeaderCell(stringResource(Res.string.records_col_time), Modifier.weight(m.timeColumnWeight))
        HeaderCell(stringResource(Res.string.records_col_result), Modifier.width(m.resultWidth))
        HeaderCell(stringResource(Res.string.records_col_score), Modifier.width(m.scoreWidth))
        HeaderCell(stringResource(Res.string.records_col_k), Modifier.width(m.kdaWidth))
        HeaderCell(stringResource(Res.string.records_col_d), Modifier.width(m.kdaWidth))
        HeaderCell(stringResource(Res.string.records_col_a), Modifier.width(m.kdaWidth))
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        maxLines = 1,
    )
}

// ── 单行材料（去边框化：Card + 圆角 + 容器底色 ⇒ Row + clickable + surface）──
//    双侧色条均已删（2026-10-13 用户实测裁决）：左条与状态列「胜利/失败」语义色冗余、
//    右条与状态列「完成/未完成」灰字冗余；删后左右边距相等（各 16dp 页边）。

/** 行三态 → 五档：胜/负（左条 + 状态列「胜利/失败」）；完成/未完成（右条中性灰 + 状态列灰字）；未知（按完成口径：右条同完成、状态列显示「完成」）。 */
internal enum class GameCardTone { Win, Lose, Finished, Unfinished, Unknown }

/**
 * result 原始串 → 五档。零 Compose 依赖（色值映射留在 @Composable 侧）。
 * FINISHED/UNFINISHED 分列（右条深浅两档），null 与未识别值归 Unknown（未知按完成口径）。
 */
internal fun cardToneFor(result: String?): GameCardTone = when (result) {
    MatchResults.WIN -> GameCardTone.Win
    MatchResults.LOSE -> GameCardTone.Lose
    MatchResults.FINISHED -> GameCardTone.Finished
    MatchResults.UNFINISHED -> GameCardTone.Unfinished
    else -> GameCardTone.Unknown
}

@Composable
private fun GameCard(card: GameGroup, onClick: () -> Unit) {
    val m = RecordsColumnMetrics
    val tone = cardToneFor(card.own.result)
    val semantic = LocalSemanticColors.current
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val isNeutral = (tone == GameCardTone.Finished) || (tone == GameCardTone.Unfinished) || (tone == GameCardTone.Unknown)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = ArcoSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 双侧色条均已删：行首时间列、行尾 A 列，左右都直接落在 16dp 页面边距上。
        Text(
            text = formatClock(card.playAt),
            modifier = Modifier.weight(m.timeColumnWeight),
            style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
            maxLines = 1,
        )
        when (tone) {
            GameCardTone.Win -> DataCell(stringResource(Res.string.result_win), Modifier.width(m.resultWidth), semantic.win)
            GameCardTone.Lose -> DataCell(stringResource(Res.string.result_lose), Modifier.width(m.resultWidth), semantic.lose)
            GameCardTone.Finished, GameCardTone.Unknown -> DataCell(stringResource(Res.string.result_finished), Modifier.width(m.resultWidth), neutral)
            GameCardTone.Unfinished -> DataCell(stringResource(Res.string.result_unfinished), Modifier.width(m.resultWidth), neutral)
        }
        DataCell(scoreCell(card.scoreAfter), Modifier.width(m.scoreWidth))
        DataCell(if (isNeutral) "/" else kdaCell(card.own.kill), Modifier.width(m.kdaWidth))
        DataCell(if (isNeutral) "/" else kdaCell(card.own.death), Modifier.width(m.kdaWidth))
        DataCell(if (isNeutral) "/" else kdaCell(card.own.assist), Modifier.width(m.kdaWidth))
    }
}

@Composable
private fun DataCell(
    text: String,
    modifier: Modifier,
    color: Color = Color.Unspecified,
    align: TextAlign = TextAlign.Start,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
        color = color,
        textAlign = align,
        maxLines = 1,
    )
}

/** 无战绩（三值全 null）⇒ 不渲染任何替代文本（§6.2：「本局无战绩」文案已删）。RankedRow 非 MatchEntity ⇒ 收三值。 */
@Composable
private fun KdaLine(kill: Int?, death: Int?, assist: Int?, secondary: Color = Color.Unspecified) {
    if (kill == null && death == null && assist == null) return
    Text(
        stringResource(
            Res.string.records_match_kda,
            kill?.toString() ?: "—",
            death?.toString() ?: "—",
            assist?.toString() ?: "—",
        ),
        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
        color = secondary,
    )
}

/** 四态中文标签；result 为 null ⇒ 不渲染标签（UNKNOWN 已全库移除，缺结果就不出标签）。 */
@Composable
private fun ResultTagForResult(result: String?) {
    val labelRes = when (result) {
        "WIN" -> Res.string.result_win
        "LOSE" -> Res.string.result_lose
        "FINISHED" -> Res.string.result_finished
        "UNFINISHED" -> Res.string.result_unfinished
        else -> null
    }
    if (labelRes != null) {
        ResultTag(result = result, label = stringResource(labelRes))
    }
}

// ── 详情对话框（M3 BasicAlertDialog）─────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameDetailDialog(
    playAt: Long,
    result: String?,
    kill: Int?,
    death: Int?,
    assist: Int?,
    peers: List<PeerPlayer>,
    self: ArcoAccount,
    onDismiss: () -> Unit,
) {
    val at: ZonedDateTime = Instant.ofEpochSecond(playAt).atZone(ArcoConstants.ZONE)
    BasicAlertDialog(onDismissRequest = onDismiss) {
        // BasicAlertDialog 不自带底板，必须显式包 Surface（否则内容悬浮在 scrim 上）
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ArcoSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            Text(
                stringResource(Res.string.records_detail_title, at.monthValue, at.dayOfMonth, formatClock(playAt)),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                ResultTagForResult(result)
                if (kill != null || death != null || assist != null) {
                    Spacer(Modifier.width(ArcoSpacing.sm))
                    KdaLine(kill, death, assist)
                }
            }
            DetailPlayerRow(
                avatarType = self.avatarType,
                avatarThumbKey = self.avatarThumbKey,
                nickname = self.nickname,
                gameUid = self.gameUid,
            )
            peers.forEach { peer ->
                DetailPlayerRow(
                    avatarType = peer.avatarType,
                    avatarThumbKey = peer.avatarThumbKey,
                    nickname = peer.nickname,
                    gameUid = peer.gameUid,
                )
            }
            // M3：单一动作按钮归底部按钮行并尾部（右）对齐，不放在内容流左下角
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(Res.string.records_close))
                }
            }
        }
        }
    }
}

@Composable
private fun DetailPlayerRow(
    avatarType: Int?,
    avatarThumbKey: String?,
    nickname: String?,
    gameUid: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        ArcoAvatar(avatarType = avatarType, avatarThumbKey = avatarThumbKey, size = 40.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(nickname ?: gameUid, style = MaterialTheme.typography.titleSmall)
            Text(
                gameUid,
                style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
