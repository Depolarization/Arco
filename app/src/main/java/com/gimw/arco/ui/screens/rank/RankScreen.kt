// 段位页（UI 设计 §3～§5）：单页滚动 = 英雄区 → 距下一星 → 3 张指标小卡 → 历届赛季。
// 🔴 加载态只用下拉圆圈（PullToRefreshBox），本页不存在任何横向「同步进度条」；「距下一星」的分数条是永久展示 UI（§5.3）。
// 🔴 本页零统计计算：数值全部来自 [RankUiState]（RankContract 纯函数产物）；分数→段位一律走 domain/rank 的 locate。
package com.gimw.arco.ui.screens.rank

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.R
import com.gimw.arco.domain.rank.RankTables
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.tabularNumbers
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
import com.gimw.arco.ui.theme.LocalSemanticColors

private const val EM_DASH = "—"
private const val SECONDS_PER_HOUR = 3600L
private const val SECONDS_PER_DAY = 86_400L

private val HeroBadgeSize = 160.dp
private val HistoryBadgeSize = 24.dp

/**
 * 档位色（§3.4）：只用于段位名 / 进度条 / 徽章旁强调，不铺大面积底色（§6）。
 * 新星、中坚、宗师三档官方 `tier_color` 未取到，色值由图标像素反推，属近似值。
 */
private val TierColors: List<Color> = listOf(
    Color(0xFF6F9AFF), // 初程
    Color(0xFF3E7AD9), // 新星（近似）
    Color(0xFFB0475A), // 中坚（近似）
    Color(0xFFFF954A), // 菁英
    Color(0xFFC7593E), // 宗师（近似）
    Color(0xFFA36AFF), // 巨匠
    Color(0xFFDD54DD), // 传奇
)

private fun tierColorOf(tier: Int): Color = TierColors.getOrNull(tier) ?: Color.Unspecified

private fun tierNameOf(tier: Int): String = RankTables.TIER_NAME.getOrNull(tier) ?: EM_DASH

@Composable
fun RankScreen() {
    val app = LocalContext.current.applicationContext as Application
    val current = LocalAccounts.current.firstOrNull { it.isCurrent }
    if (current == null) {
        // 登录失效由 Gate 跳墙，本页只留白（与其他页同一处理）
        Box(Modifier.fillMaxSize())
        return
    }
    val vm: RankViewModel = viewModel(
        key = "rank_${current.gameUid}",
        factory = RankViewModel.factory(app, current.gameUid),
    )
    RankContent(vm)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RankContent(vm: RankViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val syncState = LocalSyncState.current
    val syncActions = LocalSyncActions.current

    PullToRefreshBox(
        isRefreshing = syncState is SyncUiState.Running,
        onRefresh = { syncActions.syncNow() },
        state = rememberPullToRefreshState(),
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = centeredMaxWidth().fillMaxSize(),
            contentPadding = PaddingValues(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            when {
                // 首帧本地未到（§4）
                !state.ready -> item(key = "first_load") { LoadingBody() }

                // 0 场空态：不预支赛季初分身份
                !state.hasRecord -> item(key = "empty") { EmptyBody() }

                else -> {
                    item(key = "hero") { HeroCard(state.hero) }
                    state.nextStar?.let { next -> item(key = "next_star") { NextStarCard(next) } }
                    item(key = "metrics") { MetricsRow(state) }
                    item(key = "history") { HistoryCard(state.history) }
                }
            }
        }
    }
}

// ── 区块 1 · 英雄区（§3.1）──────────────────────────────────
@Composable
private fun HeroCard(hero: RankHero?) {
    val rank = hero?.rank
    Card(shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.xs),
        ) {
            rank?.let {
                Image(
                    painter = painterResource(id = heroBadgeResOf(it.tier)),
                    contentDescription = null,
                    modifier = Modifier.size(HeroBadgeSize),
                )
            }
            Text(
                text = rank?.let { stringResource(R.string.rank_hero_tier_star, tierNameOf(it.tier), it.star) } ?: EM_DASH,
                style = MaterialTheme.typography.titleLarge,
                color = rank?.let { tierColorOf(it.tier) } ?: Color.Unspecified,
                textAlign = TextAlign.Center,
            )
            Text(
                text = hero?.score?.let { stringResource(R.string.rank_hero_score, it) } ?: EM_DASH,
                style = MaterialTheme.typography.headlineMedium.tabularNumbers(),
            )
            heroMetaText(hero)?.let { meta ->
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 小字「赛季名 · 版本 · 距赛季结束 N 天」：缺失片段整段省略，全无则整行不出现（§3.1/§4）。 */
@Composable
private fun heroMetaText(hero: RankHero?): String? {
    val parts = buildList {
        hero?.seasonName?.let { add(it) }
        hero?.versionLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
        hero?.seasonLeftSeconds?.let { add(stringResource(R.string.rank_season_left, seasonLeftValueText(it))) }
    }
    return if (parts.isEmpty()) null else parts.joinToString(separator = " · ")
}

// ≥1 天显示「N 天」，不足 1 天显示「N 小时」（§3.1）；过期/异常值钳到 0，不编造。
@Composable
private fun seasonLeftValueText(leftSeconds: Long): String {
    val seconds = leftSeconds.coerceAtLeast(0L)
    return if (seconds >= SECONDS_PER_DAY) {
        stringResource(R.string.rank_season_left_days, seconds / SECONDS_PER_DAY)
    } else {
        stringResource(R.string.rank_season_left_hours, seconds / SECONDS_PER_HOUR)
    }
}

// ── 区块 2 · 距下一星（§3.2）───────────────────────────────
@Composable
private fun NextStarCard(next: RankNextStar) {
    Card(shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
        ) {
            if (next.atCap) {
                Text(
                    text = stringResource(R.string.rank_cap_reached),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                val color = tierColorOf(next.tier)
                LinearProgressIndicator(
                    progress = { next.fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = color,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                val target = next.target
                val remaining = next.remainingScore
                Text(
                    text = if (target != null && remaining != null) {
                        stringResource(R.string.rank_next_star, tierNameOf(target.tier), target.star, remaining)
                    } else {
                        EM_DASH
                    },
                    style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                )
            }
        }
    }
}

// ── 区块 3 · 指标小卡（§3.3）───────────────────────────────
@Composable
private fun MetricsRow(state: RankUiState) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalSemanticColors.current
    val best = state.bestRank
    val delta = state.seasonDelta
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        MetricTile(
            label = stringResource(R.string.rank_metric_best),
            value = best?.let { stringResource(R.string.rank_hero_tier_star, tierNameOf(it.tier), it.star) } ?: EM_DASH,
            valueColor = best?.let { tierColorOf(it.tier) } ?: scheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        MetricTile(
            label = stringResource(R.string.rank_metric_streak),
            value = state.longestWinStreak?.let { stringResource(R.string.rank_metric_streak_value, it) } ?: EM_DASH,
            valueColor = scheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        MetricTile(
            label = stringResource(R.string.rank_metric_delta),
            value = when {
                delta == null -> EM_DASH
                delta > 0 -> stringResource(R.string.rank_delta_up, delta)
                delta < 0 -> stringResource(R.string.rank_delta_down, -delta)
                else -> stringResource(R.string.rank_delta_flat, delta)
            },
            valueColor = when {
                delta == null || delta == 0L -> scheme.onSurface
                delta > 0 -> semantic.win
                else -> semantic.lose
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Card(shape = RoundedCornerShape(ArcoShapes.card), modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.xs),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.tabularNumbers(),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ── 区块 4 · 历届赛季（§3.4）───────────────────────────────
@Composable
private fun HistoryCard(history: List<RankHistoryEntry>) {
    if (history.isEmpty()) return
    Card(shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            Text(stringResource(R.string.rank_history_title), style = MaterialTheme.typography.titleMedium)
            history.forEach { entry -> HistoryRow(entry) }
        }
    }
}

@Composable
private fun HistoryRow(entry: RankHistoryEntry) {
    val left = listOfNotNull(entry.seasonName, entry.versionLabel?.takeIf { it.isNotBlank() })
        .joinToString(separator = " ")
        .ifBlank { EM_DASH }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
    ) {
        Image(
            painter = painterResource(id = rankBadgeResOf(entry.rank.tier)),
            contentDescription = null,
            modifier = Modifier.size(HistoryBadgeSize),
        )
        Text(
            text = left,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.rank_hero_tier_star, tierNameOf(entry.rank.tier), entry.rank.star),
            style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
            color = tierColorOf(entry.rank.tier),
            maxLines = 1,
        )
        Text(
            text = stringResource(R.string.rank_history_score, entry.endScore),
            style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

// ── 空态 / 加载态（§4）─────────────────────────────────────
@Composable
private fun EmptyBody() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        Icon(
            imageVector = Icons.Outlined.WorkspacePremium,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.size(48.dp),
        )
        Text(
            text = stringResource(R.string.rank_empty_no_record),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LoadingBody() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = ArcoSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(R.string.home_loading_local),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ── 徽章资源映射：英雄区用大卡图、历届行用主图；tier 由 locate 产出（0..6 全覆盖）──
private fun heroBadgeResOf(tier: Int): Int = when (RankTables.TIER_KEY_EN.getOrNull(tier)) {
    "nova" -> R.drawable.rank_card_nova
    "backbone" -> R.drawable.rank_card_backbone
    "elite" -> R.drawable.rank_card_elite
    "grandmaster" -> R.drawable.rank_card_grandmaster
    "master" -> R.drawable.rank_card_master
    "legend" -> R.drawable.rank_card_legend
    else -> R.drawable.rank_card_rookie
}

private fun rankBadgeResOf(tier: Int): Int = when (RankTables.TIER_KEY_EN.getOrNull(tier)) {
    "nova" -> R.drawable.rank_badge_nova
    "backbone" -> R.drawable.rank_badge_backbone
    "elite" -> R.drawable.rank_badge_elite
    "grandmaster" -> R.drawable.rank_badge_grandmaster
    "master" -> R.drawable.rank_badge_master
    "legend" -> R.drawable.rank_badge_legend
    else -> R.drawable.rank_badge_rookie
}

/** 宽屏（≥600dp）把内容宽度夹到 600dp，窄页满宽（与其他页一致）。 */
@Composable
private fun centeredMaxWidth(): Modifier =
    if (LocalConfiguration.current.screenWidthDp >= 600) {
        Modifier.fillMaxWidth().widthIn(max = 600.dp)
    } else {
        Modifier.fillMaxWidth()
    }
