// 赛季管理二级页（规格 §8.5.1）：官方赛季列表 + 顶部 [重新抓取赛季] + 空态。
// 🔴 官方赛季不可删除、不可编辑 ⇒ 本页没有任何编辑/删除控件（§7.4 赛季唯一来源是公告流水线）。
// 🔴 空态只有「尚未捕获到赛季 + 上次成功抓取时间 + [重新抓取]」，§7.4 不提供任何自建/占位入口，也不写占位承诺文案。
package com.gimw.arco.ui.screens.season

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
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.tabularNumbers
import com.gimw.arco.ui.login.LocalAccounts
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val seasonDateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.US)

/** epoch 秒 → Asia/Shanghai 的 `yyyy/MM/dd HH:mm`；null（端点不可得）→ 「—」，不编造。 */
private fun formatEndpoint(epochSecond: Long?): String =
    epochSecond?.let { ZonedDateTime.ofInstant(Instant.ofEpochSecond(it), ArcoConstants.ZONE).format(seasonDateTimeFormatter) }
        ?: EM_DASH

private const val EM_DASH = "—"

@Composable
fun SeasonScreen(onBack: () -> Unit) {
    val current = LocalAccounts.current.firstOrNull { it.isCurrent }
    if (current == null) {
        // 登录失效由 Gate 跳墙，本页只留白（与首页同一处理）
        Box(Modifier.fillMaxSize())
        return
    }
    val vm: SeasonViewModel = viewModel(
        key = "seasons_${current.gameUid}",
        factory = SeasonViewModel.factory(current.gameUid),
    )
    SeasonContent(vm, onBack)
}

@Composable
private fun SeasonContent(vm: SeasonViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = centeredMaxWidth().fillMaxSize(),
        contentPadding = PaddingValues(ArcoSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        item(key = "retry") {
            RetrySection(
                phase = state.phase,
                onRetry = vm::retry,
            )
        }

        if (state.ready && state.seasons.isEmpty()) {
            item(key = "empty") { EmptySection(state.lastSuccessAtMs, onRetry = vm::retry) }
        } else {
            state.seasons.forEach { season ->
                item(key = season.seasonKey) { SeasonCard(season) }
            }
        }

        item(key = "back") {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.action_back))
            }
        }
    }
}

@Composable
private fun RetrySection(phase: CapturePhase, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
    ) {
        Button(
            onClick = onRetry,
            enabled = phase != CapturePhase.Running,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (phase == CapturePhase.Running) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(stringResource(Res.string.season_retry))
        }
        when (phase) {
            CapturePhase.Running -> Text(
                stringResource(Res.string.season_capturing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            CapturePhase.Failed -> Text(
                stringResource(Res.string.season_capture_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )

            CapturePhase.Idle -> Unit
        }
    }
}

@Composable
private fun EmptySection(lastSuccessAtMs: Long?, onRetry: () -> Unit) {
    Card(shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
        ) {
            Text(
                stringResource(Res.string.season_empty_title),
                style = MaterialTheme.typography.titleMedium,
            )
            lastSuccessAtMs?.let {
                Text(
                    stringResource(Res.string.season_empty_last_success, formatMillis(it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.season_retry_again))
            }
        }
    }
}

private fun formatMillis(epochMilli: Long): String =
    ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMilli), ArcoConstants.ZONE).format(seasonDateTimeFormatter)

@Composable
private fun SeasonCard(season: SeasonEntity) {
    Card(shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    season.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Badge { Text(stringResource(Res.string.season_badge_official)) }
            }
            Text(
                stringResource(Res.string.season_version, season.versionLabel ?: EM_DASH),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 🔴 赛季全程放**第一位**（2026-10-18 裁决，规格 §2.3.1）：全程是主口径，
            //    下面三行是它的明细拆分（准备期 + 游玩期 + 展示期 = 全程，首尾相接无断档）。
            ScheduleLine(Res.string.season_field_whole, season.wholeStart, season.wholeEnd)
            ScheduleLine(Res.string.season_field_prep, season.prepStart, season.prepEnd)
            ScheduleLine(Res.string.season_field_play, season.playStart, season.playEnd)
            ScheduleLine(Res.string.season_field_show, season.showStart, season.showEnd)
            val annId = season.annId
            if (annId != null) {
                Text(
                    stringResource(Res.string.season_ann_id, annId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ScheduleLine(labelRes: StringResource, start: Long?, end: Long?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
    ) {
        Text(
            stringResource(labelRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "${formatEndpoint(start)} ~ ${formatEndpoint(end)}",
            style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
        )
    }
}

/** 宽屏（≥600dp）把内容宽度夹到 600dp，窄页满宽。 */
@Composable
private fun centeredMaxWidth(): Modifier {
    val widthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return if (widthDp >= 600.dp) {
        Modifier.fillMaxWidth().widthIn(max = 600.dp)
    } else {
        Modifier.fillMaxWidth()
    }
}
