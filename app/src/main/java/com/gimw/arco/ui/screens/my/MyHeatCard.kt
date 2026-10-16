// T4-HEAT-UI 「我的」页 · 奇域热度卡片：当前热度 / 推荐率 KPI + 热度趋势折线 + 来源脚注。
// 🔴 诚实口径（用户审批清单纪律）：官方 `--`（null）永不折算成 0；fetchOfficial 返回 null 时
// 无法区分「官方 --」与「网络失败」⇒ 以本地序列判定：本地有 ⇒ heat_note_no_data，本地也空 ⇒ heat_load_failed。
package com.gimw.arco.ui.screens.my

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gimw.arco.data.gateway.LevelHeatClient
import com.gimw.arco.data.heat.createHeatRepository
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.KpiTile
import com.gimw.arco.ui.components.LineChart
import java.util.Locale
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun MyHeatCard() {
    val context = LocalContext.current
    val repo = remember(context) { createHeatRepository(context) }
    val series by repo.seriesFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    var snapshot by remember { mutableStateOf<LevelHeatClient.HeatSnapshot?>(null) }
    var officialLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(repo) {
        snapshot = repo.fetchOfficial()
        officialLoaded = true
        repo.refreshCloud(30)
    }

    SectionCard(title = stringResource(Res.string.my_section_heat)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = ArcoSpacing.lg)) {
            if (!officialLoaded) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xl),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(ArcoSpacing.xl))
                }
            } else {
                val snap = snapshot
                if (snap != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
                    ) {
                        snap.hotScore?.let {
                            KpiTile(
                                label = stringResource(Res.string.heat_current_label),
                                value = it.toString(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        snap.goodRatePct?.let {
                            KpiTile(
                                label = stringResource(Res.string.heat_good_rate_label),
                                value = formatGoodRate(it),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (snap.hotScore == null || snap.goodRatePct == null) {
                        Text(
                            stringResource(Res.string.heat_note_no_data),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = ArcoSpacing.xs),
                        )
                    }
                } else {
                    Text(
                        stringResource(
                            if (series.isNotEmpty()) Res.string.heat_note_no_data else Res.string.heat_load_failed,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = ArcoSpacing.xs),
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = ArcoSpacing.sm))
                Text(
                    stringResource(Res.string.heat_trend_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                // 🔴 null 原样透传 ⇒ LineChart 断点，不插值、不补 0。
                val points: List<Double?> = series.map { it.hotScore?.toDouble() }
                val labels = series.map { dayLabel(it.day) }
                if (points.count { it != null } >= 2) {
                    LineChart(
                        data = points,
                        xLabels = labels,
                        yLabel = { String.format(Locale.US, "%.0f", it) },
                        emptyContent = { HeatEmptyText() },
                    )
                } else {
                    // 非空值 <2 ⇒ 折线看不出形状（云侧首用可能仅 1 天）⇒ 统一 heat_empty。
                    HeatEmptyText()
                }
                Text(
                    stringResource(Res.string.heat_note_official),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = ArcoSpacing.sm, bottom = ArcoSpacing.md),
                )
            }
        }
    }
}

/** 趋势空态：图表同宽居中一行文案（也用作 LineChart.emptyContent）。 */
@Composable
private fun HeatEmptyText() {
    Box(
        Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(Res.string.heat_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** sampled_day「yyyy-MM-dd」⇒「MM-dd」（与既有图表标签口径一致）；非该形态原样返回。 */
private fun dayLabel(day: String): String =
    if (day.length >= 10 && day[4] == '-' && day[7] == '-') day.substring(5, 10) else day

/** 推荐率：保留 1 位小数、去无意义尾零（87.0 ⇒ "87%"）。 */
private fun formatGoodRate(pct: Double): String {
    val s = String.format(Locale.US, "%.1f", pct)
    return (if (s.endsWith(".0")) s.dropLast(2) else s) + "%"
}
