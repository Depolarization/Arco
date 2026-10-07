// Canvas 自绘四图（规格 §8.0.4）：BarChart 场次趋势 / LineChart 胜率·KDA / ActivityHoursChart 活跃时段
// / ResultTimeline 对局色块条。🔴 全部自绘，不引第三方图表库；不做 tooltip / 缩放（v1）。
// 🔴 哑组件：数据全靠参数（已是格式化值/计数），组件内无中文、无硬编码文案；空数据默认不画坐标轴。
// 🔴 数值轴标签统一 tnum 等宽；配色仅 semantic.win/lose、primary、onSurfaceVariant、outlineVariant。
package com.gimw.arco.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.gimw.arco.ui.theme.LocalSemanticColors
import kotlin.math.ceil
import kotlin.math.max

// X 轴标签等间隔抽样（首末必显）：按可用宽度和估算标签宽算最多能放几个，再决定步长。
private fun sampleLabelIndices(count: Int, maxLabels: Int): List<Int> {
    if (count <= 0) return emptyList()
    if (maxLabels < 2) return listOf(0)
    if (count <= maxLabels) return (0 until count).toList()
    val stride = ceil((count - 1).toDouble() / (maxLabels - 1)).toInt().coerceAtLeast(1)
    val out = LinkedHashSet<Int>()
    var i = 0
    while (i < count) {
        out.add(i)
        i += stride
    }
    out.add(count - 1) // 末必显
    return out.toList().sorted()
}

// ── 1. 场次趋势（柱）────────────────────────────────────────────
// 高 160dp；柱宽 8dp / 圆角 4dp / primary；X 轴标签 labelSmall onSurfaceVariant（过密等间隔抽样、首末必显）。
@Composable
fun BarChart(
    data: List<Pair<String, Double>>,
    modifier: Modifier = Modifier,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    val isEmpty = data.isEmpty() || data.all { it.second <= 0.0 }
    Box(modifier = modifier.fillMaxWidth().height(160.dp)) {
        if (isEmpty) {
            emptyContent?.invoke()
            return@Box
        }
        val scheme = MaterialTheme.colorScheme
        val labelStyle = MaterialTheme.typography.labelSmall
        val measurer = rememberTextMeasurer()
        val values = data.map { it.second }
        val maxV = values.max().coerceAtLeast(1.0)
        val labelReserveDp = 16.dp

        Canvas(Modifier.fillMaxSize()) {
            val labelReserve = with(density) { labelReserveDp.toPx() }
            val plotH = size.height - labelReserve
            val slot = size.width / data.size
            val barW = with(density) { 8.dp.toPx() }
            val corner = CornerRadius(with(density) { 4.dp.toPx() })

            data.forEachIndexed { i, (_, v) ->
                val barH = if (maxV > 0) (v / maxV * plotH).toFloat() else 0f
                val cx = slot * (i + 0.5f)
                drawRoundRect(
                    color = scheme.primary,
                    topLeft = Offset(cx - barW / 2f, plotH - barH),
                    size = Size(barW, barH),
                    cornerRadius = corner,
                )
            }

            val maxLabels = (size.width / with(density) { 40.dp.toPx() }).toInt().coerceAtLeast(1)
            sampleLabelIndices(data.size, maxLabels).forEach { i ->
                val cx = slot * (i + 0.5f)
                drawLabel(measurer, data[i].first, labelStyle, scheme.onSurfaceVariant, cx, plotH + labelReserve / 2f)
            }
        }
    }
}

// ── 2. 胜率 / KDA 趋势（折线）────────────────────────────────────
// 高 160dp；2dp stroke 圆角连接；data List<Double?>（null=缺口断开）；baseline 传 0.5 画 1dp 虚线基准；
// Y 轴按数据 min/max 自动取域并留 5% 余量；数值轴标签 labelSmall tnum。
@Composable
fun LineChart(
    data: List<Double?>,
    modifier: Modifier = Modifier,
    baseline: Double? = null,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    val present = data.filterNotNull()
    val isEmpty = present.isEmpty()
    Box(modifier = modifier.fillMaxWidth().height(160.dp)) {
        if (isEmpty) {
            emptyContent?.invoke()
            return@Box
        }
        val scheme = MaterialTheme.colorScheme
        val labelStyle = MaterialTheme.typography.labelSmall.tabularNumbers()
        val measurer = rememberTextMeasurer()

        // Y 取域：数据 min/max（含基准线，保证虚线可见），上下各留 5% 余量
        var lo = present.min()
        var hi = present.max()
        if (baseline != null) {
            lo = minOf(lo, baseline)
            hi = maxOf(hi, baseline)
        }
        if (lo == hi) {
            lo -= 0.5
            hi += 0.5
        }
        val pad = (hi - lo) * 0.05
        lo -= pad
        hi += pad

        Canvas(Modifier.fillMaxSize()) {
            val lineH = measurer.measure(fmt(hi), labelStyle).size.height
            val axisW = with(density) { 34.dp.toPx() }
            val plotL = axisW
            val plotR = size.width
            val plotT = lineH + with(density) { 2.dp.toPx() }
            val plotB = size.height
            val plotW = (plotR - plotL).coerceAtLeast(1f)
            val plotH = (plotB - plotT).coerceAtLeast(1f)

            fun xAt(i: Int): Float =
                if (data.size == 1) plotL + plotW / 2f else plotL + plotW * i / (data.size - 1)

            fun yAt(v: Double): Float =
                (plotT + plotH * (1f - ((v - lo) / (hi - lo)).toFloat()))

            // 数值轴标签（顶=hi / 底=lo），左对齐、tnum 等宽
            drawText(
                textLayoutResult = measurer.measure(fmt(hi), labelStyle),
                color = scheme.onSurfaceVariant,
                topLeft = Offset(0f, 0f),
            )
            drawText(
                textLayoutResult = measurer.measure(fmt(lo), labelStyle),
                color = scheme.onSurfaceVariant,
                topLeft = Offset(0f, plotB - lineH),
            )

            // 基准线：1dp outlineVariant 虚线
            if (baseline != null) {
                val by = yAt(baseline)
                drawLine(
                    color = scheme.outlineVariant,
                    start = Offset(plotL, by),
                    end = Offset(plotR, by),
                    strokeWidth = with(density) { 1.dp.toPx() },
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                )
            }

            // 折线：null 断开，逐段成 path
            val stroke = Stroke(
                width = with(density) { 2.dp.toPx() },
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
            var path: Path? = null
            for (i in data.indices) {
                val v = data[i]
                if (v == null) {
                    path?.let { drawPath(it, scheme.primary, style = stroke) }
                    path = null
                } else {
                    val p = path ?: Path().also { it.moveTo(xAt(i), yAt(v)) }
                    if (path == null) path = p else p.lineTo(xAt(i), yAt(v))
                }
            }
            path?.let { drawPath(it, scheme.primary, style = stroke) }
        }
    }
}

// ── 3. 活跃时段（24 桶柱图）────────────────────────────────────
// 高 96dp；桶宽自适应；当前小时桶 primary，其余 onSurfaceVariant 50% alpha；X 轴可只标 0/6/12/18。
@Composable
fun ActivityHoursChart(
    counts: IntArray,
    currentHour: Int,
    modifier: Modifier = Modifier,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    val isEmpty = counts.isEmpty() || counts.all { it <= 0 }
    Box(modifier = modifier.fillMaxWidth().height(96.dp)) {
        if (isEmpty) {
            emptyContent?.invoke()
            return@Box
        }
        val scheme = MaterialTheme.colorScheme
        val labelStyle = MaterialTheme.typography.labelSmall.tabularNumbers()
        val measurer = rememberTextMeasurer()
        val maxV = counts.max().coerceAtLeast(1)
        val labelReserveDp = 14.dp

        Canvas(Modifier.fillMaxSize()) {
            val labelReserve = with(density) { labelReserveDp.toPx() }
            val plotH = size.height - labelReserve
            val slot = size.width / counts.size
            val gap = with(density) { 2.dp.toPx() }
            val barW = (slot - gap).coerceAtLeast(1f)

            counts.forEachIndexed { h, c ->
                val barH = if (c > 0) (c.toDouble() / maxV * plotH).toFloat() else 0f
                val x = slot * h + gap / 2f
                drawRoundRect(
                    color = if (h == currentHour) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    topLeft = Offset(x, plotH - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(with(density) { 2.dp.toPx() }),
                )
            }

            intArrayOf(0, 6, 12, 18).filter { it < counts.size }.forEach { h ->
                drawLabel(measurer, h.toString(), labelStyle, scheme.onSurfaceVariant, slot * (h + 0.5f), plotH + labelReserve / 2f)
            }
        }
    }
}

// ── 4. 对局色块条（时间线）────────────────────────────────────
// 高 40dp；每局一个 6dp 宽竖块，按结果着色，圆角 1dp，时间从左到右。空态由调用方处理。
// 🔴 颜色非唯一载体：调用方在别处用 ResultTag 文字逐局标注；这里可传 contentDescription（如「共 N 局」）。
@Composable
fun ResultTimeline(
    results: List<String?>,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    if (results.isEmpty()) return

    val semantic = LocalSemanticColors.current
    val scheme = MaterialTheme.colorScheme
    val mod = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Canvas(modifier = mod.fillMaxWidth().height(40.dp)) {
        val n = results.size
        val blockW = with(density) { 6.dp.toPx() }
        val corner = CornerRadius(with(density) { 1.dp.toPx() })
        // 优先固定 6dp + 间距；放不下时压缩步长以适配宽度，保证不裁切。
        val naturalGap = with(density) { 2.dp.toPx() }
        val step = ((size.width) / n).coerceIn(blockW, blockW + naturalGap)

        results.forEachIndexed { i, r ->
            val x = i * step + (step - blockW) / 2f
            drawRoundRect(
                color = resultColor(r, semantic.win, semantic.lose, scheme.onSurfaceVariant, scheme.outlineVariant),
                topLeft = Offset(x, 0f),
                size = Size(blockW, size.height),
                cornerRadius = corner,
            )
        }
    }
}

private fun resultColor(
    result: String?,
    win: Color,
    lose: Color,
    neutral: Color,
    hairline: Color,
): Color = when (result) {
    "WIN" -> win
    "LOSE" -> lose
    "FINISHED" -> neutral
    "UNFINISHED" -> hairline
    else -> hairline.copy(alpha = 0.5f) // null → UNKNOWN
}

private fun fmt(v: Double): String = String.format("%.2f", v)

// 以 cx 水平居中、cy 垂直居中绘制轴标签（labelSmall 单行）。
private fun DrawScope.drawLabel(
    measurer: androidx.compose.ui.text.TextMeasurer,
    text: String,
    style: TextStyle,
    color: Color,
    cx: Float,
    cy: Float,
) {
    val m = measurer.measure(text, style)
    drawText(
        textLayoutResult = m,
        color = color,
        topLeft = Offset(cx - m.size.width / 2f, cy - m.size.height / 2f),
    )
}
