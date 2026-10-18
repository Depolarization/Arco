// 端外天梯展示页（设计 §2.2 / 2026-10-18 v3 改版）。
//
// 布局（Material 3）：
//   ① **固定的赛季区间卡**（不随榜单滚动）——照首页 WindowBar 范式：可点、右侧展开箭头、点开走底部弹层选赛季。
//   ② 榜单 = 扁平列表行 + 分隔线（不是「26 张卡片」），每行：名次 · 头像 · 昵称 / 段位星数 · UID · 相对时间 · 分数。
//
// 🔴 2026-10-18 用户裁决（三条）：
//   · 「天梯显示的都是 UID，没什么信息量」⇒ 行内必须有头像 + 昵称；UID 降为副文本。
//   · 「列表顶部的赛季卡片不要随着列表滚动」⇒ 卡片移出 LazyColumn，做成固定头部。
//   · 「卡片下方不要显示那个类似 chip 一样切换赛季的 row」⇒ 删掉 chip 行，
//     赛季切换收进卡片本身的底部弹层（与首页区间选择卡同款交互）。
//
// 🔴 下拉刷新只重拉榜单（[LadderViewModel.refresh]），**不触发战绩同步**——与首页那枚刷新不是一回事。
// 🔴 段位名与星一律走 `domain/rank.locate` 本地换算，不信服务端文案。
package com.gimw.arco.ui.screens.ladder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import com.gimw.arco.ui.components.ArcoAvatar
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

/** 前三名用主色标出，其余用次级文字色。 */
private const val PODIUM_RANK = 3

/** 名次列固定宽：两位数为常态，三位数够用（上限 100），固定宽避免刷新时列宽跳动。 */
private val RANK_COLUMN_WIDTH = 28.dp

/** 榜单头像直径：比「我的」页账号行（48dp）小一档，保持列表密度。 */
private val LADDER_AVATAR_SIZE = 40.dp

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

    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val selectedSeason = seasons.firstOrNull { it.key == selected }

    Column(Modifier.fillMaxSize()) {
        // ── ① 固定头部：不参与榜单滚动（2026-10-18 用户裁决）──
        Box(
            modifier = Modifier
                .centeredMaxWidth()
                .padding(start = ArcoSpacing.lg, end = ArcoSpacing.lg, top = ArcoSpacing.lg),
        ) {
            SeasonHeaderCard(
                season = selectedSeason,
                onClick = { if (seasons.isNotEmpty()) sheetOpen = true },
            )
        }

        // ── ② 榜单：扁平行 + 分隔线 ──
        // 🔴 只有「已经在台面上的那一榜」再刷新时才转菊花；首帧/切榜交给页内 loading 态。
        PullToRefreshBox(
            isRefreshing = loading && rows.isNotEmpty(),
            onRefresh = vm::refresh,
            state = rememberPullToRefreshState(),
            modifier = Modifier.weight(1f).centeredMaxWidth(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = ArcoSpacing.lg,
                    end = ArcoSpacing.lg,
                    top = ArcoSpacing.md,
                    bottom = ArcoSpacing.xl,
                ),
            ) {
                when {
                    // 拉取中且台面为空 ⇒ 整页 loading（还没到本地赛季时同样落这里）
                    loading && rows.isEmpty() -> item(key = "loading") { LoadingBody() }

                    error -> item(key = "error") { ErrorBody(onRetry = vm::refresh) }

                    rows.isEmpty() -> item(key = "empty") { EmptyBody() }

                    else -> itemsIndexed(rows, key = { _, row -> row.gameUid }) { index, row ->
                        // 🔴 序号 = 返回顺序 +1：服务端把「我的排名」追加在尾部时，这里就是它在榜上的位置。
                        LadderRowItem(
                            rank = index + 1,
                            row = row,
                            mine = row.gameUid == vm.myUid,
                        )
                        if (index != rows.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = RANK_COLUMN_WIDTH + LADDER_AVATAR_SIZE + ArcoSpacing.md),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }

    if (sheetOpen) {
        SeasonPickerSheet(
            seasons = seasons,
            selected = selected,
            onDismiss = { sheetOpen = false },
            onPick = { key ->
                sheetOpen = false
                vm.selectSeason(key)
            },
        )
    }
}

// ── ① 赛季区间卡（固定头部；交互与首页 WindowBar 对齐）──────────────
/**
 * 当前选中赛季的时间区间卡。
 *
 * 🔴 **可点击**：点开走 [SeasonPickerSheet] 选赛季（与首页「时间区间选择卡」同款交互）。
 *    2026-10-18 之前赛季切换靠卡片下方那排 chip，已按用户裁决删除。
 */
@Composable
private fun SeasonHeaderCard(season: SeasonRow?, onClick: () -> Unit) {
    val range = season?.let { seasonRangeText(it) }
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
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = stringResource(Res.string.ladder_season_sheet_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 赛季选择弹层：照首页 `WindowSheet` 的行形态（标题 + 副标题 = 赛季全程区间 + 选中勾）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeasonPickerSheet(
    seasons: List<SeasonRow>,
    selected: String?,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.padding(bottom = ArcoSpacing.xl)) {
            Text(
                stringResource(Res.string.ladder_season_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.sm),
            )
            seasons.forEach { season ->
                SeasonSheetRow(
                    label = season.label + if (season.ended) stringResource(Res.string.ladder_season_ended_suffix) else "",
                    subtitle = seasonRangeText(season),
                    selected = season.key == selected,
                    onClick = { onPick(season.key) },
                )
            }
        }
    }
}

@Composable
private fun SeasonSheetRow(label: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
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
                Icons.Outlined.EmojiEvents,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 赛季区间文案。
 *
 * 🔴 **一律用「赛季完整阶段」`[wholeStart, wholeEnd]`**（2026-10-18 用户裁决，规格 §2.3.1）。
 *
 * 回落规则（按序）：
 *   ① wholeStart/wholeEnd 都有 ⇒ 用整赛季区间（准备期起 ~ 展示期止）—— **主口径**；
 *   ② 否则 playStart/playEnd 都有 ⇒ 退化用游玩期（老数据未抓全时段时仍能显示）；
 *   ③ 都缺 ⇒ 返回 null，调用方不显示该行。
 *
 * ⚠️ 顺序不可颠倒：游玩期是本季 whole 的**真子集**，优先显示游玩期会让玩家看到
 *    「区间外的对局却计了分」，与算分口径自相矛盾。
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

// ── ② 榜单行（名次 · 头像 · 昵称 / 段位星数 · UID · 相对时间 · 分数）──
@Composable
private fun LadderRowItem(rank: Int, row: LadderRow, mine: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val located = locate(row.score)
    val updatedAt = updatedAtText(row.updatedAtIso)
    val podium = rank <= PODIUM_RANK

    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 我的行整行淡主色底：扁平列表不宜再加卡片/描边，靠底色区分层级最干净。
            .background(if (mine) scheme.primaryContainer.copy(alpha = 0.35f) else scheme.surface)
            .padding(vertical = ArcoSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        // 名次：前三名用主色 + 加粗，其余次级色。
        Text(
            text = rank.toString(),
            style = MaterialTheme.typography.titleSmall.tabularNumbers(),
            fontWeight = if (podium) FontWeight.Bold else FontWeight.Normal,
            color = if (podium) scheme.primary else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.width(RANK_COLUMN_WIDTH),
        )

        // 头像：昵称缺省时也画（按 avatarType 兜底占位图），绝不出现空白圆圈或自造色块。
        ArcoAvatar(
            avatarType = row.avatarType,
            avatarThumbKey = row.avatarThumbKey,
            size = LADDER_AVATAR_SIZE,
        )

        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // 🔴 没有昵称就退回 UID——不编造「玩家1234」这类假名字。
                    text = if (row.hasNickname) row.nickname else row.gameUid,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.rank_hero_tier_star, tierNameOf(located.tier), located.star),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (row.hasNickname) {
                    // 昵称已在主行 ⇒ UID 降为副文本，保留可辨识性（同名玩家靠它区分）。
                    Text(
                        text = " · " + stringResource(Res.string.ladder_uid_inline, row.gameUid),
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = " · " + updatedAt,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        Text(
            text = row.score.toString(),
            style = MaterialTheme.typography.titleMedium.tabularNumbers(),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** updated_at 相对时间：复用「我的」页账号行的 [syncAge] 同一口径；缺失/解析失败一律落「—」。 */
@Composable
private fun updatedAtText(updatedAtIso: String?): String {
    val atMs = updatedAtIso?.let { iso ->
        // PostgREST 的 timestamptz JSON 原文形如 `2026-10-18T12:35:46.166772+00:00`（已带 `T` 与偏移），
        // `Instant.parse` 直接吃；`Z` 也吃。`replace` 是给「空格分隔」变体兜底。
        // 🔴 已实测（JDK 21）：`+00:00` / `Z` 通过；`+00`（两位偏移，无分钟）会抛 ⇒ 退化成「—」而非错值。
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

// ── 空态 / 错误态 / 加载态 ───────────────────────────────────────
@Composable
private fun EmptyBody() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        Icon(
            Icons.Outlined.Leaderboard,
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
        modifier = Modifier.fillMaxWidth().height(240.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(Res.string.ladder_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = ArcoSpacing.md),
        )
    }
}

/** 宽屏（≥600dp）把内容宽度夹到 600dp，窄页满宽（与段位页/赛季页一致）。 */
@Composable
private fun Modifier.centeredMaxWidth(): Modifier {
    val widthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return if (widthDp >= 600.dp) {
        this.fillMaxWidth().widthIn(max = 600.dp)
    } else {
        this.fillMaxWidth()
    }
}
