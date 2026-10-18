// 端外天梯展示页（设计 §2.2）：赛季选择器 + 榜单列表。视觉与段位页同一套（Card / 空态 / 加载态 / 宽屏 600dp 夹宽）。
// 🔴 下拉刷新只重拉榜单（[LadderViewModel.refresh]），**不触发战绩同步**——与首页那枚刷新不是一回事。
// 🔴 榜单只展示 game_uid（决议：仅 UID）；段位名与星一律走 `domain/rank.locate` 本地换算，不信服务端文案。
package com.gimw.arco.ui.screens.ladder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.data.cloud.LadderRow
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.rank.locate
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.tabularNumbers
import com.gimw.arco.ui.components.tierNameOf
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.login.SyncAge
import com.gimw.arco.ui.login.syncAge
import org.jetbrains.compose.resources.stringResource
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 区间日期格式：与首页 [com.gimw.arco.ui.screens.home.rangeDateFormatter] 同款（全工程唯一区间写法）。 */
private val rangeDateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US)

private const val EM_DASH = "—"

/** 前三名用主色标出（照逐局记录页排行列的同款口径），其余用次级文字色。 */
private const val PODIUM_RANK = 3

/** 序号列宽：三位数够用（上限 100），固定宽避免刷新时列宽跳动。 */
private val RANK_COLUMN_WIDTH = 36.dp

@Composable
fun LadderScreen() {
    val current = LocalAccounts.current.firstOrNull { it.isCurrent }
    if (current == null) {
        // 登录失效由 Gate 跳墙，本页只留白（与段位页/赛季页同一处理）
        Box(Modifier.fillMaxSize())
        return
    }
    val vm: LadderViewModel = viewModel(
        key = "ladder_${current.gameUid}",
        factory = LadderViewModel.factory(current.gameUid),
    )
    LadderContent(vm)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LadderContent(vm: LadderViewModel) {
    val seasons by vm.seasons.collectAsStateWithLifecycle()
    val selected by vm.selectedSeason.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    // 🔴 只有「已经在台面上的那一榜」再刷新时才转菊花；首帧/切榜交给页内 loading 态，避免两个指示器打架。
    PullToRefreshBox(
        isRefreshing = loading && rows.isNotEmpty(),
        onRefresh = vm::refresh,
        state = rememberPullToRefreshState(),
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = centeredMaxWidth().fillMaxSize(),
            contentPadding = PaddingValues(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            item(key = "window") {
                SeasonWindowCard(seasons = seasons, selected = selected)
            }

            item(key = "seasons") {
                // 赛季是**全部**历史赛季，数量不定 ⇒ 横向可滚，不挤成多行。
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
                ) {
                    seasons.forEach { season ->
                        SeasonChip(
                            label = season.label,
                            ended = season.ended,
                            selected = season.key == selected,
                            onClick = { vm.selectSeason(season.key) },
                        )
                    }
                }
            }

            when {
                // 拉取中且台面为空 ⇒ 整页 loading（还没到本地赛季时同样落这里，不会先闪一个空榜）
                loading && rows.isEmpty() -> item(key = "loading") { LoadingBody() }

                error -> item(key = "error") { ErrorBody(onRetry = vm::refresh) }

                rows.isEmpty() -> item(key = "empty") { EmptyBody() }

                // 🔴 序号 = 返回顺序 +1。服务端把「我的排名」追加在尾部时，这里就是它在榜上的位置。
                else -> itemsIndexed(rows, key = { _, row -> row.gameUid }) { index, row ->
                    LadderRowCard(rank = index + 1, row = row, mine = row.gameUid == vm.myUid)
                }
            }
        }
    }
}

// ── 顶部：赛季区间卡（照首页 WindowBar 范式，§2.2）────────────────
/**
 * 当前选中赛季的时间区间卡。🔴 **不可点击**：本页只有一个「当前选中赛季」，没有选择弹层
 * （选择发生在下方 chip 行），因此不画展开箭头、不挂 onClick——不可点就别给可点暗示。
 */
@Composable
private fun SeasonWindowCard(seasons: List<SeasonRow>, selected: String?) {
    val season = seasons.firstOrNull { it.key == selected }
    val range = season?.let { seasonRangeText(it) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(ArcoShapes.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.EmojiEvents,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = ArcoSpacing.sm),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = season?.let {
                        it.label + if (it.ended) stringResource(Res.string.ladder_season_ended_suffix) else ""
                    } ?: stringResource(Res.string.ladder_title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 🔴 边界缺失就不显示这一行（不是显示「—」）：缺边界时编造一个区间比空着更糟。
                if (range != null) {
                    Text(
                        text = range,
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * 赛季区间文案。
 *
 * 🔴 **一律用「赛季完整阶段」`[wholeStart, wholeEnd]`**（2026-10-18 用户裁决，
 *    规格 §2.3.1）：「从逻辑到 UI 的赛季时间区间一律统一为赛季完整阶段，赛季交接无断档。」
 *
 * 回落规则（按序）：
 *   ① wholeStart/wholeEnd 都有 ⇒ 用整赛季区间（准备期起 ~ 展示期止）—— **主口径**；
 *   ② 否则 playStart/playEnd 都有 ⇒ 退化用游玩期（老数据未抓全时段时仍能显示）；
 *   ③ 都缺 ⇒ 返回 null，调用方不显示该行。
 *
 * ⚠️ 顺序不可颠倒：游玩期是本季 whole 的**真子集**，优先显示游玩期会让玩家看到
 *    「区间外的对局却计了分」（展示期/准备期的局属于本季），与算分口径自相矛盾。
 *
 * 时区只取 [ArcoConstants.ZONE]（全工程唯一口径，PITFALLS B5），格式化照首页 [rangeDateFormatter]。
 */
@Composable
private fun seasonRangeText(season: SeasonRow): String? {
    val playFrom = season.playStartSec
    val playTo = season.playEndSec
    val wholeFrom = season.wholeStartSec
    val wholeTo = season.wholeEndSec
    val range = when {
        wholeFrom != null && wholeTo != null -> wholeFrom to wholeTo
        playFrom != null && playTo != null -> playFrom to playTo
        else -> return null
    }
    return stringResource(
        Res.string.home_window_range,
        formatRangeDay(range.first),
        formatRangeDay(range.second),
    )
}

private fun formatRangeDay(epochSec: Long): String =
    Instant.ofEpochSecond(epochSec).atZone(ArcoConstants.ZONE).toLocalDate().format(rangeDateFormatter)

@Composable
private fun SeasonChip(label: String, ended: Boolean, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        shape = RoundedCornerShape(ArcoShapes.card),
        modifier = Modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) scheme.primaryContainer else scheme.surfaceVariant,
            contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        ),
    ) {
        Text(
            text = if (ended) label + stringResource(Res.string.ladder_season_ended_suffix) else label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = ArcoSpacing.md, vertical = ArcoSpacing.sm),
        )
    }
}

// ── 榜单行（排名 / game_uid / 分数 + 段位名与星 / updated_at 相对时间）──
@Composable
private fun LadderRowCard(rank: Int, row: LadderRow, mine: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val located = locate(row.score)
    val updatedAt = updatedAtText(row.updatedAtIso)
    Card(
        shape = RoundedCornerShape(ArcoShapes.card),
        colors = CardDefaults.cardColors(
            // 我的行整卡淡主色底：不引新强调样式，也不靠描边（描边在两套主题里对比度都偏低）。
            containerColor = if (mine) scheme.primaryContainer.copy(alpha = 0.35f) else scheme.surface,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            Text(
                text = rank.toString(),
                style = MaterialTheme.typography.titleMedium.tabularNumbers(),
                color = if (rank <= PODIUM_RANK) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.width(RANK_COLUMN_WIDTH),
            )
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = row.gameUid,
                        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (mine) {
                        Text(
                            text = stringResource(Res.string.ladder_my_row),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.primary,
                            modifier = Modifier.padding(start = ArcoSpacing.xs),
                        )
                    }
                }
                Text(
                    text = stringResource(Res.string.rank_hero_tier_star, tierNameOf(located.tier), located.star) +
                        " · " + updatedAt,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = row.score.toString(),
                style = MaterialTheme.typography.headlineSmall.tabularNumbers(),
            )
        }
    }
}

/** updated_at 相对时间：复用「我的」页账号行的 [syncAge] 同一口径；原文缺失/解析失败一律落「—」，不编造。 */
@Composable
private fun updatedAtText(updatedAtIso: String?): String {
    val atMs = updatedAtIso?.let { iso ->
        // PostgREST 的 timestamptz JSON 原文形如 `2026-10-18T12:35:46.166772+00:00`
        // （已带 `T` 与 `±HH:MM` 偏移），`Instant.parse` 直接吃；`Z` 也吃。
        // replace 是给「空格分隔」的变体兜底（PG 的 `::text` 形如 `2026-10-18 12:35:46+00`）。
        // 🔴 已实测（JDK 21）：`+00:00` / `Z` 通过；`+00`（**两位偏移，无分钟**）会抛
        //    DateTimeParseException。真出现该形态会退化成「—」而不是错值——这是刻意选择：
        //    宁可显示「—」也不猜时区。当前 PostgREST 不产出该形态，无需额外兜底分支。
        runCatching { Instant.parse(iso.replace(' ', 'T')).toEpochMilli() }.getOrNull()
    } ?: return EM_DASH
    return when (val age = syncAge(System.currentTimeMillis(), atMs)) {
        SyncAge.Never -> EM_DASH
        SyncAge.JustNow -> stringResource(Res.string.account_last_sync_just_now)
        is SyncAge.Minutes -> stringResource(Res.string.account_last_sync_minutes, age.n)
        is SyncAge.Hours -> stringResource(Res.string.account_last_sync_hours, age.n)
        is SyncAge.Days -> stringResource(Res.string.account_last_sync_days, age.n)
    }
}

// ── 空态 / 错误态 / 加载态（照段位页 + 首页失败卡）───────────────
@Composable
private fun EmptyBody() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        Icon(
            imageVector = Icons.Outlined.Leaderboard,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.size(48.dp),
        )
        Text(
            text = stringResource(Res.string.ladder_empty),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ErrorBody(onRetry: () -> Unit) {
    Card(shape = RoundedCornerShape(ArcoShapes.card), modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
        ) {
            Text(
                text = stringResource(Res.string.sync_failed_retry),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.home_action_retry))
            }
        }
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
            text = stringResource(Res.string.ladder_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 宽屏（≥600dp）把内容宽度夹到 600dp，窄页满宽（与段位页/赛季页一致）。 */
@Composable
private fun centeredMaxWidth(): Modifier {
    val widthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return if (widthDp >= 600.dp) {
        Modifier.fillMaxWidth().widthIn(max = 600.dp)
    } else {
        Modifier.fillMaxWidth()
    }
}
