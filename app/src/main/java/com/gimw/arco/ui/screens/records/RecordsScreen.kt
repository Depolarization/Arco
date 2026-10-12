// 逐局记录页（T9 §6.1/§6.2）：BottomSheetScaffold 常驻 dock（peek 80 = 手柄 24 + 标题栏 56）+ 当天对局表格行。
// 🔴 档位由用户手势独占：本文件绝不 expand()/partialExpand()/animateTo 改 sheetState；切日只换内容。
// 🔴 scaffold 底色走 surface（本页要底色，与 GIGI 透明场景不同）；0.6 展开高系数照 GIGI BoxWithConstraints 做法。
package com.gimw.arco.ui.screens.records

import android.app.Application
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.R
import com.gimw.arco.data.local.entity.MatchEntity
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

@Composable
fun RecordsScreen() {
    val app = LocalContext.current.applicationContext as Application
    val current = LocalAccounts.current.firstOrNull { it.isCurrent }
    if (current == null) {
        // 态 6 同款：登录失效由 Gate 跳墙，本页只留白，代码路径不得崩。
        Box(Modifier.fillMaxSize())
        return
    }
    val vm: RecordsViewModel = viewModel(
        key = "records_${current.gameUid}",
        factory = RecordsViewModel.factory(app, current.gameUid),
    )
    RecordsContent(vm, current)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordsContent(vm: RecordsViewModel, self: ArcoAccount) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val dockState = rememberBottomSheetScaffoldState(
        bottomSheetState = rememberStandardBottomSheetState(),
    )
    val selectedIndex = state.days.indexOfFirst { it.day == state.selectedDay }
    var detail by remember { mutableStateOf<GameGroup?>(null) }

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
                // 展开态内容列高 = 0.6 容器 − 手柄 24（手柄 24 + 标题栏 56 = peek 80），下限标题栏 56
                val contentHeight = (maxHeight.value * 0.6f - 24f).coerceAtLeast(56f).dp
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
            RecordsBody(
                state = state,
                selectedDay = state.selectedDay,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bodyPadding),
                onOpenDetail = { detail = it },
            )
        },
    )

    detail?.let { group ->
        GameDetailDialog(group = group, self = self, onDismiss = { detail = null })
    }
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
                contentDescription = stringResource(R.string.records_prev_day),
            )
        }
        Text(
            text = selectedDay?.let {
                stringResource(R.string.records_dock_date, it.monthValue, it.dayOfMonth)
            } ?: "",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onNext, enabled = canNext) {
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = stringResource(R.string.records_next_day),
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
                        R.string.records_palette_day,
                        entry.day.year,
                        entry.day.monthValue,
                        entry.day.dayOfMonth,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(R.string.records_palette_sub, weekdayLabel(entry.day), entry.count),
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ── body：当天对局表格行（sticky 表头 + 切天滚动归零）─────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordsBody(
    state: RecordsUiState,
    selectedDay: LocalDate?,
    modifier: Modifier = Modifier,
    onOpenDetail: (GameGroup) -> Unit,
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
                GameCard(group = group, onClick = { onOpenDetail(group) })
            }
        }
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
                stringResource(R.string.home_loading_local),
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
                stringResource(R.string.home_empty_never_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.home_empty_never_body),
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
    val barWidth = 6.dp
    val barHeight = 40.dp
    val barCorner = 3.dp

    // 左色条已删（2026-10-12 用户实测裁决：状态列「胜利/失败」已语义着色，左侧条冗余）⇒
    //   leftInset 归零，时间列左缘直接落在页面 16dp 水平边距上，与其它内容左缘齐平。
    // 右色条保留：完成/未完成中性灰档是状态列文字之外的第二编码（缺失侧留等宽透明槽保列对齐）。
    val edgeInnerPad = 8.dp
    val edgeOuterPad = 0.dp
    val leftInset = 0.dp                                   // 0dp：无左条、无左内衬（左条已删）
    val rightInset = edgeInnerPad + barWidth + edgeOuterPad   // 14dp

    const val timeColumnWeight = 1f
    val resultWidth = 48.dp
    val scoreWidth = 50.dp
    val kdaWidth = 28.dp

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
        // 左色条已删 ⇒ 无左侧占位；表头与数据行都从 16dp 页面边距起排（时间列左缘对齐）。
        HeaderCell(stringResource(R.string.records_col_time), Modifier.weight(m.timeColumnWeight))
        HeaderCell(stringResource(R.string.records_col_result), Modifier.width(m.resultWidth))
        HeaderCell(stringResource(R.string.records_col_score), Modifier.width(m.scoreWidth))
        HeaderCell(stringResource(R.string.records_col_k), Modifier.width(m.kdaWidth))
        HeaderCell(stringResource(R.string.records_col_d), Modifier.width(m.kdaWidth))
        HeaderCell(stringResource(R.string.records_col_a), Modifier.width(m.kdaWidth))
        Spacer(Modifier.width(m.rightInset))
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

// ── 单行材料（去边框化：Card + 圆角 + 容器底色 ⇒ Row + clickable + surface）──
//    右条=完成/未知（中性灰满档）/未完成（中性灰浅档，与 SegmentedBar 同源）；缺失侧留透明槽保列对齐。
//    左条（胜/负语义红绿）已删：状态列「胜利/失败」文字已带语义色，双编码冗余（2026-10-12 用户实测裁决）。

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
private fun GameCard(group: GameGroup, onClick: () -> Unit) {
    val m = RecordsColumnMetrics
    val tone = cardToneFor(group.own.result)
    val semantic = LocalSemanticColors.current
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    // 左色条已删（见 RecordsColumnMetrics 注释）：行首直接是时间列。
    val rightBarColor: Color? = when (tone) {
        GameCardTone.Finished, GameCardTone.Unknown -> neutral
        GameCardTone.Unfinished -> neutral.copy(alpha = 0.5f)
        else -> null
    }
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
        Text(
            text = formatClock(group.playAt),
            modifier = Modifier.weight(m.timeColumnWeight),
            style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
            maxLines = 1,
        )
        when (tone) {
            GameCardTone.Win -> DataCell(stringResource(R.string.result_win), Modifier.width(m.resultWidth), semantic.win)
            GameCardTone.Lose -> DataCell(stringResource(R.string.result_lose), Modifier.width(m.resultWidth), semantic.lose)
            GameCardTone.Finished, GameCardTone.Unknown -> DataCell(stringResource(R.string.result_finished), Modifier.width(m.resultWidth), neutral)
            GameCardTone.Unfinished -> DataCell(stringResource(R.string.result_unfinished), Modifier.width(m.resultWidth), neutral)
        }
        DataCell(scoreCell(group.scoreAfter), Modifier.width(m.scoreWidth))
        DataCell(if (isNeutral) "/" else kdaCell(group.own.kill), Modifier.width(m.kdaWidth))
        DataCell(if (isNeutral) "/" else kdaCell(group.own.death), Modifier.width(m.kdaWidth))
        DataCell(if (isNeutral) "/" else kdaCell(group.own.assist), Modifier.width(m.kdaWidth))

        Spacer(Modifier.width(m.edgeInnerPad))
        if (rightBarColor != null) BarSlot(m, rightBarColor) else Spacer(Modifier.width(m.barWidth))
        Spacer(Modifier.width(m.edgeOuterPad))
    }
}

@Composable
private fun BarSlot(m: RecordsColumnMetrics, color: Color) {
    Box(
        Modifier
            .width(m.barWidth)
            .height(m.barHeight)
            .background(color, RoundedCornerShape(m.barCorner)),
    )
}

@Composable
private fun DataCell(text: String, modifier: Modifier, color: Color = Color.Unspecified) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
        color = color,
        maxLines = 1,
    )
}

/** 无战绩（三值全 null）⇒ 不渲染任何替代文本（§6.2：「本局无战绩」文案已删）。 */
@Composable
private fun KdaLine(own: MatchEntity, secondary: Color = Color.Unspecified) {
    if (own.kill == null && own.death == null && own.assist == null) return
    Text(
        stringResource(
            R.string.records_match_kda,
            own.kill?.toString() ?: "—",
            own.death?.toString() ?: "—",
            own.assist?.toString() ?: "—",
        ),
        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
        color = secondary,
    )
}

/** 四态中文标签；result 为 null ⇒ 不渲染标签（UNKNOWN 已全库移除，缺结果就不出标签）。 */
@Composable
private fun ResultTagForResult(result: String?) {
    val labelRes = when (result) {
        "WIN" -> R.string.result_win
        "LOSE" -> R.string.result_lose
        "FINISHED" -> R.string.result_finished
        "UNFINISHED" -> R.string.result_unfinished
        else -> null
    }
    if (labelRes != null) {
        ResultTag(result = result, label = stringResource(labelRes))
    }
}

// ── 详情对话框（M3 BasicAlertDialog）─────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameDetailDialog(group: GameGroup, self: ArcoAccount, onDismiss: () -> Unit) {
    val at: ZonedDateTime = Instant.ofEpochSecond(group.playAt).atZone(ArcoConstants.ZONE)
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
                stringResource(R.string.records_detail_title, at.monthValue, at.dayOfMonth, formatClock(group.playAt)),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                ResultTagForResult(group.own.result)
                if (group.own.kill != null || group.own.death != null || group.own.assist != null) {
                    Spacer(Modifier.width(ArcoSpacing.sm))
                    KdaLine(group.own)
                }
            }
            DetailPlayerRow(
                avatarType = self.avatarType,
                avatarThumbKey = self.avatarThumbKey,
                nickname = self.nickname,
                gameUid = self.gameUid,
            )
            group.peers.forEach { peer ->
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
                    Text(stringResource(R.string.records_close))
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
