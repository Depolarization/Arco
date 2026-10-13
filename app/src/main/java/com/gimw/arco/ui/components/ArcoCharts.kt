// Canvas 自绘图表（规格 §8.0.4 / T9 §4–§5）：BarChart 场次趋势 / LineChart 胜率·KDA / ActivityHoursChart 活跃时段
// / ResultFlow 对局走势色块流。🔴 全部自绘，不引第三方图表库；不做 tooltip / 缩放（v1）。
// 🔴 哑组件：数据全靠参数（已是格式化值/计数），组件内无中文、无硬编码文案；空数据默认不画坐标轴；时间标签全由调用方传入。
// 🔴 BarChart / LineChart 共享统一坐标骨架（ChartFrame）：动态左距（Y 标签实测宽 + 6dp）、右 6dp 留白、底 18dp X 轴、横向网格线、轴线 outlineVariant。
// 🔴 数值轴标签统一 tnum 等宽；配色仅 semantic.win/lose、primary、onSurfaceVariant、outlineVariant。
package com.gimw.arco.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import com.gimw.arco.domain.util.niceTicks
import com.gimw.arco.ui.theme.LocalSemanticColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

// X 轴标签抽样：先按可用宽度定步长，再**等分取整**把标签均匀撒到 [0, count-1] 上。
// 🔴 旧实现「步进累加 + 末必显 add」会把余量全堆到末端（20 点/步长 3 ⇒ 18 与 19 相邻叠字），
//    且抽样间隙本身不均。等分取整让首末必显、取整误差均摊到每个间隙（实测 7 点全显、
//    21 点步长 4 ⇒ 0/4/8/12/16/20，中心间距完全一致）。
private fun sampleLabelIndices(count: Int, maxLabels: Int): List<Int> {
    if (count <= 0) return emptyList()
    if (maxLabels < 2) return listOf(0)
    if (count <= maxLabels) return (0 until count).toList()
    val stride = ceil((count - 1).toDouble() / (maxLabels - 1)).toInt().coerceAtLeast(1)
    // 该步长下实际放得下的标签数（≥2 才等分得开）
    val n = ((count - 1) / stride + 1).coerceIn(2, count)
    val out = LinkedHashSet<Int>()
    var j = 0
    while (j < n) {
        out.add(round(j * (count - 1).toDouble() / (n - 1)).toInt().coerceIn(0, count - 1))
        j++
    }
    return out.toList().sorted()
}

/**
 * 首末 X 标签的**居中所需半宽 inset**（左, 右）：绘图区两端各让出半个标签宽，
 * 边缘标签就能以锚点居中绘制且不出画布 ⇒ 标签间距与中间完全一致。
 *
 * 🔴 旧实现用「标签盒边界 clamp」防出界，首末标签各被内推半个字宽：7 天视图两端间隙
 *    比中间小 ~25%（实测中心距 [101,122,132,129,123,103]），「10-07 10-08」糊成一片；
 *    20 天视图同样「两边稠密、中间稀疏」。inset 方案让间隙回归锚点均匀。
 * 🔴 柱/线统一 w/2（不按柱槽减免）：否则线图 inset=w/2、柱图 inset 随槽宽变化，
 *    同一 section 内三图 plotL 仍不相等——2026-10-13 统一几何的核心要求。
 */
private fun edgeLabelInsets(
    sampled: List<Int>,
    xLabels: List<String>,
    measurer: androidx.compose.ui.text.TextMeasurer,
    labelStyle: TextStyle,
): Pair<Float, Float> {
    if (sampled.isEmpty() || xLabels.isEmpty()) return 0f to 0f
    val wFirst = measurer.measure(xLabels[sampled.first()], labelStyle).size.width
    val wLast = measurer.measure(xLabels[sampled.last()], labelStyle).size.width
    return wFirst / 2f to wLast / 2f
}

// ── 统一坐标骨架（T9 §4）────────────────────────────────────────
// 绘图区 = ChartFrame；tick 处画贯穿网格线 + 左轴标签；底轴画轴线 + X 标签（bar 槽中心 / 点位对齐）。
private class ChartFrame(
    val plotL: Float,
    val plotR: Float,
    val plotT: Float,
    val plotB: Float,
    val lo: Double,
    val hi: Double,
) {
    val plotW: Float get() = (plotR - plotL).coerceAtLeast(1f)
    val plotH: Float get() = (plotB - plotT).coerceAtLeast(1f)

    fun yOf(v: Double): Float =
        (plotT + plotH * (1f - ((v - lo) / (hi - lo)).toFloat()))
}

private data class YAxis(val lo: Double, val hi: Double, val ticks: List<Double>)

// Y 取域：fixedMin/fixedMax 优先，其次 yTicks 端点，最后数据 min/max 的 niceTicks；单点域双向撑开避免除零。
private fun yAxisOf(
    present: List<Double>,
    fixedMin: Double?,
    fixedMax: Double?,
    yTicks: List<Double>?,
): YAxis {
    val ticks = when {
        yTicks != null -> yTicks
        present.isEmpty() -> listOf(0.0, 1.0)
        else -> niceTicks(present.min(), present.max())
    }
    var lo = fixedMin ?: ticks.first()
    var hi = fixedMax ?: ticks.last()
    if (hi <= lo) {
        lo -= 0.5
        hi += 0.5
    }
    return YAxis(lo, hi, ticks)
}

private fun DrawScope.drawFrame(
    frame: ChartFrame,
    ticks: List<Double>,
    measurer: androidx.compose.ui.text.TextMeasurer,
    labelStyle: TextStyle,
    scheme: androidx.compose.material3.ColorScheme,
    xCount: Int,
    barSlots: Boolean,
    xLabels: List<String>,
    sampled: List<Int>,
    xLabelAt: (Float, Int) -> Float,
    yLabel: (Double) -> String = ::fmtTick,
) {
    val grid = scheme.outlineVariant.copy(alpha = 0.5f)
    val axisW = with(density) { 1.dp.toPx() }
    val barW = if (barSlots) frame.plotW / xCount.coerceAtLeast(1) else 0f

    ticks.forEachIndexed { idx, t ->
        val y = frame.yOf(t).coerceIn(frame.plotT, frame.plotB)
        if (idx > 0) drawLine(grid, Offset(frame.plotL, y), Offset(frame.plotR, y), axisW)
        val m = measurer.measure(yLabel(t), labelStyle)
        val isBottom = idx == ticks.lastIndex
        // 🔴 底端刻度标签：底缘贴在轴线上方 2dp，不再骑线居中（旧实现与 X 轴首标签
        //    在原点垂直净距仅 ~2px，「0%」与「10-07」直角相贴——2026-10-13 用户实测）。
        //    非底端：垂直居中于 tick；顶缘 clamp≥0 防画布裁切（R3 记录的脆弱点）。
        val labelTop = if (isBottom) {
            y - with(density) { 2.dp.toPx() } - m.size.height
        } else {
            (y - m.size.height / 2f).coerceAtLeast(0f)
        }
        drawText(m, scheme.onSurfaceVariant, Offset(frame.plotL - m.size.width - with(density) { 6.dp.toPx() }, labelTop))
    }
    drawLine(scheme.outlineVariant, Offset(frame.plotL, frame.plotB), Offset(frame.plotR, frame.plotB), axisW)

    if (sampled.isNotEmpty()) {
        val reservePx = with(density) { labelReserve.toPx() }
        val cy = frame.plotB + reservePx / 2f
        // sampled 由调用方按「等分取整 + 边缘 inset 后的最终绘图区」预算；
        // 边缘标签已被 inset 保证可以锚点居中，clamp 仅作理论兜底。
        sampled.forEach { i ->
            val m = measurer.measure(xLabels[i], labelStyle)
            val cx = xLabelAt(barW, i)
            val left = (cx - m.size.width / 2f).coerceIn(0f, size.width - m.size.width)
            drawText(m, scheme.onSurfaceVariant, Offset(left, cy - m.size.height / 2f))
        }
    }
}

private val labelReserve = 20.dp

// ── 1. 场次趋势（柱）────────────────────────────────────────────
// 高 160dp；Y 域 [0, niceTicks(最大桶场次)]；柱 ≤8dp 宽 / 4dp 顶圆角 / primary；空桶 0 高。
// 🔴 2026-10-13 回退：曾把「section 公共左沟下界」（按胜率最宽刻度 "100%" 测得）也套给
//    柱图，实测偏差反而更大——场次 Y 标签只有 1–3 字符，强推公共左沟把绘图区左缘右移
//    ~120px、宽度缩水，槽中心随之外移 ⇒ 用户裁决场次回退本设计：左沟 = 自测 Y 标签宽 + 6dp。
@Composable
fun BarChart(
    data: List<Pair<String, Double>>,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    val isEmpty = data.isEmpty() || data.all { it.second <= 0.0 }
    val mod = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }
    Box(modifier = mod.fillMaxWidth().height(160.dp)) {
        if (isEmpty) {
            emptyContent?.invoke()
            return@Box
        }
        val scheme = MaterialTheme.colorScheme
        val labelStyle = MaterialTheme.typography.labelSmall.tabularNumbers()
        val measurer = rememberTextMeasurer()
        val ticks = niceTicks(0.0, data.maxOf { it.second }.coerceAtLeast(1.0))
        val yAxis = YAxis(0.0, ticks.last(), ticks)

        Canvas(Modifier.height(160.dp).fillMaxWidth()) {
            val labelGap = with(density) { 6.dp.toPx() }
            val edgePx = with(density) { 6.dp.toPx() }
            val yLabelWidth = yAxis.ticks.maxOf { t -> measurer.measure(fmtTick(t), labelStyle).size.width }
            // 左沟 = 本图 Y 标签实测宽 + 间隙（2026-10-13 回退：不再套 section 公共下界，
            // 场次 Y 标签窄，旧设计自测左沟下绘图区最宽、标签远离 Y 轴「0」，正是用户认可的范本形态）
            val plotLpx = yLabelWidth + labelGap
            val plotRpx = size.width - edgePx
            val labels = data.map { it.first }
            // 先抽样 + 量首末标签宽 ⇒ 两端各让半字宽（edgeLabelInsets），再建 frame。
            // 顺序不可换：inset 要改 plotL/plotR，而 data 与 drawFrame 都按最终 frame 画。
            val maxLabels = ((plotRpx - plotLpx) / with(density) { 40.dp.toPx() }).toInt().coerceAtLeast(1)
            val sampled = sampleLabelIndices(data.size, maxLabels)
            val (insetL, insetR) = edgeLabelInsets(
                sampled, labels, measurer = measurer, labelStyle = labelStyle,
            )
            val frame = ChartFrame(
                plotL = plotLpx + insetL,
                plotR = plotRpx - insetR,
                plotT = with(density) { 2.dp.toPx() },
                plotB = size.height - with(density) { labelReserve.toPx() },
                lo = yAxis.lo,
                hi = yAxis.hi,
            )
            // 🔴 柱宽自适应：≤8dp，且随槽宽收缩（30/60 天桶 slot 可能 <8dp，旧固定宽会相叠成实心带）
            val slot = frame.plotW / data.size
            val barW = min(
                with(density) { 8.dp.toPx() },
                (slot - with(density) { 2.dp.toPx() }).coerceAtLeast(with(density) { 2.dp.toPx() }),
            )
            data.forEachIndexed { i, (_, v) ->
                val barH = if (v > frame.lo) ((v - frame.lo) / (frame.hi - frame.lo) * frame.plotH).toFloat() else 0f
                val cx = frame.plotL + slot * (i + 0.5f)
                drawRoundRect(
                    color = scheme.primary,
                    topLeft = Offset(cx - barW / 2f, frame.plotB - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(with(density) { 4.dp.toPx() }),
                )
            }
            drawFrame(
                frame = frame,
                ticks = yAxis.ticks,
                measurer = measurer,
                labelStyle = labelStyle,
                scheme = scheme,
                xCount = data.size,
                barSlots = true,
                xLabels = labels,
                sampled = sampled,
                xLabelAt = { slotW, i -> frame.plotL + slotW * (i + 0.5f) },
            )
        }
    }
}

// ── 2. 胜率 / KDA 趋势（折线）──────────────────────────────────
// 高 160dp；2dp 圆角折线 + 每非空点 3dp primary 圆点；null=缺口断开。
// fixedMin/fixedMax/yTicks 由调用方定域；confidence=逐桶 Wilson 带（primary 12%，n=0 桶无带）；baseline=1dp 虚线。
@Composable
fun LineChart(
    data: List<Double?>,
    xLabels: List<String>,
    modifier: Modifier = Modifier,
    fixedMin: Double? = null,
    fixedMax: Double? = null,
    yTicks: List<Double>? = null,
    yLabel: (Double) -> String = { String.format(Locale.US, "%.2f", it) },
    confidence: List<ClosedFloatingPointRange<Double>?> = List(data.size) { null },
    baseline: Double? = null,
    contentDescription: String? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    yGutterFloorPx: Float? = null,
) {
    val present = data.filterNotNull()
    val isEmpty = present.isEmpty()
    val mod = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }
    Box(modifier = mod.fillMaxWidth().height(160.dp)) {
        if (isEmpty) {
            emptyContent?.invoke()
            return@Box
        }
        val scheme = MaterialTheme.colorScheme
        val labelStyle = MaterialTheme.typography.labelSmall.tabularNumbers()
        val measurer = rememberTextMeasurer()
        require(xLabels.size == data.size) { "xLabels.size(${xLabels.size}) must == data.size($data.size)" }
        val axis = yAxisOf(present, fixedMin, fixedMax, yTicks)

        Canvas(Modifier.height(160.dp).fillMaxWidth()) {
            val labelGap = with(density) { 6.dp.toPx() }
            val edgePx = with(density) { 6.dp.toPx() }
            val yLabelWidth = axis.ticks.maxOf { t -> measurer.measure(yLabel(t), labelStyle).size.width }
            // 左沟 = max(自测 Y 标签宽 + 间隙, section 公共下界) ⇒ 胜率/KDA 两图左缘严格一致
            // （公共下界按胜率固定刻度 "100%" 测得；KDA 自测通常更窄， floor 保证两图对齐）
            val plotLpx = max(yLabelWidth + labelGap, yGutterFloorPx ?: 0f)
            val plotRpx = size.width - edgePx
            // 先抽样 + 量首末标签宽 ⇒ 两端各让半字宽，让边缘标签也以锚点居中（首锚点=plotL、
            // 末锚点=plotR，不 inset 就会被 clamp 内推半个字宽 ⇒ 两端间隙比中间紧一截）。
            val maxLabels = ((plotRpx - plotLpx) / with(density) { 40.dp.toPx() }).toInt().coerceAtLeast(1)
            val sampled = sampleLabelIndices(data.size, maxLabels)
            val (insetL, insetR) = edgeLabelInsets(
                sampled, xLabels, measurer = measurer, labelStyle = labelStyle,
            )
            val frame = ChartFrame(
                plotL = plotLpx + insetL,
                plotR = plotRpx - insetR,
                plotT = with(density) { 2.dp.toPx() },
                plotB = size.height - with(density) { labelReserve.toPx() },
                lo = axis.lo,
                hi = axis.hi,
            )
            fun xAt(i: Int): Float =
                if (data.size == 1) frame.plotL + frame.plotW / 2f
                else frame.plotL + frame.plotW * i / (data.size - 1)

            // 置信带：相邻非空带桶之间「上界正向 + 下界反向」闭合多边形；单点带退化为竖条；primary 12% alpha
            val band = scheme.primary.copy(alpha = 0.12f)
            val bandStroke = with(density) { 1.dp.toPx() }
            data.forEachIndexed { i, v ->
                val r = confidence.getOrNull(i)
                if (v == null || r == null) return@forEachIndexed
                val next = (i + 1 until data.size).firstOrNull { data[it] != null && confidence.getOrNull(it) != null }
                if (next == null) {
                    drawLine(band, Offset(xAt(i), frame.yOf(r.start)), Offset(xAt(i), frame.yOf(r.endInclusive)), bandStroke)
                } else {
                    val r1 = confidence[next]!!
                    val path = Path().apply {
                        moveTo(xAt(i), frame.yOf(r.endInclusive))
                        lineTo(xAt(next), frame.yOf(r1.endInclusive))
                        lineTo(xAt(next), frame.yOf(r1.start))
                        lineTo(xAt(i), frame.yOf(r.start))
                        close()
                    }
                    drawPath(path, band)
                    drawLine(band, Offset(xAt(i), frame.yOf(r.start)), Offset(xAt(i), frame.yOf(r.endInclusive)), bandStroke)
                    drawLine(band, Offset(xAt(next), frame.yOf(r1.start)), Offset(xAt(next), frame.yOf(r1.endInclusive)), bandStroke)
                }
            }

            // 基准线：1dp outlineVariant 虚线
            if (baseline != null && baseline in axis.lo..axis.hi) {
                val by = frame.yOf(baseline)
                drawLine(
                    color = scheme.outlineVariant,
                    start = Offset(frame.plotL, by),
                    end = Offset(frame.plotR, by),
                    strokeWidth = with(density) { 1.dp.toPx() },
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                )
            }

            drawFrame(
                frame = frame,
                ticks = axis.ticks,
                measurer = measurer,
                labelStyle = labelStyle,
                scheme = scheme,
                xCount = data.size,
                barSlots = false,
                xLabels = xLabels,
                sampled = sampled,
                xLabelAt = { _, i -> xAt(i) },
                yLabel = yLabel,
            )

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
                    val cur = path ?: Path().apply { moveTo(xAt(i), frame.yOf(v)) }.also { path = it }
                    cur.lineTo(xAt(i), frame.yOf(v))
                }
            }
            path?.let { drawPath(it, scheme.primary, style = stroke) }

            // 数据点：3dp primary 实心圆
            val dotR = with(density) { 3.dp.toPx() }
            data.forEachIndexed { i, v ->
                if (v != null) drawCircle(scheme.primary, dotR, Offset(xAt(i), frame.yOf(v)))
            }
        }
    }
}

// ── 3. 活跃时段（24 桶柱图）────────────────────────────────────
// 高 96dp；桶宽自适应；当前小时桶 primary，其余 onSurfaceVariant 50% alpha。
// 底轴全宽；锚点小时 0/4/8/12/16/20（无 24，避免右缘竖线与标签重叠）；hourLabels 6 个、锚点居中 + 边界 coerce。
private val HOUR_ANCHORS = intArrayOf(0, 4, 8, 12, 16, 20)

@Composable
fun ActivityHoursChart(
    counts: IntArray,
    currentHour: Int,
    hourLabels: List<String>,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    require(hourLabels.size == HOUR_ANCHORS.size) {
        "hourLabels.size(${hourLabels.size}) must == HOUR_ANCHORS.size(${HOUR_ANCHORS.size})"
    }
    val isEmpty = counts.isEmpty() || counts.all { it <= 0 }
    val mod = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }
    Box(modifier = mod.fillMaxWidth().height(96.dp)) {
        if (isEmpty) {
            emptyContent?.invoke()
            return@Box
        }
        val scheme = MaterialTheme.colorScheme
        val labelStyle = MaterialTheme.typography.labelSmall.tabularNumbers()
        val measurer = rememberTextMeasurer()
        val maxV = counts.max().coerceAtLeast(1)

        Canvas(Modifier.height(96.dp).fillMaxWidth()) {
            val plotB = size.height - with(density) { labelReserve.toPx() }
            val plotH = plotB.coerceAtLeast(1f)
            val slot = size.width / counts.size
            val gap = with(density) { 2.dp.toPx() }
            val barW = (slot - gap).coerceAtLeast(1f)

            counts.forEachIndexed { h, c ->
                val barH = if (c > 0) (c.toDouble() / maxV * plotH).toFloat() else 0f
                drawRoundRect(
                    color = if (h == currentHour) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    topLeft = Offset(slot * h + gap / 2f, plotB - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(with(density) { 2.dp.toPx() }),
                )
            }

            val axisW = with(density) { 1.dp.toPx() }
            drawLine(scheme.outlineVariant, Offset(0f, plotB), Offset(size.width, plotB), axisW)
            HOUR_ANCHORS.forEachIndexed { idx, h ->
                val x = slot * h
                if (h != 0) drawLine(scheme.outlineVariant.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, plotB), axisW)
                val m = measurer.measure(hourLabels[idx], labelStyle)
                val left = (x - m.size.width / 2f).coerceIn(0f, size.width - m.size.width)
                drawText(m, scheme.onSurfaceVariant, Offset(left, plotB + with(density) { 2.dp.toPx() }))
            }
        }
    }
}

// ── 4. 对局走势（多行流式色块，D2）──────────────────────────────
// 块 6dp 宽、10dp 高、2dp 间距/圆角；N=floor(宽/(6+2))，块宽=(宽−(N−1)·2)/N 每行等宽铺满、末行左对齐；
// 顺序从左到右、从上到下；颜色映射不变（胜/负/完成/未完成）。空态由调用方处理，可传 contentDescription。
@Composable
fun ResultFlow(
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
    BoxWithConstraints(modifier = mod.fillMaxWidth()) {
        val perRow = floor(maxWidth / 8.dp).toInt().coerceAtLeast(1)
        val rows = ceil(results.size / perRow.toDouble()).toInt()
        val heightDp = 10f.dp * rows + 2f.dp * (rows - 1)
        Canvas(Modifier.height(heightDp).fillMaxWidth()) {
            val gapPx = with(density) { 2.dp.toPx() }
            val blockW = (size.width - (perRow - 1) * gapPx) / perRow
            val blockH = with(density) { 10.dp.toPx() }
            val corner = CornerRadius(gapPx)
            results.forEachIndexed { i, r ->
                val row = i / perRow
                val col = i % perRow
                drawRoundRect(
                    color = resultColor(r, semantic.win, semantic.lose, scheme.onSurfaceVariant, scheme.outlineVariant),
                    topLeft = Offset(col * (blockW + gapPx), row * (blockH + gapPx)),
                    size = Size(blockW, blockH),
                    cornerRadius = corner,
                )
            }
        }
    }
}

// 结果 → 颜色：胜/负走 semantic，完成走 onSurfaceVariant，未完成走 50% outlineVariant。
fun resultColor(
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
    else -> hairline.copy(alpha = 0.5f) // 理论上不再有 null（D9 归完成），仅防御底色
}

private fun fmtTick(v: Double): String =
    if (v == floor(v) && abs(v) < 1e7) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%g", v)
