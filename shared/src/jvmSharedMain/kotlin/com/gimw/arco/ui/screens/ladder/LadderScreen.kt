// 端外天梯展示页（设计 §2.2 / 2026-10-18 v3 改版 / 2026-10-19 v4 改版）。
//
// 布局（Material 3）：
//   ① **固定的赛季区间卡**（不随榜单滚动）——照首页 WindowBar 范式：可点、右侧展开箭头、点开走底部弹层选赛季。
//   ② 榜单 = 扁平列表行 + 分隔线（不是「26 张卡片」），
//      每行从左到右：**名次 · 头像 · 纵向两行(第一行 ID/昵称、第二行 UID) · 段位图标 + 段位名**。
//
// 🔴 2026-10-18 用户裁决（三条）：
//   · 「天梯显示的都是 UID，没什么信息量」⇒ 行内必须有头像 + 昵称；UID 降为副文本。
//   · 「列表顶部的赛季卡片不要随着列表滚动」⇒ 卡片移出 LazyColumn，做成固定头部。
//   · 「卡片下方不要显示那个类似 chip 一样切换赛季的 row」⇒ 删掉 chip 行，
//     赛季切换收进卡片本身的底部弹层（与首页区间选择卡同款交互）。
//
// 🔴 2026-10-19 用户裁决（v4，参考端外 GIGI 天梯）：
//   · 行内**不显示玩家分数、不显示最后同步时间**（字段仍留在 `LadderRow`，只是本页不渲染）。
//   · 自己是自己是**加粗**即可，不画「我」标签。
//   · 前三名**只给名次数字上色**（主色 + Bold），不用金/银/铜金属色（深浅主题对比度不达标）。
//   · 行的底色与点击热区要**与屏幕同宽** ⇒ LazyColumn 不再留水平 contentPadding，
//     水平内边距下放到行内部（见 [LadderRowItem]）。
//   · 赛季弹层**不标「（已结束）」**，且赛季**按时间倒序**（最新在最上，越早越靠下）。
//
// 🔴 2026-10-19 二次真机复测（v5）四条：
//   · 弹层里「已选中」用**对钩**（与「我的」页账号列表同一图标），不用奖杯（奖杯是赛季语义，不是选中语义）。
//   · **头部卡的赛季名与弹层里的赛季名逐字相同**——去掉「（已结束）」后缀，两处不再一个说一个不说。
//   · **名次数字左右边距相等**：行首留白与「名次→头像」间距都取 `ArcoSpacing.lg`。
//   · 段位徽标放大到**与 ID/UID 两行堆叠等高**（bodyLarge 24 + bodySmall 16 = 40dp），段位名同步升一档；
//     **分隔线满屏宽**（不再左缩进到文字起点）。
//
// 🔴 2026-10-19 三次裁决（v6，仅行内右侧版式）：
//   · **段位名在左、徽标在右**。顺序决定对齐：整块右对齐时只有「固定的那条边」能全列对齐 ——
//     `[徽标][名]` 固定的是名右缘（名越长徽标越靠左，正是用户报的错位）；`[名][徽标]` 固定的是徽标右缘。
//   · 徽标 **40 → 32dp**（v5 的 40dp 是「徽标在文本右侧」时的口径；成为整行最右元素后 40dp 右边缘过重）。
//   · 昵称不会与段位名挤在一起：昵称列 weight(1f) + 省略号，间距恒为 12dp。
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import com.gimw.arco.ui.components.RankBadge
import com.gimw.arco.ui.components.tabularNumbers
import com.gimw.arco.ui.components.tierNameOf
import com.gimw.arco.ui.login.LocalAccounts
import kotlinx.coroutines.flow.collect
import org.jetbrains.compose.resources.stringResource
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 区间日期格式：与首页 [com.gimw.arco.ui.screens.home.rangeDateFormatter] 同款（全工程唯一区间写法）。 */
private val rangeDateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US)

/** 前三名用主色标出，其余用次级文字色。🔴 只上色**名次数字**本身，不铺金/银/铜底（深浅主题对比度不达标）。 */
private const val PODIUM_RANK = 3

/** 名次列固定宽：两位数为常态，三位数够用（上限 100），固定宽避免刷新时列宽跳动。 */
private val RANK_COLUMN_WIDTH = 28.dp

/** 榜单头像直径：比「我的」页账号行（48dp）小一档，保持列表密度。 */
private val LADDER_AVATAR_SIZE = 40.dp

/**
 * 段位徽标直径（v6）。
 *
 * 🔴 2026-10-19 三次裁决：**徽标挪到最右侧、尺寸收回 32dp**。
 *    v5 曾放大到 40dp「与 ID/UID 两行堆叠等高」，但那是徽标排在**文本右侧**时的口径；
 *    改版后徽标成为整行最右元素，40dp 会让右边缘视觉过重 ⇒ 32dp 与头像(40dp) 形成层级。
 */
private val LADDER_TIER_BADGE_SIZE = 32.dp

/** 行的水平内容边距。🔴 v4 起它**不再是** LazyColumn 的 contentPadding，而是行内边距——底色才能满屏宽。 */
private val LADDER_ROW_H_PADDING = ArcoSpacing.lg

/**
 * 名次列与头像之间的额外间距（v5）。
 *
 * 🔴 2026-10-19 用户裁决：「排名序号的左右边距应该和当前段位名称的右边距相同」。
 *    行左留白 = [LADDER_ROW_H_PADDING] = lg(16)；名次是在固定宽列里**居中**的，
 *    故数字左右各有一份等宽的内空 ⇒ 只要「名次→头像」间距也等于 lg，两侧留白即相等。
 *    基准间距是 [Arrangement.spacedBy] 给的 md(12)，这里补差 `lg - md = xs(4)`。
 */
private val LADDER_RANK_TRAILING_EXTRA = ArcoSpacing.xs

/** 滚到距底部还有这么多行时触发一轮资料补拉（兜底轮，见 [LadderViewModel.ensureProfiles]）。 */
private const val LADDER_TAIL_TRIGGER_ROWS = 3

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
    val listState = rememberLazyListState()

    // 🔴 2026-10-19 二次复测：**重新进入本页时自动重拉一次榜单**。
    //    根因：底部切 tab 用的是 `popUpTo(saveState=true) + restoreState` ⇒ 本页 ViewModel **不销毁**，
    //    榜单停在上次的结果里。而「参与端外天梯」开关在别处（我的页）改的是云侧可见性，
    //    切回来不重拉就永远看不到自己重新上榜——真机上表现成「开了开关，我的行还是不见了」。
    //    [LadderViewModel.refreshOnReentry] 内部用「是否已取过一次」判断：首帧交给 init，重入才刷新。
    LaunchedEffect(Unit) { vm.refreshOnReentry() }

    // 🔴 兜底轮：滑到接近底部再补一轮昵称/头像（补首轮漏掉/超时的人）。
    //    [LadderViewModel.ensureProfiles] 自身单飞 + 幂等，这里只管「什么时候提示一下」。
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            if (info.totalItemsCount == 0) {
                false
            } else {
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= info.totalItemsCount - 1 - LADDER_TAIL_TRIGGER_ROWS
            }
        }.collect { nearTail ->
            if (nearTail) vm.ensureProfiles()
        }
    }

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
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // 🔴 v4：**不留水平 contentPadding**。行要满屏宽（底色 + 可能的点击热区），
                //    水平留白下放到 [LadderRowItem] 内部；空态/错误态自带水平内边距。
                contentPadding = PaddingValues(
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
                            // 🔴 v5：**满屏宽**，不再左缩进到文字起点（2026-10-19 用户裁决）。
                            HorizontalDivider(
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
                    // 🔴 2026-10-19 二次裁决：头部卡的赛季名与弹层里的赛季名**逐字相同**（都是 `label`）。
                    //    弹层早已按「时间倒序」表达先后，再在卡片上标「（已结束）」就是同一件事两套说法；
                    //    卡片的责任只是「我在看哪一榜」，把赛季名说清楚就够了。
                    text = season?.label ?: stringResource(Res.string.ladder_title),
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

/**
 * 赛季选择弹层：照首页 `WindowSheet` 的行形态（标题 + 副标题 = 赛季全程区间 + 选中勾）。
 *
 * 🔴 2026-10-19 用户裁决：
 *   · **不标「（已结束）」**——结束赛季在弹层里不需要额外注脚，时间倒序本身就说明了先后。
 *   · **按时间倒序**：最新的赛季在最上，越早的越靠下（与 ViewModel 里给 `selectedSeason`
 *     用的升序相反）。倒序键与 ViewModel 排序同源：`wholeStartSec ?: playStartSec`，
 *     🔴 只改**展示顺序**，不改默认选中项（默认仍是当前赛季）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeasonPickerSheet(
    seasons: List<SeasonRow>,
    selected: String?,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        // 边界全缺（null）的赛季沉到最后，不猜它属于哪一年。
        val ordered = seasons.sortedWith(
            compareByDescending(nullsLast()) { it.wholeStartSec ?: it.playStartSec },
        )
        Column(Modifier.padding(bottom = ArcoSpacing.xl)) {
            Text(
                stringResource(Res.string.ladder_season_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.sm),
            )
            ordered.forEach { season ->
                SeasonSheetRow(
                    label = season.label,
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
            // 🔴 2026-10-19 二次裁决：用**对钩**表示「已选中」（与「我的」页账号列表同一个图标）。
            //    此前用的奖杯是**赛季语义**（第一名/冠军），放在「当前看哪一榜」上会读成「这榜的冠军」。
            Icon(
                Icons.Outlined.Check,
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

// ── ② 榜单行（名次 · 头像 · ID/昵称 + UID · 段位图标 + 段位名）──
/**
 * 一行榜单。
 *
 * 🔴 2026-10-19 用户裁决（v4）版式，从左到右：
 *   ① 名次（固定宽居中；**前三名只给数字上主色 + Bold**，其余次级色）
 *   ② 头像
 *   ③ 纵向两行：`bodyLarge` 的 ID/昵称 + `bodySmall` 的 `UID xxxx`
 *   ④ 段位图标 + 段位名（「宗师 3 星」）
 *   **不渲染**：玩家分数、最后同步时间、自己那行的「我」标签（自己是自己是**加粗**即可）。
 *   `LadderRow.score` / `updatedAtIso` 字段仍在 data class 里（云侧返回、别的页面要用），只是本页不展示。
 *
 * 🔴 满屏宽（v4）：背景色写在**行本身**上，水平内边距下放到行内部
 * （LazyColumn 已不留水平 contentPadding）⇒ 「我的行」那层淡主色底横贯整屏。
 * 🔴 **不加 `clickable`**：本页没有行的点击行为（进不了详情、没有下拉菜单），
 *     画一个按下去却什么都不发生的波纹 = 骗用户点击。故只给纯底色。
 */
@Composable
private fun LadderRowItem(rank: Int, row: LadderRow, mine: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val located = locate(row.score)
    val podium = rank <= PODIUM_RANK

    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 我的行整行淡主色底：扁平列表不宜再加卡片/描边，靠底色区分层级最干净。
            // 写在 fillMaxWidth 之后、padding 之前 ⇒ 底色覆盖整行全宽（含左右留白）。
            .background(if (mine) scheme.primaryContainer.copy(alpha = 0.35f) else scheme.surface)
            .padding(horizontal = LADDER_ROW_H_PADDING, vertical = ArcoSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        // 名次：前三名用主色 + 加粗，其余次级色。🔴 只染数字，不改背景。
        // 🔴 v5：右侧补 4dp（lg − md），让「数字→头像」间距与行左留白（lg）相等——
        //    数字在固定列里居中，左右内空等宽，所以两侧视觉留白因此相等。
        Text(
            text = rank.toString(),
            style = MaterialTheme.typography.titleSmall.tabularNumbers(),
            fontWeight = if (podium) FontWeight.Bold else FontWeight.Normal,
            color = if (podium) scheme.primary else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            // padding 写在 width 之前 = 外扩：列宽仍是 RANK_COLUMN_WIDTH，额外间距落在它右侧。
            modifier = Modifier
                .padding(end = LADDER_RANK_TRAILING_EXTRA)
                .width(RANK_COLUMN_WIDTH),
        )

        // 头像：昵称缺省时也画（按 avatarType 兜底占位图），绝不出现空白圆圈或自造色块。
        ArcoAvatar(
            avatarType = row.avatarType,
            avatarThumbKey = row.avatarThumbKey,
            size = LADDER_AVATAR_SIZE,
        )

        Column(Modifier.weight(1f)) {
            // 第一行 = ID（昵称缺省时退回 UID，不编造「玩家1234」这类假名字）。
            Text(
                text = if (row.hasNickname) row.nickname else row.gameUid,
                style = MaterialTheme.typography.bodyLarge,
                // 自己是自己 ⇒ 加粗即可，🔴 不再画「我」标签（v4 裁决）。
                fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 第二行 = UID：无论有没有昵称都显示（同名玩家靠它区分）。
            Text(
                text = stringResource(Res.string.ladder_uid_inline, row.gameUid),
                style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 段位：🔴 v6 段位名在左、徽标在右（整行最右元素）。
        // 为什么顺序决定对齐：整块右对齐时，**固定的那条边**才是全列对齐的依据。
        //   v5 是 [徽标][段位名] ⇒ 固定的是段位名右缘 ⇒ 段位名越宽（「传奇 10 星」比「传奇 9 星」宽一个数字）
        //   徽标越靠左，整列错位。
        //   v6 是 [段位名][徽标] ⇒ 固定的是**徽标右缘**（= 行内边距），徽标宽是常量 ⇒ **徽标列绝对对齐**。
        // 昵称不会被挤到：昵称列是 weight(1f) + 省略号 ⇒ 段位名变宽时被压缩的是昵称，
        //   而「昵称 ↔ 段位名」的间距恒为 12dp（Arrangement.spacedBy），不会「靠太近」。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.xs),
        ) {
            Text(
                text = stringResource(Res.string.rank_hero_tier_star, tierNameOf(located.tier), located.star),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
            RankBadge(tier = located.tier, size = LADDER_TIER_BADGE_SIZE)
        }
    }
}

// ── 空态 / 错误态 / 加载态 ───────────────────────────────────────
@Composable
private fun EmptyBody() {
    Column(
        // 🔴 v4：LazyColumn 不再留水平 contentPadding ⇒ 空态自己补水平留白（否则文字贴屏边）。
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LADDER_ROW_H_PADDING, vertical = ArcoSpacing.xxl),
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
    Card(
        shape = RoundedCornerShape(ArcoShapes.card),
        modifier = Modifier.fillMaxWidth().padding(horizontal = LADDER_ROW_H_PADDING),
    ) {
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
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .padding(horizontal = LADDER_ROW_H_PADDING),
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
