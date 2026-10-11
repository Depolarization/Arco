// 逐局记录页（T9 §6.1/§6.2）：BottomSheetScaffold 常驻 dock（peek 96 = 手柄 48 + 标题栏 48）+ 当天对局卡片。
// 🔴 档位由用户手势独占：本文件绝不 expand()/partialExpand()/animateTo 改 sheetState；切日只换内容。
// 🔴 scaffold 底色走 surface（本页要底色，与 GIGI 透明场景不同）；0.6 展开高系数照 GIGI BoxWithConstraints 做法。
package com.gimw.arco.ui.screens.records

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.R
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.stats.MatchResults
import com.gimw.arco.ui.components.ArcoAvatar
import com.gimw.arco.ui.components.ArcoShapes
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
        sheetPeekHeight = 96.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        sheetContent = {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                // 展开态内容列高 = 0.6 容器 − 手柄 48（公式照 GIGI 实证），下限标题栏 48
                val contentHeight = (maxHeight.value * 0.6f - 48f).coerceAtLeast(48f).dp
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
                groups = state.groups,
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
            .height(48.dp),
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
            val selected = entry.day == selectedDay
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(entry.day) }
                    .then(
                        if (selected) {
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

// ── body：当天对局卡片（切天滚动归零）────────────────────────────────────

@Composable
private fun RecordsBody(
    groups: List<GameGroup>,
    selectedDay: LocalDate?,
    modifier: Modifier = Modifier,
    onOpenDetail: (GameGroup) -> Unit,
) {
    // palette 只列有对局的天 ⇒ 本页无空态；ready 之前 groups 为空，天然不画。
    val scrollState = rememberScrollState()
    LaunchedEffect(selectedDay) { scrollState.scrollTo(0) }
    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .padding(ArcoSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        groups.forEach { group ->
            GameCard(group = group, onClick = { onOpenDetail(group) })
        }
    }
}

// ── 卡片三态（施工单 D 背景 + F2 项1 减红）：胜=tertiary 容器铺底；负/完成=surfaceContainerHigh 打底，
//    失败语义改由左侧 4dp error 竖条 + 行尾「失败」文本承载，不再整卡 errorContainer 大片红。纯映射可单测 ──

/** 卡片背景三态：胜 / 负 / （未）完成——FINISHED、UNFINISHED、null 及未识别值统一归 Done。 */
internal enum class GameCardTone { Win, Lose, Done }

/** result 原始串 → 三态。零 Compose 依赖（Color 是 compose 类，故色值映射留在 @Composable 侧）。 */
internal fun cardToneFor(result: String?): GameCardTone = when (result) {
    MatchResults.WIN -> GameCardTone.Win
    MatchResults.LOSE -> GameCardTone.Lose
    MatchResults.FINISHED, MatchResults.UNFINISHED, null -> GameCardTone.Done
    else -> GameCardTone.Done
}

@Composable
private fun GameCardTonePalette(tone: GameCardTone): Pair<Color, Color> = when (tone) {
    GameCardTone.Win -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    // F2 项1 减红：负局不再 errorContainer 全铺，与完成态同一打底
    GameCardTone.Lose -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurface
    GameCardTone.Done -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurface
}

@Composable
private fun GameCard(group: GameGroup, onClick: () -> Unit) {
    val tone = cardToneFor(group.own.result)
    val (container, onContainer) = GameCardTonePalette(tone)
    val cardShape = RoundedCornerShape(ArcoShapes.card)
    if (tone == GameCardTone.Lose) {
        // 减红承载：整行裁成卡片轮廓，左缘 4dp error 竖条 + 其余 surfaceContainerHigh 打底
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .height(IntrinsicSize.Min),
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.error),
            )
            Card(
                onClick = onClick,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(topEnd = ArcoShapes.card, bottomEnd = ArcoShapes.card),
                colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
            ) {
                GameCardBody(group, tone, onContainer)
            }
        }
    } else {
        Card(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
        ) {
            GameCardBody(group, tone, onContainer)
        }
    }
}

@Composable
private fun GameCardBody(group: GameGroup, tone: GameCardTone, onContainer: Color) {
    val semantic = LocalSemanticColors.current
    Column(
        modifier = Modifier.padding(ArcoSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Schedule,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(ArcoSpacing.sm))
            Text(
                formatClock(group.playAt),
                style = MaterialTheme.typography.titleSmall.tabularNumbers(),
            )
            Spacer(Modifier.weight(1f))
            // 卡片首行右端胜负文本（复用既有 result_win/result_lose；完成态不出字）
            when (tone) {
                GameCardTone.Win -> Text(
                    stringResource(R.string.result_win),
                    style = MaterialTheme.typography.labelLarge,
                    color = semantic.win,
                )
                GameCardTone.Lose -> Text(
                    stringResource(R.string.result_lose),
                    style = MaterialTheme.typography.labelLarge,
                    color = semantic.lose,
                )
                GameCardTone.Done -> Unit
            }
        }
        KdaLine(group.own, secondary = onContainer.copy(alpha = 0.72f))
    }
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
