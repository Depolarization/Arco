// 首页「游玩」（规格 §8.3）：单条 LazyColumn = 窗口条 + 同步条件条 + 四分区 A/B/C/D + 完整性脚注。
// 🔴 哑组件层（T3b）只收参数：本页负责全部文案（strings.xml 键）与展示格式化；
//    数字本体一律来自 HomeUiState.summary（§6.1 纯函数产物）或实体本身，本页不做任何统计计算。
// 🔴 同步只走 LocalSyncActions（Gate 层提供），本页不碰网络 / Orchestrator / AuthManager。
package com.gimw.arco.ui.screens.home

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.R
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.window.WindowPreset
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.data.window.isSeasonPreset
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.stats.MatchStatsSummary
import com.gimw.arco.domain.stats.MatchOutcome
import com.gimw.arco.domain.stats.outcome
import com.gimw.arco.domain.stats.summarize
import com.gimw.arco.domain.time.gameDay
import com.gimw.arco.domain.util.niceTicks
import com.gimw.arco.domain.util.wilsonBounds
import com.gimw.arco.ui.components.ActivityHoursChart
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.BarChart
import com.gimw.arco.ui.components.KpiTile
import com.gimw.arco.ui.components.LineChart
import com.gimw.arco.ui.components.ResultFlow
import com.gimw.arco.ui.components.ResultTag
import com.gimw.arco.ui.components.SegmentedBar
import com.gimw.arco.ui.components.resultColor
import com.gimw.arco.ui.components.tabularNumbers
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.sync.FailureKind
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
import com.gimw.arco.ui.theme.LocalSemanticColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val rangeDateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US)
private val dayLabelFormatter = DateTimeFormatter.ofPattern("MM-dd", Locale.US)

private const val MILLIS_PER_DAY = 86_400_000L

@Composable
fun HomeScreen() {
    val app = LocalContext.current.applicationContext as Application
    val current = LocalAccounts.current.firstOrNull { it.isCurrent }
    if (current == null) {
        // §8.3 态 6：登录失效由 Gate 跳墙，本页只留白，代码路径不得崩。
        Box(Modifier.fillMaxSize())
        return
    }
    val vm: HomeViewModel = viewModel(
        key = "home_${current.gameUid}",
        factory = HomeViewModel.factory(app, current.gameUid),
    )
    HomeContent(vm)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(vm: HomeViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val syncState = LocalSyncState.current
    val syncActions = LocalSyncActions.current
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val expandedKey = rememberSaveable { mutableStateOf<String?>(null) }

    // W-03：距上次成功同步 ≥21 天 ⇒ 顶部提醒（防止超过 30 天留存窗口漏采）
    val lastSuccessAtMs: Long? = when (val s = syncState) {
        is SyncUiState.Idle -> s.lastSuccessAtMs
        is SyncUiState.Success -> s.finishedAtMs
        is SyncUiState.Failed -> s.lastSuccessAtMs
        is SyncUiState.Running -> null
    }
    var dismissedStamp by rememberSaveable { mutableStateOf<Long?>(null) }
    val staleDays: Int? = lastSuccessAtMs?.let {
        ((System.currentTimeMillis() - it) / MILLIS_PER_DAY).toInt()
    }
    val showStale = lastSuccessAtMs != null && (staleDays ?: 0) >= 21 &&
        dismissedStamp != lastSuccessAtMs

    // 窗口记录数变化时按天切片（visibleCount 上限=窗口记录数，§8.3 分页）
    val slices = remember(state.dayGroups, state.visibleCount) {
        state.dayGroups.sliceVisible(state.visibleCount)
    }

    PullToRefreshBox(
        isRefreshing = syncState is SyncUiState.Running,
        onRefresh = { syncActions.syncNow() },
        state = rememberPullToRefreshState(),
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            item(key = "window_bar") {
                WindowBar(state.selection, state.window, state.seasons, onClick = { sheetOpen = true })
            }

            if (showStale) {
                item(key = "stale_sync") {
                    StaleSyncCard(
                        days = staleDays ?: 0,
                        onSyncNow = { syncActions.syncNow() },
                        onDismiss = { dismissedStamp = lastSuccessAtMs },
                    )
                }
            }

            val summary = state.summary
            val running = syncState is SyncUiState.Running
            val failed = syncState as? SyncUiState.Failed

            // 态 5：同步失败 → 顶部内联卡（原因 + [重试]），本地数据照常显示并标「离线数据」
            if (failed != null) {
                item(key = "sync_failed") { SyncFailedCard(kind = failed.kind, onRetry = { syncActions.syncNow() }) }
            }
            // 态 2：刷新中且已有数据 → 顶部 2dp 细条，卡片保持旧值（不清空、不转圈）
            if (running && summary != null && summary.matchCount > 0) {
                item(key = "sync_progress") { ThinSyncProgress() }
            }

            when {
                // 态 1：首次加载（首帧未到，或全库 0 条且正在同步）→ 全屏进度 +「正在同步…」
                !state.ready || (summary != null && !state.hasAnyLocalRecord && running) -> {
                    item(key = "first_load") { FullscreenLoading(running = running) }
                }

                // 态 3：从未同步（全库 0 条、非 Running）
                summary != null && !state.hasAnyLocalRecord -> {
                    item(key = "empty_never") { NeverSyncedEmpty(onSync = { syncActions.syncNow() }) }
                }

                // 态 4：窗口内无数据，但别处有记录 → 只说「这段时间没有」，并给出现实窗口 + 换范围入口
                summary != null && summary.matchCount == 0 -> {
                    item(key = "empty_window") { WindowEmpty(state.window, onChangeRange = { sheetOpen = true }) }
                }

                summary != null -> {
                    item(key = "section_a") { OverviewSection(summary) }
                    item(key = "section_b") { TrendSection(state.buckets) }
                    item(key = "section_c") {
                        RhythmSection(summary, state.currentHour, state.timelineResults)
                    }

                    // 分区 D：按天 stickyHeader ⇒ 头/行必须是 LazyColumn 直接子项，不套 Card
                    item(key = "section_d_title") {
                        Text(
                            stringResource(R.string.home_section_records),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    slices.forEach { slice ->
                        stickyHeader(key = "day_${slice.day}") {
                            DayHeader(slice.day, slice.count)
                        }
                        items(slice.rows, key = { it.playAt.toString() }) { entity ->
                            MatchRow(
                                entity = entity,
                                expanded = expandedKey.value == entity.playAt.toString(),
                                onToggle = {
                                    val key = entity.playAt.toString()
                                    expandedKey.value = if (expandedKey.value == key) null else key
                                },
                            )
                        }
                    }
                    if (state.canLoadMore) {
                        item(key = "load_more") {
                            Button(
                                onClick = vm::loadMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.home_load_more))
                            }
                        }
                    }
                }
            }

            item(key = "footnote") {
                Text(
                    stringResource(R.string.home_footnote_completeness),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (sheetOpen) {
        WindowSheet(
            current = state.selection,
            seasons = state.seasons,
            boundaryHour = state.window.boundaryHour,
            onDismiss = { sheetOpen = false },
            onPick = { selection ->
                vm.setSelection(selection)
                sheetOpen = false
            },
        )
    }
}

// ── 窗口条（§8.3 列表首项）────────────────────────────────────────
@Composable
private fun WindowBar(
    selection: WindowSelection,
    window: TimeWindow,
    seasons: List<SeasonEntity>,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(ArcoShapes.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.MyLocation,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = ArcoSpacing.sm),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    selectionLabel(selection, seasons),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(
                        R.string.home_window_range,
                        window.from.format(rangeDateFormatter),
                        window.to.format(rangeDateFormatter),
                    ),
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = stringResource(R.string.home_window_sheet_title),
            )
        }
    }
}

@StringRes
private fun presetLabelRes(preset: WindowPreset): Int = when (preset) {
    WindowPreset.TODAY -> R.string.home_preset_today
    WindowPreset.YESTERDAY -> R.string.home_preset_yesterday
    WindowPreset.LAST_7 -> R.string.home_preset_last7
    WindowPreset.LAST_30 -> R.string.home_preset_last30
    WindowPreset.ALL -> R.string.home_preset_all
    // 赛季行的正式文案就是赛季名本身（T9 §2.2）；这里只是所选赛季已不在库里的兜底
    WindowPreset.SEASON -> R.string.home_preset_season
}

@Composable
private fun selectionLabel(selection: WindowSelection, seasons: List<SeasonEntity>): String =
    if (!selection.preset.isSeasonPreset) {
        stringResource(presetLabelRes(selection.preset))
    } else {
        val name = selection.seasonKey?.let { key -> seasons.firstOrNull { it.seasonKey == key }?.name }
        if (name != null) name else stringResource(presetLabelRes(selection.preset))
    }

/** 固定预设（T9 §2.1 自上而下：今天 / 昨天 / 近 7 / 近 30 / 全部），赛季区单独渲染。 */
private val fixedPresets = listOf(
    WindowPreset.TODAY,
    WindowPreset.YESTERDAY,
    WindowPreset.LAST_7,
    WindowPreset.LAST_30,
    WindowPreset.ALL,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WindowSheet(
    current: WindowSelection,
    seasons: List<SeasonEntity>,
    boundaryHour: Int,
    onDismiss: () -> Unit,
    onPick: (WindowSelection) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.padding(bottom = ArcoSpacing.xl)) {
            Text(
                stringResource(R.string.home_window_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.sm),
            )
            fixedPresets.forEach { preset ->
                SheetRow(
                    label = stringResource(presetLabelRes(preset)),
                    selected = current.preset == preset,
                    onClick = { onPick(WindowSelection(preset)) },
                )
            }

            // §7.4：赛季唯一来源是官方公告流水线 ⇒ 无赛季数据时整区不渲染（不留「暂无赛季」占位）
            if (seasons.isNotEmpty()) {
                Text(
                    stringResource(R.string.home_window_season_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.sm),
                )
                // T9 §2.2：每赛季只一行（全程/游玩期两口径已合并），副文本 = 全程区间按游戏天取端点
                seasons.forEach { season ->
                    val start = season.wholeStart
                    val end = season.wholeEnd
                    val subtitle = if (start != null && end != null) {
                        stringResource(
                            R.string.home_window_range,
                            gameDay(start, boundaryHour).format(rangeDateFormatter),
                            gameDay(end, boundaryHour).format(rangeDateFormatter),
                        )
                    } else {
                        null
                    }
                    SheetRow(
                        label = season.name,
                        subtitle = subtitle,
                        selected = current.preset == WindowPreset.SEASON && current.seasonKey == season.seasonKey,
                        onClick = { onPick(WindowSelection(WindowPreset.SEASON, seasonKey = season.seasonKey)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetRow(label: String, subtitle: String? = null, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (selected) {
            Icon(
                Icons.Outlined.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

// ── 同步条件条（§8.3 状态表 2）────────────────────────────────────
@Composable
private fun ThinSyncProgress() {
    LinearProgressIndicator(
        modifier = Modifier.fillMaxWidth().height(2.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
    )
}

// ── 分区 A · 总览 ────────────────────────────────────────────────
@Composable
private fun StaleSyncCard(days: Int, onSyncNow: () -> Unit, onDismiss: () -> Unit) {
    Card(shape = RoundedCornerShape(12.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.home_stale_sync_body, days),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onSyncNow) {
                    Text(stringResource(R.string.home_stale_sync_action))
                }
            }
        }
    }
}

@Composable
private fun OverviewSection(summary: MatchStatsSummary) {
    SectionCard(R.string.home_section_overview) {
        Column(verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
            val kpis = listOf(
                stringResource(R.string.home_kpi_matches) to summary.matchCount.toString(),
                stringResource(R.string.home_kpi_win_rate) to formatWinRate(summary.winRate),
                stringResource(R.string.home_kpi_win_lose) to "${summary.win}/${summary.lose}",
                stringResource(R.string.home_kpi_net_wins) to formatSigned(summary.netWins),
                stringResource(R.string.home_kpi_avg_kda) to
                    formatAvgKda(summary.avgKill, summary.avgDeath, summary.avgAssist),
                stringResource(R.string.home_kpi_kda) to formatTwoDecimal(summary.kda),
            )
            kpis.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
                    row.forEach { (label, value) ->
                        KpiTile(label = label, value = value, modifier = Modifier.weight(1f))
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = ArcoSpacing.md))
        SegmentedBar(summary.win, summary.lose, summary.finished, summary.unfinished)
        Spacer(Modifier.height(ArcoSpacing.sm))
        // 图例：标签 + 计数 + 百分比（分母 = N，0% 照出）
        val legend = listOf(
            stringResource(R.string.result_win) to summary.win,
            stringResource(R.string.result_lose) to summary.lose,
            stringResource(R.string.result_finished) to summary.finished,
            stringResource(R.string.result_unfinished) to summary.unfinished,
        )
        legend.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.lg)) {
                row.forEach { (label, count) ->
                    LegendCell(label, count, formatShare(summary, count), Modifier.weight(1f))
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(ArcoSpacing.xs))
        }
        Spacer(Modifier.height(ArcoSpacing.sm))
        Text(
            stringResource(R.string.home_footnote_win_rate),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.home_footnote_avg_kda, summary.statsMatchCount),
            style = MaterialTheme.typography.bodySmall.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.home_footnote_four_states),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.home_footnote_kda_formula),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LegendCell(label: String, count: Int, share: String, modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.home_legend_item, label, count, share),
        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

// ── 分区 B · 趋势 ────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrendSection(buckets: List<TrendBucket>) {
    val metrics = TrendMetric.values()
    var selectedIndex by rememberSaveable { mutableStateOf(0) }
    SectionCard(R.string.home_section_trend) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            metrics.forEachIndexed { index, metric ->
                SegmentedButton(
                    selected = index == selectedIndex,
                    onClick = { selectedIndex = index },
                    shape = SegmentedButtonDefaults.itemShape(index, metrics.size),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        stringResource(metricLabelRes(metric)),
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        Spacer(Modifier.height(ArcoSpacing.md))
        val metric = metrics[selectedIndex.coerceIn(metrics.indices)]
        val empty: @Composable () -> Unit = ChartEmpty()
        when (metric) {
            TrendMetric.COUNTS -> BarChart(
                data = buckets.map { it.label to it.matchCount.toDouble() },
                emptyContent = empty,
            )

            // 胜率：固定 0–100% 域 + 95% Wilson 置信带（D6），50% 基准虚线
            TrendMetric.WIN_RATE -> LineChart(
                data = buckets.map { it.winRate },
                xLabels = buckets.map { it.label },
                fixedMin = 0.0,
                fixedMax = 1.0,
                yTicks = listOf(0.0, 0.25, 0.5, 0.75, 1.0),
                yLabel = { String.format(Locale.US, "%.0f%%", it * 100) },
                confidence = buckets.map { b ->
                    if (b.winCount + b.loseCount > 0) wilsonBounds(b.winCount, b.loseCount) else null
                },
                baseline = 0.5,
                emptyContent = empty,
            )

            // KDA：0 基 + niceTicks 定域，步长 <1 时标签走 1 位小数
            TrendMetric.KDA -> {
                val kmax = buckets.mapNotNull { it.kda }.maxOrNull()
                val kt = if (kmax != null) niceTicks(0.0, kmax) else listOf(0.0)
                LineChart(
                    data = buckets.map { it.kda },
                    xLabels = buckets.map { it.label },
                    fixedMin = 0.0,
                    fixedMax = kt.last(),
                    yTicks = kt,
                    yLabel = {
                        if (kt.size >= 2 && kt[1] - kt[0] < 1.0) String.format(Locale.US, "%.1f", it)
                        else String.format(Locale.US, "%.0f", it)
                    },
                    emptyContent = empty,
                )
            }
        }
    }
}

@StringRes
private fun metricLabelRes(metric: TrendMetric): Int = when (metric) {
    TrendMetric.COUNTS -> R.string.home_metric_counts
    TrendMetric.WIN_RATE -> R.string.home_metric_win_rate
    TrendMetric.KDA -> R.string.home_metric_kda
}

// ── 分区 C · 节奏（T9 §5：拆两张卡）────────────────────────────
@Composable
private fun RhythmSection(summary: MatchStatsSummary, currentHour: Int, timelineResults: List<String?>) {
    val hourAnchors = intArrayOf(0, 4, 8, 12, 16, 20, 24)
    SectionCard(R.string.home_active_hours) {
        ActivityHoursChart(
            counts = summary.hourCounts.toIntArray(),
            currentHour = currentHour,
            hourLabels = hourAnchors.map { stringResource(R.string.home_hour_label, it) },
            emptyContent = ChartEmpty(),
        )
    }
    SectionCard(R.string.home_result_flow) {
        ResultFlow(
            results = timelineResults,
            contentDescription = stringResource(R.string.home_timeline_desc, summary.matchCount),
        )
        Spacer(Modifier.height(ArcoSpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
            FlowLegend(R.string.result_win, "WIN")
            FlowLegend(R.string.result_lose, "LOSE")
            FlowLegend(R.string.result_finished, "FINISHED")
            FlowLegend(R.string.result_unfinished, "UNFINISHED")
        }
        Spacer(Modifier.height(ArcoSpacing.sm))
        Text(
            stringResource(R.string.home_timeline_desc, summary.matchCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(ArcoSpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
            StreakCell(
                R.string.home_streak_longest_win,
                summary.longestWinStreak?.toString() ?: EM_DASH,
                Modifier.weight(1f),
            )
            StreakCell(
                R.string.home_streak_longest_lose,
                summary.longestLoseStreak?.toString() ?: EM_DASH,
                Modifier.weight(1f),
            )
            StreakCell(
                modifier = Modifier.weight(1f),
                labelRes = when {
                    // §8.3.1：最新一局不是胜负局 ⇒ 显示「—」，不得显示 0、不得沿用更早的连段
                    summary.currentStreak == null -> R.string.home_streak_current_none
                    summary.currentStreak > 0 -> R.string.home_streak_current_win
                    else -> R.string.home_streak_current_lose
                },
                value = formatSigned(summary.currentStreak),
            )
        }
    }
}

// 走势图例：10dp 色块 + 文案，色与 ResultFlow 同源（resultColor）。
@Composable
private fun FlowLegend(@StringRes labelRes: Int, result: String) {
    val semantic = LocalSemanticColors.current
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(10.dp)
                .background(
                    resultColor(result, semantic.win, semantic.lose, scheme.onSurfaceVariant, scheme.outlineVariant),
                    RoundedCornerShape(2.dp),
                )
        )
        Spacer(Modifier.width(ArcoSpacing.xs))
        Text(
            stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun StreakCell(@StringRes labelRes: Int, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// ── 分区 D · 逐局记录 ────────────────────────────────────────────
@Composable
private fun DayHeader(day: LocalDate, count: Int) {
    val weekdays = stringArrayResource(R.array.weekday_short)
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = ArcoSpacing.sm),
    ) {
        Text(
            stringResource(
                R.string.home_day_header,
                day.format(dayLabelFormatter),
                weekdays[day.dayOfWeek.value - 1],
                count,
            ),
            style = MaterialTheme.typography.labelLarge.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MatchRow(entity: MatchEntity, expanded: Boolean, onToggle: () -> Unit) {
    val outcome = entity.toDomainMatch().outcome()
    val hasStats = entity.kill != null || entity.death != null || entity.assist != null
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = ArcoSpacing.md),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            ResultTag(entity.result, stringResource(resultLabelRes(outcome)))
            Text(
                formatClock(entity.playAt),
                style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
            )
            Spacer(Modifier.weight(1f))
            if (hasStats) {
                Text(
                    stringResource(
                        R.string.home_match_stats,
                        entity.kill?.toString() ?: EM_DASH,
                        entity.death?.toString() ?: EM_DASH,
                        entity.assist?.toString() ?: EM_DASH,
                    ),
                    style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                )
            } else {
                Text(
                    stringResource(R.string.home_match_stats, EM_DASH, EM_DASH, EM_DASH),
                    style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!hasStats) {
            // W-13：完成 / 未完成的局本来就没有 K/D/A ⇒「本局无战绩」，禁止写「解析失败 / 加载失败」
            Text(
                stringResource(R.string.home_no_stats),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = ArcoSpacing.xs),
            )
        }
        if (expanded) {
            Text(
                prettyRawKv(entity.rawKv),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = ArcoSpacing.sm)
                    .horizontalScroll(rememberScrollState()),
            )
        }
    }
}

@Composable
private fun resultLabelRes(outcome: MatchOutcome): Int = when (outcome) {
    MatchOutcome.WIN -> R.string.result_win
    MatchOutcome.LOSE -> R.string.result_lose
    MatchOutcome.FINISHED -> R.string.result_finished
    MatchOutcome.UNFINISHED -> R.string.result_unfinished
}

private data class DaySlice(val day: LocalDate, val count: Int, val rows: List<MatchEntity>)

/** 分页只截断到组内（表头仍显该日总局数 N，不谎报）。 */
private fun List<DayGroup>.sliceVisible(limit: Int): List<DaySlice> {
    val out = ArrayList<DaySlice>()
    var consumed = 0
    for (group in this) {
        if (consumed >= limit) break
        val take = minOf(limit - consumed, group.matches.size)
        out += DaySlice(group.day, group.count, group.matches.take(take))
        consumed += take
    }
    return out
}

// ── 空态 / 失败条（§8.3 状态表 3 / 4 / 5）─────────────────────────
@Composable
private fun SyncFailedCard(kind: FailureKind, onRetry: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(
            Modifier.padding(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
        ) {
            Text(
                stringResource(R.string.home_sync_offline_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                stringResource(
                    when (kind) {
                        FailureKind.Retryable -> R.string.sync_failed_retry
                        FailureKind.Format -> R.string.sync_failed_format
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_action_retry))
            }
        }
    }
}

@Composable
private fun NeverSyncedEmpty(onSync: () -> Unit) {
    EmptyStateBody(
        icon = Icons.Outlined.Inbox,
        title = stringResource(R.string.home_empty_never_title),
        body = stringResource(R.string.home_empty_never_body),
        actionLabel = stringResource(R.string.sync_button),
        onAction = onSync,
    )
}

@Composable
private fun WindowEmpty(window: TimeWindow, onChangeRange: () -> Unit) {
    EmptyStateBody(
        icon = Icons.Outlined.CalendarMonth,
        title = stringResource(R.string.home_empty_window_title),
        body = stringResource(
            R.string.home_window_range,
            window.from.format(rangeDateFormatter),
            window.to.format(rangeDateFormatter),
        ),
        actionLabel = stringResource(R.string.home_action_change_range),
        onAction = onChangeRange,
    )
}

@Composable
private fun EmptyStateBody(
    icon: ImageVector,
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodySmall.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        OutlinedButton(onClick = onAction) { Text(actionLabel) }
    }
}

// ── 壳件 ─────────────────────────────────────────────────────────
@Composable
private fun SectionCard(@StringRes titleRes: Int, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(Modifier.padding(ArcoSpacing.lg)) {
            Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(ArcoSpacing.md))
            content()
        }
    }
}

@Composable
private fun ChartEmpty(): @Composable () -> Unit = {
    Text(
        stringResource(R.string.home_chart_empty),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xl),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun FullscreenLoading(running: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = ArcoSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        if (running) CircularProgressIndicator() else LinearProgressIndicator()
        Text(
            stringResource(if (running) R.string.sync_running else R.string.home_loading_local),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

