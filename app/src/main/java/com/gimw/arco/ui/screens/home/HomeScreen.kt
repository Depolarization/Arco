// 首页「游玩」（规格 §8.3）：单条 LazyColumn = 窗口条 + 同步条件条 + 四分区 A/B/C/D + 完整性脚注。
// 🔴 哑组件层（T3b）只收参数：本页负责全部文案（strings.xml 键）与展示格式化；
//    数字本体一律来自 HomeUiState.summary（§6.1 纯函数产物）或实体本身，本页不做任何统计计算。
// 🔴 同步只走 LocalSyncActions（Gate 层提供），本页不碰网络 / Orchestrator / AuthManager。
package com.gimw.arco.ui.screens.home

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.R
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.window.WindowPreset
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.data.window.isSeasonPreset
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.stats.MatchStatsSummary
import com.gimw.arco.domain.stats.summarize
import com.gimw.arco.domain.time.gameDay
import com.gimw.arco.domain.util.niceTicks
import com.gimw.arco.domain.util.wilsonBounds
import com.gimw.arco.ui.components.ActivityHoursChart
import com.gimw.arco.ui.components.ArcoAvatar
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.BarChart
import com.gimw.arco.ui.components.KpiTile
import com.gimw.arco.ui.components.LineChart
import com.gimw.arco.ui.components.RankBadge
import com.gimw.arco.ui.components.ResultFlow
import com.gimw.arco.ui.components.SegmentedBar
import com.gimw.arco.ui.components.resultColor
import com.gimw.arco.ui.components.tabularNumbers
import com.gimw.arco.ui.components.tierNameOf
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.sync.FailureKind
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
import com.gimw.arco.ui.theme.LocalSemanticColors
import java.time.format.DateTimeFormatter
import java.util.Locale

private val rangeDateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US)

private const val MILLIS_PER_DAY = 86_400_000L

/**
 * 胜率刻度标签固定集（与 TrendSection 胜率图 yTicks 一一对应，%.0f%% 格式）。
 * 用于预算趋势区三张图的公共左沟宽度：它是三个指标里最宽的 Y 标签集，
 * 以其最宽项（"100%"）定沟宽 ⇒ 三图 plotL 严格一致、且任何图都不会被裁切。
 */
private val WIN_RATE_TICK_LABELS = listOf("0%", "25%", "50%", "75%", "100%")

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
    val ignoreFinished by vm.ignoreFinished.collectAsStateWithLifecycle()
    val syncState = LocalSyncState.current
    val syncActions = LocalSyncActions.current
    var sheetOpen by rememberSaveable { mutableStateOf(false) }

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
            // 个人信息卡恒在最顶部（所有 SectionCard 之前）；首帧未到就整卡不画，免得画一排「—」
            state.profileCard?.let { card ->
                item(key = "profile_card") { ProfileCard(card) }
            }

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
                    item(key = "section_a") { OverviewSection(summary, ignoreFinished) }
                    item(key = "section_b") { TrendSection(state.buckets) }
                    item(key = "section_c") {
                        RhythmSection(summary, state.currentHour, state.timelineResults, ignoreFinished)
                    }
                }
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

// ── 个人信息卡（顶部：官方权威量 + 当前赛季段位身份）──────────────
private val ProfileAvatarSize = 56.dp
/** 与右侧两行文本等高（titleSmall 20dp + bodySmall 16dp）= 36dp。 */
private val ProfileBadgeSize = 36.dp

@Composable
private fun ProfileCard(card: HomeProfileCard) {
    val rank = card.rank
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(Modifier.padding(ArcoSpacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArcoAvatar(card.avatarType, card.avatarThumbKey, size = ProfileAvatarSize)
                Column(Modifier.weight(1f).padding(start = ArcoSpacing.md)) {
                    // 昵称缺失时按既有口径退回 UID 本身（逐局记录页 peer 同一处理）
                    Text(
                        card.nickname ?: card.gameUid,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.account_uid, card.gameUid),
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                // F2 项3.1：段位小徽章移到 段位名/分数 两行文本的左边（徽章 | 文本堆）。
                // F2.1（2026-10-12 用户实测）：文本堆改左对齐——右对齐时两行右端参差、
                //    与徽章间距视觉失衡；左对齐后两行左缘齐整、紧跟徽章。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    rank?.let {
                        RankBadge(tier = it.tier, size = ProfileBadgeSize)
                        Spacer(Modifier.width(ArcoSpacing.sm))
                    }
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            rank?.let { tierNameOf(it.tier) } ?: EM_DASH,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                        )
                        Text(
                            card.tierScore?.let { stringResource(R.string.rank_hero_score, it) } ?: EM_DASH,
                            style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = ArcoSpacing.md))
            // F2 项3.2：底部两统计照 GIGI ProfileCard 版式——Row 内两个 weight(1f) 的
            // 上 label 下 value Column，左缘对齐、不缩进（GIGI HomeRoute ScoreItem 同构）
            Row(modifier = Modifier.fillMaxWidth()) {
                ProfileStat(
                    label = stringResource(R.string.home_profile_total_time),
                    value = formatPlayTime(card.totalPlaySeconds),
                    modifier = Modifier.weight(1f),
                )
                ProfileStat(
                    label = stringResource(R.string.home_profile_total_matches),
                    value = card.officialMatchCount?.toString() ?: EM_DASH,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ProfileStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.xs),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.tabularNumbers(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun formatPlayTime(seconds: Long?): String {
    val parts = playTimePartsOf(seconds) ?: return EM_DASH
    return stringResource(
        if (parts.inHours) R.string.home_profile_hours else R.string.home_profile_minutes,
        parts.amount,
    )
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
            .semantics {
                this.selected = selected
                role = Role.RadioButton
            }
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
private fun StaleSyncCard(days: Int, onSyncNow: () -> Unit, onDismiss: () -> Unit) {
    Card(shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(modifier = Modifier.padding(ArcoSpacing.lg)) {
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
private fun OverviewSection(summary: MatchStatsSummary, ignoreFinished: Boolean) {
    SectionCard(R.string.home_section_overview) {
        Column(verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
            // T9 §3：8 格 2 列；最长连胜/连败、当前连胜由节奏区迁入
            val currentStreakLabel = when {
                summary.currentStreak == null -> R.string.home_streak_current_none
                summary.currentStreak > 0 -> R.string.home_streak_current_win
                else -> R.string.home_streak_current_lose
            }
            val kpis = listOf(
                stringResource(R.string.home_kpi_matches) to summary.matchCount.toString(),
                stringResource(R.string.home_kpi_win_rate) to formatWinRate(summary.winRate),
                stringResource(R.string.home_kpi_win_lose) to "${summary.win}/${summary.lose}",
                stringResource(R.string.home_kpi_net_wins) to formatSigned(summary.netWins),
                stringResource(R.string.home_streak_longest_win) to
                    (summary.longestWinStreak?.toString() ?: EM_DASH),
                stringResource(R.string.home_streak_longest_lose) to
                    (summary.longestLoseStreak?.toString() ?: EM_DASH),
                stringResource(currentStreakLabel) to formatSigned(summary.currentStreak),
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
            // 总 K/D/A：仅计有战绩（胜负）局的 Σ
            KpiTile(
                label = stringResource(R.string.home_kpi_total_kda),
                value = "${summary.totalKill}/${summary.totalDeath}/${summary.totalAssist}",
                modifier = Modifier.fillMaxWidth(),
            )
            // 场均 K/D/A
            KpiTile(
                label = stringResource(R.string.home_kpi_avg_kda),
                value = formatAvgKda(summary.avgKill, summary.avgDeath, summary.avgAssist),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider(Modifier.padding(vertical = ArcoSpacing.md))
        // R-06：忽略完成对局时，完成段传 0（条上不出现）；统计 summary 已是过滤后口径。
        SegmentedBar(
            summary.win,
            summary.lose,
            if (ignoreFinished) 0 else summary.finished,
            summary.unfinished,
        )
        Spacer(Modifier.height(ArcoSpacing.sm))
        // 图例：标签 + 计数 + 百分比（分母 = N，0% 照出）；忽略完成对局时整行不渲染，chunked(2) 自然重排。
        val legend = buildList {
            add(stringResource(R.string.result_win) to summary.win)
            add(stringResource(R.string.result_lose) to summary.lose)
            if (!ignoreFinished) add(stringResource(R.string.result_finished) to summary.finished)
            add(stringResource(R.string.result_unfinished) to summary.unfinished)
        }
        legend.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.lg)) {
                row.forEach { (label, count) ->
                    LegendCell(label, count, formatShare(summary, count), Modifier.weight(1f))
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(ArcoSpacing.xs))
        }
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
    // 🔴 公共左沟（2026-10-13）：仅对齐胜率与 KDA 两张折线图（两者 Y 标签都是数字刻度，
    //    最宽的是胜率固定集 "100%"）。取其最宽 + 6dp 作为两图 plotL 下界 ⇒ 切换指标绘图区零跳变。
    //    🔴 柱图（场次）不参与：实测强推公共左沟把场次绘图区左缘右移 ~120px、偏差更大，
    //    用户裁决场次保留旧设计（自测左沟）——见 ArcoCharts.kt BarChart 回退注释。
    val gutterMeasurer = rememberTextMeasurer()
    val gutterLabelStyle = MaterialTheme.typography.labelSmall.tabularNumbers()
    val yGutterFloorPx = with(gutterMeasurer) {
        WIN_RATE_TICK_LABELS.maxOf { lbl ->
            measure(lbl, gutterLabelStyle).size.width
        } + with(LocalDensity.current) { 6.dp.toPx() }
    }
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
                contentDescription = stringResource(R.string.home_section_trend),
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
                contentDescription = stringResource(R.string.home_section_trend),
                emptyContent = empty,
                yGutterFloorPx = yGutterFloorPx,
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
                    contentDescription = stringResource(R.string.home_section_trend),
                    emptyContent = empty,
                    yGutterFloorPx = yGutterFloorPx,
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
private fun RhythmSection(
    summary: MatchStatsSummary,
    currentHour: Int,
    timelineResults: List<String?>,
    ignoreFinished: Boolean,
) {
    val hourAnchors = intArrayOf(0, 4, 8, 12, 16, 20)
    Column(verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
        SectionCard(R.string.home_active_hours) {
            ActivityHoursChart(
                counts = summary.hourCounts.toIntArray(),
                currentHour = currentHour,
                hourLabels = hourAnchors.map { stringResource(R.string.home_hour_label, it) },
                contentDescription = stringResource(R.string.home_active_hours),
                emptyContent = ChartEmpty(),
            )
        }
        SectionCard(R.string.home_result_flow) {
            ResultFlow(
                results = timelineResults,
                contentDescription = stringResource(R.string.home_timeline_desc, summary.matchCount),
            )
            Spacer(Modifier.height(ArcoSpacing.md))
            // R-06：FINISHED 图例随开关隐藏；timelineResults 已由 VM 过滤，此处不再过滤。
            Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
                FlowLegend(R.string.result_win, "WIN")
                FlowLegend(R.string.result_lose, "LOSE")
                if (!ignoreFinished) FlowLegend(R.string.result_finished, "FINISHED")
                FlowLegend(R.string.result_unfinished, "UNFINISHED")
            }
            Spacer(Modifier.height(ArcoSpacing.sm))
            Text(
                stringResource(R.string.home_timeline_desc, summary.matchCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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

