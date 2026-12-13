// 游玩页 · 两张官方指标趋势卡（2026-11-03 二拆：热度趋势 + 推荐率）。
//
// 🔴 2026-11-04 下沉：本文件从 `:app` 迁入 `jvmSharedMain`（用户裁决「Windows 版补齐热度卡片」）。
//    包名未变 ⇒ 原调用点 import 一字不改；两端组合根各自注入 [LocalHeatCard]。
//    依赖全是共享层既有件（`ArcoSectionCard` / `LineChart` / `domain.heat` / `collectAsStateWithLifecycle`）。
//
// 🔴 两张卡版式完全同构：卡片标题（titleMedium + onSurface，与「对局走势」一致）
//    → 折线图 → 动态摘要。无 KPI、无分割线、无常量脚注。
//    常量说明（官方口径 / 采样频率 / 记录起点 / 缺口纪律）统一在「我的 → 关于 → 热度数据说明」。
//
// 🔴 摘要口径不同，不能混：
//    · 热度 → **百分比变化**（2860 → 2747 = -4.0%）
//    · 推荐率 → **百分点差**（68.0% → 67.9% = -0.1 个百分点）
//    推荐率若用相对百分比会得到 -0.15%，容易被读成「降了 0.15%」，差一个数量级。
//
// 🔴 推荐率的 y 轴有**最小跨度 2 个百分点**：实测 17 天只有 68.0 / 67.9 两个值，
//    自适应 y 轴会把 0.1pp 的抖动画成满屏波动 —— 那是失真，不是数据。
package com.gimw.arco.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gimw.arco.data.heat.HeatRepository
import com.gimw.arco.data.heat.HeatSample
import com.gimw.arco.data.window.WindowPreset
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.domain.heat.HeatSummary
import com.gimw.arco.domain.heat.HeatTrendTier
import com.gimw.arco.domain.heat.RateSummary
import com.gimw.arco.domain.heat.SeriesWindow
import com.gimw.arco.domain.heat.buildSeriesWindow
import com.gimw.arco.domain.heat.heatSummaryOf
import com.gimw.arco.domain.heat.rateSummaryOf
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.components.ArcoSectionCard
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.LineChart
import com.gimw.arco.ui.components.fmtTick
import java.util.Locale
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** 云端拉取的天数上限：要覆盖「全部」档，取半年足够（每日一行，成本可忽略）。 */
private const val CLOUD_DAYS = 180

/** 推荐率 y 轴最小半跨度（百分点）：实测波动只有 0.1pp，不加保护会画成满屏抖动。 */
private const val RATE_MIN_HALF_SPAN = 1.0

// ─────────────────────────────────────────────────────────────
// 两张卡片
// ─────────────────────────────────────────────────────────────

/**
 * 热度趋势卡。
 *
 * 🔴 云端刷新只在**本卡**发起：两张卡共用同一个 [repo]，本卡在上先组合，
 *    刷新完成后 [RateCard] 会通过同一个 `seriesFlow` 拿到更新 —— 避免重复请求。
 */
@Composable
fun HeatCard(repo: HeatRepository, selection: WindowSelection, window: TimeWindow) {
    val series by repo.seriesFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(repo) {
        repo.refreshCloud(CLOUD_DAYS)
        loaded = true
    }
    TrendCardScaffold(
        titleRes = Res.string.heat_trend_title,
        series = series,
        loading = !loaded && series.isEmpty(),
        selection = selection,
        window = window,
        valueOf = { it.hotScore?.toDouble() },
        // 🔴 2026-11-18：同族刻度显示加固（场次图浮点刻度事故的审计遗留）——
        //    热度域极小时 niceTicks 可能给 0.5 步长，"%.0f" 会把 0.5 渲染成 "1"（HALF_UP）
        //    ⇒ 出现两根 "1" 刻度。fmtTick 对分数刻度显示 "0.5"，整数刻度与原 "%.0f" 逐字一致。
        yLabel = ::fmtTick,
        summaryOf = { w -> heatSummaryText(selection, window, w) },
        // 空态文案保持原样（热度卡文案不动）。
        emptyTextRes = Res.string.heat_empty,
    )
}

/** 推荐率卡：与热度趋势同构，仅取值 / y 轴标签 / 摘要口径不同。 */
@Composable
fun RateCard(repo: HeatRepository, selection: WindowSelection, window: TimeWindow) {
    val series by repo.seriesFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    TrendCardScaffold(
        titleRes = Res.string.rate_trend_title,
        series = series,
        // 刷新由 HeatCard 发起（两张卡共用 repo），本卡只等数据。
        loading = false,
        selection = selection,
        window = window,
        valueOf = { it.goodRatePct },
        yLabel = { String.format(Locale.US, "%.1f%%", it) },
        minHalfSpan = RATE_MIN_HALF_SPAN,
        summaryOf = { w -> rateSummaryText(selection, window, w) },
        // 🔴 2026-12-13（唯一允许的前端文本改动）：官方不给好评率时显示「统计中」，
        //    不再是「暂无热度数据」那种热度口径的话术。文案走 `strings.xml`，本文件只引用资源键。
        emptyTextRes = Res.string.rate_pending,
    )
}

// ─────────────────────────────────────────────────────────────
// 共用骨架
// ─────────────────────────────────────────────────────────────

@Composable
private fun TrendCardScaffold(
    titleRes: StringResource,
    series: List<HeatSample>,
    loading: Boolean,
    selection: WindowSelection,
    window: TimeWindow,
    valueOf: (HeatSample) -> Double?,
    yLabel: (Double) -> String,
    minHalfSpan: Double? = null,
    summaryOf: @Composable (SeriesWindow) -> AnnotatedString,
    /**
     * 空态文案资源（2026-12-13 新参数）。
     * 热度卡传 `heat_empty`（原样），推荐率卡传 `rate_pending`（「统计中」）。
     * 🔴 必须是 `StringResource` 而不是 `String`：文案一律走 `strings.xml`，禁止硬编码中文。
     */
    emptyTextRes: StringResource = Res.string.heat_empty,
) {
    ArcoSectionCard(titleRes) {
        if (loading) {
            Box(
                Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xl),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(ArcoSpacing.xl))
            }
            return@ArcoSectionCard
        }

        val view = remember(series, selection, window) {
            buildSeriesWindow(
                points = series.map { it.day to valueOf(it) },
                window = window,
                allPreset = selection.preset == WindowPreset.ALL,
            )
        }
        val points = view.points.map { it.second }
        val labels = view.points.map { dayLabel(it.first) }

        if (points.any { it != null }) {
            val span = minHalfSpan?.let { half -> axisSpanOf(points, half) }
            LineChart(
                data = points,
                xLabels = labels,
                fixedMin = span?.first,
                fixedMax = span?.second,
                // 🔴 > 0 时画起点虚线：左侧那段空是「窗口早于数据起点」，不是加载失败。
                dataStartIndex = view.dataStartIndex,
                yLabel = yLabel,
                emptyContent = { TrendEmptyText(emptyTextRes) },
            )
        } else {
            TrendEmptyText(emptyTextRes)
        }

        Text(
            text = summaryOf(view),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = ArcoSpacing.sm),
        )
    }
}

/**
 * 以数据中值为中心、至少覆盖 ±[half] 的 y 轴范围。
 *
 * 🔴 存在的唯一理由：推荐率 17 天只变 0.1pp，自适应 y 轴会把这点抖动画成满屏起伏。
 *    数据本身很稳，图必须看起来也很稳。
 */
private fun axisSpanOf(points: List<Double?>, half: Double): Pair<Double, Double>? {
    val values = points.filterNotNull()
    if (values.isEmpty()) return null
    val lo = values.min()
    val hi = values.max()
    val mid = (lo + hi) / 2.0
    val h = maxOf((hi - lo) / 2.0, half)
    return (mid - h) to (mid + h)
}

// ─────────────────────────────────────────────────────────────
// 摘要文案
// ─────────────────────────────────────────────────────────────

/** 热度摘要：主句 + **加粗的变化率** + 分析句。 */
@Composable
private fun heatSummaryText(
    selection: WindowSelection,
    window: TimeWindow,
    view: SeriesWindow,
): AnnotatedString {
    val range = stringResource(rangeLabelRes(selection.preset))
    return when (val s = heatSummaryOf(view.points)) {
        is HeatSummary.Trend -> {
            if (s.changePct == 0.0) {
                return AnnotatedString(stringResource(Res.string.heat_summary_no_change, range, s.last))
            }
            val headRes = when (s.tier) {
                HeatTrendTier.STRONG_UP, HeatTrendTier.MILD_UP -> Res.string.heat_summary_up
                HeatTrendTier.FLAT -> Res.string.heat_summary_flat
                else -> Res.string.heat_summary_down
            }
            // 🔴 持平档的模板只有两个占位符（区间 + 单值），涨跌档有三个（区间 + 首 + 末）。
            //    统一按三个传会让持平档的 %2$s 吃到「首值」——持平档应当报**当前值**（末值）。
            val head = if (s.tier == HeatTrendTier.FLAT) {
                stringResource(headRes, range, s.last)
            } else {
                stringResource(headRes, range, s.first, s.last)
            }
            buildAnnotatedString {
                append(head)
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(stringResource(Res.string.heat_summary_paren, signedPct(s.changePct)))
                }
                append(stringResource(Res.string.heat_summary_join, stringResource(heatAnalysisRes(s.tier))))
            }
        }

        is HeatSummary.SingleDay ->
            AnnotatedString(stringResource(Res.string.heat_summary_single_day, range, s.value))

        HeatSummary.Empty -> AnnotatedString(
            stringResource(
                if (isToday(window)) Res.string.heat_summary_today_pending else Res.string.heat_summary_empty,
            ),
        )

        HeatSummary.Incomplete -> AnnotatedString(stringResource(Res.string.heat_summary_incomplete))
    }
}

/** 推荐率摘要：主句 + **加粗的百分点差** + 分析句。 */
@Composable
private fun rateSummaryText(
    selection: WindowSelection,
    window: TimeWindow,
    view: SeriesWindow,
): AnnotatedString {
    val range = stringResource(rangeLabelRes(selection.preset))
    return when (val s = rateSummaryOf(view.points)) {
        is RateSummary.Trend -> {
            val first = pct1(s.first)
            val last = pct1(s.last)
            if (s.changePp == 0.0) {
                return AnnotatedString(stringResource(Res.string.rate_summary_no_change, range, last))
            }
            val headRes = when (s.tier) {
                HeatTrendTier.STRONG_UP, HeatTrendTier.MILD_UP -> Res.string.rate_summary_up
                HeatTrendTier.FLAT -> Res.string.rate_summary_flat
                else -> Res.string.rate_summary_down
            }
            // 🔴 同热度：持平档模板两个占位符，涨跌档三个；持平档报当前值（末值）。
            val head = if (s.tier == HeatTrendTier.FLAT) {
                stringResource(headRes, range, last)
            } else {
                stringResource(headRes, range, first, last)
            }
            buildAnnotatedString {
                append(head)
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(
                        stringResource(
                            Res.string.rate_summary_paren_pp,
                            signedPp(s.changePp),
                        ),
                    )
                }
                append(stringResource(Res.string.heat_summary_join, stringResource(rateAnalysisRes(s.tier))))
            }
        }

        is RateSummary.SingleDay ->
            AnnotatedString(stringResource(Res.string.rate_summary_single_day, range, pct1(s.value)))

        RateSummary.Empty -> AnnotatedString(
            stringResource(
                if (isToday(window)) Res.string.rate_summary_today_pending else Res.string.rate_summary_empty,
            ),
        )
    }
}

private fun rangeLabelRes(preset: WindowPreset): StringResource = when (preset) {
    WindowPreset.TODAY -> Res.string.heat_range_today
    WindowPreset.YESTERDAY -> Res.string.heat_range_yesterday
    WindowPreset.LAST_7 -> Res.string.heat_range_last7
    WindowPreset.LAST_30 -> Res.string.heat_range_last30
    WindowPreset.SEASON -> Res.string.heat_range_season
    WindowPreset.ALL -> Res.string.heat_range_all
}

private fun heatAnalysisRes(tier: HeatTrendTier): StringResource = when (tier) {
    HeatTrendTier.STRONG_UP -> Res.string.heat_analysis_strong_up
    HeatTrendTier.MILD_UP -> Res.string.heat_analysis_mild_up
    HeatTrendTier.FLAT -> Res.string.heat_analysis_flat
    HeatTrendTier.MILD_DOWN -> Res.string.heat_analysis_mild_down
    HeatTrendTier.STRONG_DOWN -> Res.string.heat_analysis_strong_down
}

private fun rateAnalysisRes(tier: HeatTrendTier): StringResource = when (tier) {
    HeatTrendTier.STRONG_UP -> Res.string.rate_analysis_strong_up
    HeatTrendTier.MILD_UP -> Res.string.rate_analysis_mild_up
    HeatTrendTier.FLAT -> Res.string.rate_analysis_flat
    HeatTrendTier.MILD_DOWN -> Res.string.rate_analysis_mild_down
    HeatTrendTier.STRONG_DOWN -> Res.string.rate_analysis_strong_down
}

/** 单日窗口且就是今天 ⇒ 「今天还没采集」比「该区间无数据」更准确。 */
private fun isToday(window: TimeWindow): Boolean =
    window.from == window.to &&
        window.from == java.time.LocalDate.now(com.gimw.arco.domain.ArcoConstants.ZONE)

/** 带符号一位小数百分比：`+5.0%` / `-4.0%`。 */
private fun signedPct(pct: Double): String {
    val sign = if (pct > 0) "+" else if (pct < 0) "-" else ""
    return sign + String.format(Locale.US, "%.1f", kotlin.math.abs(pct)) + "%"
}

/** 带符号一位小数（百分点）：`+1.2` / `-0.1`。 */
private fun signedPp(pp: Double): String {
    val sign = if (pp > 0) "+" else if (pp < 0) "-" else ""
    return sign + String.format(Locale.US, "%.1f", kotlin.math.abs(pp))
}

/** 百分比数值一位小数（不带符号）：`68.0` / `67.9`。 */
private fun pct1(value: Double): String = String.format(Locale.US, "%.1f", value)

/** 趋势空态：图表同宽居中一行文案（文案由调用方指定，热度卡/推荐率卡不同）。 */
@Composable
private fun TrendEmptyText(textRes: StringResource) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = ArcoSpacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(textRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** sampled_day「yyyy-MM-dd」⇒「MM-dd」；非该形态原样返回。 */
private fun dayLabel(day: String): String =
    if (day.length >= 10 && day[4] == '-' && day[7] == '-') day.substring(5, 10) else day
