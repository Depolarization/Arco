// 首页「游玩」（规格 §8.3）：单条 LazyColumn = 窗口条 + 同步条件条 + 四分区 A/B/C/D + 完整性脚注。
// 🔴 哑组件层（T3b）只收参数：本页负责全部文案（strings.xml 键）与展示格式化；
//    数字本体一律来自 HomeUiState.summary（§6.1 纯函数产物）或实体本身，本页不做任何统计计算。
// 🔴 同步只走 LocalSyncActions（Gate 层提供），本页不碰网络 / Orchestrator / AuthManager。
package com.gimw.arco.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Article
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import com.gimw.arco.ui.components.ArcoSectionCard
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
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val rangeDateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US)

/**
 * 宽屏断点：与导航壳的 `RAIL_BREAKPOINT`（Android / 桌面两处）**同值 840dp**。
 * 保持一致是为了避免「rail 已切宽屏、KPI 还是单列」的割裂观感。
 */
private val WIDE_BREAKPOINT = 840.dp

private const val MILLIS_PER_DAY = 86_400_000L

@Composable
fun HomeScreen(onOpenDetail: () -> Unit) {
    val current = LocalAccounts.current.firstOrNull { it.isCurrent }
    if (current == null) {
        // §8.3 态 6：登录失效由 Gate 跳墙，本页只留白，代码路径不得崩。
        Box(Modifier.fillMaxSize())
        return
    }
    val vm: HomeViewModel = viewModel(
        key = "home_${current.gameUid}",
        factory = HomeViewModel.factory(current.gameUid),
    )
    HomeContent(vm, onOpenDetail)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(vm: HomeViewModel, onOpenDetail: () -> Unit) {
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
        // 🔴 必须在进入 LazyColumn 之前读槽：`LazyListScope` 不是 @Composable 上下文，
        //    在 item 里读 CompositionLocal 会直接编译失败（@Composable invocations can only happen…）。
        val heatCard = LocalHeatCard.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            // 个人信息卡恒在最顶部（所有 SectionCard 之前）；首帧未到画等高骨架，
            // 保证顶部结构恒定（R9-c：原先 null 就整卡不画 ⇒ window_bar 顶到首项，看着像「顶部是时间区间」）
            item(key = "profile_card") {
                val card = state.profileCard
                if (card != null) ProfileCard(card) else ProfileCardSkeleton()
            }

            item(key = "window_bar") {
                WindowBar(state.selection, state.window, state.seasons, onClick = { sheetOpen = true })
            }

            // T5：奇域详情页入口（二级页，走 NavHost 路由；本页只给一行入口，不取任何详情数据）
            //
            // 🔴 2026-10-16 用户裁决：**暂时隐藏该入口**（不在本版本更新内容内，未来可能再加回）。
            //    ⇒ 只注释掉这一处 item 调用；DetailEntryRow()、NavHost 的 detail/{levelId} 路由、
            //       data/detail/ 数据层与 ui/screens/detail/ 全部**保留不删**。
            // 🔴 死代码纪律：后续任何「未使用符号」清理，**不得移除下述 DetailEntryRow /
            //      ROUTE_DETAIL / data.detail / ui.screens.detail 相关内容**——它们是本功能的
            //      完整实现，隐藏 ≠ 废弃。恢复方法 = 取消下面两行注释。
            // item(key = "detail_entry") {
            //     DetailEntryRow(onClick = onOpenDetail)
            // }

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
                    // 🔴 两张官方指标卡（2026-11-03 从「我的」页迁入并拆分）：页面最下方。
                    //    ① 只在「窗口内有数据」这一分支渲染 —— 空态（从未同步 / 窗口内无战绩）
                    //       不显示，保持空态页的引导性。
                    //    ② 顺序：热度趋势在上（主指标）、推荐率在下。
                    //    ③ 卡片本体在 :app，经注入槽进来；未注入（Windows 版）则整项不存在。
                    heatCard?.let { content ->
                        item(key = "heat") {
                            content(HeatCardKind.TREND, state.selection, state.window)
                        }
                        // 🔴 2026-11-03 用户裁决：推荐率卡片**暂时隐藏**（不在当版展示）。
                        //    实现全部保留、一行未删 —— 恢复只需取消下面两行注释：
                        //      · RateCard / HeatCardKind.RATE / MainActivity 的 when 分支
                        //      · strings 的 rate_* 文案
                        //      · domain/heat/RateSummary.kt 及其 8 条单测
                        // item(key = "rate") {
                        //     content(HeatCardKind.RATE, state.selection, state.window)
                        // }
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
                        stringResource(Res.string.account_uid, card.gameUid),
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
                            card.tierScore?.let { stringResource(Res.string.rank_hero_score, it) } ?: EM_DASH,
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
                    label = stringResource(Res.string.home_profile_total_time),
                    value = formatPlayTime(card.totalPlaySeconds),
                    modifier = Modifier.weight(1f),
                )
                ProfileStat(
                    label = stringResource(Res.string.home_profile_total_matches),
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

// ── 个人信息卡骨架（首帧 profileCard == null 时的等高占位，R9-c）────
/**
 * 🔴 与 [ProfileCard] 逐层同构，且每个文本行用同款 style 的不可见 Text 撑高 ⇒ 骨架与真实卡**等高**：
 *    数据到达瞬间只换内容、不改高度（否则等于把「首项缺失」换成「高度跳变」）。
 */
@Composable
private fun ProfileCardSkeleton() {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(Modifier.padding(ArcoSpacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(ProfileAvatarSize)
                        .background(SkeletonBarColor(), CircleShape),
                )
                Column(Modifier.weight(1f).padding(start = ArcoSpacing.md)) {
                    SkeletonBar(
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth(0.40f),
                    )
                    SkeletonBar(
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        modifier = Modifier.fillMaxWidth(0.30f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(ProfileBadgeSize)
                            .background(SkeletonBarColor(), RoundedCornerShape(4.dp)),
                    )
                    Spacer(Modifier.width(ArcoSpacing.sm))
                    Column(horizontalAlignment = Alignment.Start) {
                        SkeletonBar(
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.width(64.dp),
                        )
                        SkeletonBar(
                            style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                            modifier = Modifier.width(52.dp),
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = ArcoSpacing.md))
            Row(modifier = Modifier.fillMaxWidth()) {
                SkeletonStat(
                    modifier = Modifier.weight(1f),
                    labelFraction = 0.35f,
                    valueFraction = 0.25f,
                )
                SkeletonStat(
                    modifier = Modifier.weight(1f),
                    labelFraction = 0.30f,
                    valueFraction = 0.22f,
                )
            }
        }
    }
}

/** 与 [ProfileStat] 同构（labelMedium + spacedBy(xs) + titleMedium），两行文本换成灰条。 */
@Composable
private fun SkeletonStat(
    modifier: Modifier = Modifier,
    labelFraction: Float,
    valueFraction: Float,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.xs),
    ) {
        SkeletonBar(
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.fillMaxWidth(labelFraction),
        )
        SkeletonBar(
            style = MaterialTheme.typography.titleMedium.tabularNumbers(),
            modifier = Modifier.fillMaxWidth(valueFraction),
        )
    }
}

/** 灰条：同款 style 的单行不可见文本负责撑高，底色铺成圆角矩形；宽度由调用方 modifier 给。 */
@Composable
private fun SkeletonBar(style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text = SkeletonPlaceholderText,
        style = style,
        color = Color.Transparent,
        maxLines = 1,
        modifier = modifier.background(SkeletonBarColor(), RoundedCornerShape(4.dp)),
    )
}

@Composable
private fun SkeletonBarColor(): Color =
    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)

/** 必须非空才占得到一行高；配 Color.Transparent 后视觉上就是一条纯灰条。 */
private const val SkeletonPlaceholderText = "　　　　"

@Composable
private fun formatPlayTime(seconds: Long?): String {
    val parts = playTimePartsOf(seconds) ?: return EM_DASH
    return stringResource(
        if (parts.inHours) Res.string.home_profile_hours else Res.string.home_profile_minutes,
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
                        Res.string.home_window_range,
                        window.from.format(rangeDateFormatter),
                        window.to.format(rangeDateFormatter),
                    ),
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = stringResource(Res.string.home_window_sheet_title),
            )
        }
    }
}

// ── 奇域详情页入口（T5：一行，点击走 NavHost 的 detail/{levelId} 二级路由）──
@Composable
private fun DetailEntryRow(onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(ArcoShapes.card),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Article,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = ArcoSpacing.sm),
            )
            Text(
                stringResource(Res.string.home_entry_detail),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.ExpandMore, contentDescription = null)
        }
    }
}


private fun presetLabelRes(preset: WindowPreset): StringResource = when (preset) {
    WindowPreset.TODAY -> Res.string.home_preset_today
    WindowPreset.YESTERDAY -> Res.string.home_preset_yesterday
    WindowPreset.LAST_7 -> Res.string.home_preset_last7
    WindowPreset.LAST_30 -> Res.string.home_preset_last30
    WindowPreset.ALL -> Res.string.home_preset_all
    // 赛季行的正式文案就是赛季名本身（T9 §2.2）；这里只是所选赛季已不在库里的兜底
    WindowPreset.SEASON -> Res.string.home_preset_season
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
                stringResource(Res.string.home_window_sheet_title),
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
                    stringResource(Res.string.home_window_season_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.sm),
                )
                // T9 §2.2：每赛季只一行（全程/游玩期两口径已合并），副文本 = 全程区间按游戏天取端点
                // 🔴 2026-11-03 用户裁决：赛季按时间**倒序**，越新的越靠上。
                //    不能直接吃 DAO 的 `ORDER BY capturedAt DESC` —— capturedAt 是**采集时间**，
                //    补录（manual_seed）与自动采集混在一起时顺序会乱；排序键必须是赛季自身的起点。
                //    边界全缺（null）的沉到最后：不猜它属于哪一年。
                seasons
                    .sortedWith(compareByDescending(nullsLast()) { it.wholeStart ?: it.playStart })
                    .forEach { season ->
                    val start = season.wholeStart
                    val end = season.wholeEnd
                    val subtitle = if (start != null && end != null) {
                        stringResource(
                            Res.string.home_window_range,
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
                    stringResource(Res.string.home_stale_sync_body, days),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(Res.string.action_cancel),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onSyncNow) {
                    Text(stringResource(Res.string.home_stale_sync_action))
                }
            }
        }
    }
}

@Composable
private fun OverviewSection(summary: MatchStatsSummary, ignoreFinished: Boolean) {
    ArcoSectionCard(Res.string.home_section_overview) {
        Column(verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
            // T9 §3：8 格 2 列；最长连胜/连败由节奏区迁入。
            // 🔴 2026-10-26：胜负拆成两格（原来一格里放「胜/负」两个数字），并把「当前连胜/连败」
            //    移出网格（改挂在「对局走势」卡脚注）。格数仍为 8 ⇒ 总高度不变。
            //    原因：半宽瓦片在 320dp 窄屏 + 大字体下（三位数已成问题，四位数必然）装不下组合串，
            //    Text 无 overflow 策略时会被截断——数字绝不允许被截断。
            // 🔴 2026-10-26 二次调整（用户裁决）：净胜挪到最长连败之后、KDA 之前 ⇒ 最长连胜与
            //    最长连败位于同一行；「当前连胜/连败」脚注一并移除（无需此文）。
            val kpis = listOf(
                stringResource(Res.string.home_kpi_matches) to summary.matchCount.toString(),
                stringResource(Res.string.home_kpi_win_rate) to formatWinRate(summary.winRate),
                stringResource(Res.string.home_kpi_wins) to summary.win.toString(),
                stringResource(Res.string.home_kpi_losses) to summary.lose.toString(),
                stringResource(Res.string.home_streak_longest_win) to
                    (summary.longestWinStreak?.toString() ?: EM_DASH),
                stringResource(Res.string.home_streak_longest_lose) to
                    (summary.longestLoseStreak?.toString() ?: EM_DASH),
                stringResource(Res.string.home_kpi_net_wins) to formatSigned(summary.netWins),
                stringResource(Res.string.home_kpi_kda) to formatTwoDecimal(summary.kda),
            )
            kpis.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
                    row.forEach { (label, value) ->
                        KpiTile(label = label, value = value, modifier = Modifier.weight(1f))
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            // 总 K/D/A：仅计有战绩（胜负）局的 Σ；场均 K/D/A。
            // 🔴 2026-10-17 用户裁决：宽屏（≥840dp，与导航壳 RAIL_BREAKPOINT 同值）把这两块**并成一行两列**，
            //    与上方 8 格网格同款；窄屏维持各占一整行（数字长，挤两列会截断）。
            BoxWithConstraints {
                if (maxWidth >= WIDE_BREAKPOINT) {
                    Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
                        KpiTile(
                            label = stringResource(Res.string.home_kpi_total_kda),
                            value = "${summary.totalKill}/${summary.totalDeath}/${summary.totalAssist}",
                            modifier = Modifier.weight(1f),
                        )
                        KpiTile(
                            label = stringResource(Res.string.home_kpi_avg_kda),
                            value = formatAvgKda(summary.avgKill, summary.avgDeath, summary.avgAssist),
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
                        KpiTile(
                            label = stringResource(Res.string.home_kpi_total_kda),
                            value = "${summary.totalKill}/${summary.totalDeath}/${summary.totalAssist}",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        KpiTile(
                            label = stringResource(Res.string.home_kpi_avg_kda),
                            value = formatAvgKda(summary.avgKill, summary.avgDeath, summary.avgAssist),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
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
            add(stringResource(Res.string.result_win) to summary.win)
            add(stringResource(Res.string.result_lose) to summary.lose)
            if (!ignoreFinished) add(stringResource(Res.string.result_finished) to summary.finished)
            add(stringResource(Res.string.result_unfinished) to summary.unfinished)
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
        stringResource(Res.string.home_legend_item, label, count, share),
        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

// ── 分区 B · 趋势 ────────────────────────────────────────────────
@Composable
private fun TrendSection(buckets: List<TrendBucket>) {
    // R5-b（2026-10-13 用户裁决）：三图各自成卡 ⇒ 无共容器、无 tab；每图按自身 Y 标签自测左沟，
    // KDA（"15"）与场次（"40"）同档，胜率（"100%"）最宽。域/刻度/置信带/基准线参数逐字保留。
    val empty: @Composable () -> Unit = ChartEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
        ArcoSectionCard(Res.string.home_metric_counts) {
            BarChart(
                data = buckets.map { it.label to it.matchCount.toDouble() },
                contentDescription = stringResource(Res.string.home_metric_counts),
                emptyContent = empty,
            )
        }

        // 胜率：固定 0–100% 域 + 95% Wilson 置信带（D6），50% 基准虚线
        ArcoSectionCard(Res.string.home_metric_win_rate) {
            LineChart(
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
                contentDescription = stringResource(Res.string.home_metric_win_rate),
                emptyContent = empty,
            )
        }

        // KDA：0 基 + niceTicks 定域，步长 <1 时标签走 1 位小数
        ArcoSectionCard(Res.string.home_metric_kda) {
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
                contentDescription = stringResource(Res.string.home_metric_kda),
                emptyContent = empty,
            )
        }
    }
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
        ArcoSectionCard(Res.string.home_active_hours) {
            ActivityHoursChart(
                counts = summary.hourCounts.toIntArray(),
                currentHour = currentHour,
                hourLabels = hourAnchors.map { stringResource(Res.string.home_hour_label, it) },
                contentDescription = stringResource(Res.string.home_active_hours),
                emptyContent = ChartEmpty(),
            )
        }
        ArcoSectionCard(Res.string.home_result_flow) {
            ResultFlow(
                results = timelineResults,
                contentDescription = stringResource(Res.string.home_timeline_desc, summary.matchCount),
            )
            Spacer(Modifier.height(ArcoSpacing.md))
            // R-06：FINISHED 图例随开关隐藏；timelineResults 已由 VM 过滤，此处不再过滤。
            Row(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
                FlowLegend(Res.string.result_win, "WIN")
                FlowLegend(Res.string.result_lose, "LOSE")
                if (!ignoreFinished) FlowLegend(Res.string.result_finished, "FINISHED")
                FlowLegend(Res.string.result_unfinished, "UNFINISHED")
            }
            // 🔴 2026-11-03 用户裁决：移除「共 N 局」文本 —— 与总览区块的总局数语义重复。
            //    无障碍描述（上面的 contentDescription）仍带局数，不影响读屏。
        }
    }
}

// 走势图例：10dp 色块 + 文案，色与 ResultFlow 同源（resultColor）。
@Composable
private fun FlowLegend(labelRes: StringResource, result: String) {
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
                stringResource(Res.string.home_sync_offline_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                stringResource(
                    when (kind) {
                        FailureKind.Retryable -> Res.string.sync_failed_retry
                        FailureKind.Format -> Res.string.sync_failed_format
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.home_action_retry))
            }
        }
    }
}

@Composable
private fun NeverSyncedEmpty(onSync: () -> Unit) {
    EmptyStateBody(
        icon = Icons.Outlined.Inbox,
        title = stringResource(Res.string.home_empty_never_title),
        body = stringResource(Res.string.home_empty_never_body),
        actionLabel = stringResource(Res.string.sync_button),
        onAction = onSync,
    )
}

@Composable
private fun WindowEmpty(window: TimeWindow, onChangeRange: () -> Unit) {
    EmptyStateBody(
        icon = Icons.Outlined.CalendarMonth,
        title = stringResource(Res.string.home_empty_window_title),
        body = stringResource(
            Res.string.home_window_range,
            window.from.format(rangeDateFormatter),
            window.to.format(rangeDateFormatter),
        ),
        actionLabel = stringResource(Res.string.home_action_change_range),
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
private fun ChartEmpty(): @Composable () -> Unit = {
    Text(
        stringResource(Res.string.home_chart_empty),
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
            stringResource(if (running) Res.string.sync_running else Res.string.home_loading_local),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

