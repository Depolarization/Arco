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
import kotlin.math.min
import kotlin.math.round

// X 轴标签抽样：先按可用宽度定步长，再**等分取整**把标签均匀撒到 [0, count-1] 上：
// 首末必显、取整误差均摊到每个间隙（internal：ChartGeometryTest 断言均匀性与首末锚点）。
internal fun sampleLabelIndices(count: Int, maxLabels: Int): List<Int> {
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
 * R4 桶中心锚点（柱/线唯一同构公式）：第 i 个数据元素锚在自身槽位中心
 * `x_i = plotL + plotW·(i+0.5)/n`，X 标签以该锚点居中、允许半宽溢出绘图区两端
 * （左溢入 Y 标签沟、右溢被页面 padding 吸收）⇒ 间距数学全等，零 inset 平移。
 */
internal fun xBucketCenter(plotL: Float, plotW: Float, i: Int, n: Int): Float =
    plotL + plotW * (i + 0.5f) / n

// ── 统一坐标骨架（T9 §4）────────────────────────────────────────
// 绘图区 = ChartFrame；tick 处画贯穿网格线 + 左轴标签；底轴画轴线 + X 标签（桶中心锚点）。
// internal：yOf 数值映射供 ChartGeometryTest 断言。
internal class ChartFrame(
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
        // 🔴 2026-11-03：**固定域优先于数据域**生成刻度。
        //    事故：推荐率实测只有 67.9~68.0，调用方传 fixedMin/Max 把显示域拉到 67~69，
        //    但 ticks 仍按数据范围生成（67.90 / 67.95 / 68.00）⇒ 五个标签全挤在 y=68 附近重叠成一坨。
        //    固定域下刻度必须按固定域算，否则「画在哪」和「标在哪」两套坐标。
        //    注：显式传 yTicks 的调用点（胜率 / KDA）走第一条分支，不受影响。
        fixedMin != null && fixedMax != null -> niceTicks(fixedMin, fixedMax)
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
        // 🔴 R1（matplotlib/ggplot 契约）：所有刻度标签——含最高值与零点——统一骑刻度线
        //    垂直居中，无底端特例、无顶部 clamp。顶端不裁切由 plotT=plotTopReserve（R2）
        //    容纳半字高保证；零点与底轴对齐由此结构性成立（旧 isBottom 上贴 / clamp 下推
        //    三规则并存导致最高值偏移、零点悬空——2026-10-13 实测四症状根因）。
        val labelTop = y - m.size.height / 2f
        drawText(m, scheme.onSurfaceVariant, Offset(frame.plotL - m.size.width - with(density) { 6.dp.toPx() }, labelTop))
    }
    drawLine(scheme.outlineVariant, Offset(frame.plotL, frame.plotB), Offset(frame.plotR, frame.plotB), axisW)

    if (sampled.isNotEmpty()) {
        val reservePx = with(density) { labelReserveDp.toPx() }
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

// R2 顶/底预留：labelReserve = X 标签带高（保证 Y「0」与 X 首标签垂直净距 ≥10dp）；
// plotTopReserve = ⌈字高/2⌉+4dp（最高刻度标签半字身在画布内，R1 骑线居中不裁切）。
// internal 常量供 ChartGeometryTest 断言下限。
internal val labelReserveDp = 32.dp
internal val plotTopReserveDp = 10.dp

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
        // 🔴 2026-11-18：场次是整数计数，刻度步长强制 ≥1——max=1 时 niceTicks 默认给 0.5 步长，
        //    中轴冒出「0.500000」浮点刻度（真机 UID277195128 近七天复现）。KDA 等分数域不受影响。
        val ticks = niceTicks(0.0, data.maxOf { it.second }.coerceAtLeast(1.0), minStep = 1.0)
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
            // R3 零 inset：绘图区两端不再为边缘标签让半字宽，标签以桶中心锚点、允许溢出。
            // 🔴 2026-10-15：标签数预算由**实测最宽标签**决定（原先写死 40dp，是按「MM-dd」估的；
            //    一旦标签更宽（如跨年月桶标签）预算就不够 ⇒ 相邻标签相叠糊成一行）。
            val widestLabelPx = labels.maxOfOrNull { measurer.measure(it, labelStyle).size.width.toFloat() }
                ?: with(density) { 40.dp.toPx() }
            val maxLabels = ((plotRpx - plotLpx) / (widestLabelPx + labelGap)).toInt().coerceAtLeast(1)
            val sampled = sampleLabelIndices(data.size, maxLabels)
            val frame = ChartFrame(
                plotL = plotLpx,
                plotR = plotRpx,
                plotT = with(density) { plotTopReserveDp.toPx() },
                plotB = size.height - with(density) { labelReserveDp.toPx() },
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
                val cx = xBucketCenter(frame.plotL, frame.plotW, i, data.size)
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
                xLabelAt = { _, i -> xBucketCenter(frame.plotL, frame.plotW, i, data.size) },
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
    /**
     * 第一个**有效数据点**的下标（null = 不标）。> 0 时在该位置画一条垂直虚线，
     * 表示「这之前没有记录」——用于序列左侧存在整段空白窗口的场景（见 [com.gimw.arco.domain.heat.HeatView]）。
     */
    dataStartIndex: Int? = null,
    contentDescription: String? = null,
    emptyContent: (@Composable () -> Unit)? = null,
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
            // 左沟 = 本图 Y 标签实测宽 + 间隙（R5-b 2026-10-13 用户裁决：趋势三图各自成卡、
            // 各图自测 gutter，不再套公共下界 ⇒ KDA（"15"）与场次（"40"）同档，胜率（"100%"）最宽）
            val plotLpx = yLabelWidth + labelGap
            val plotRpx = size.width - edgePx
            // R3 零 inset + R4 桶心锚点：折线顶点/置信带/标签全部走 x_i = plotL + plotW·(i+0.5)/n，
            // 与 BarChart 柱心公式完全同构（旧端点式 i/(n-1) 使换指标时首元素位置跳 ~半槽）。
            // 🔴 2026-11-03 回滚：为修「末位标签间距偏小」加过的「左右各预留半标签宽 + Y 标签锚点分离」
            //    整套已撤销，恢复 2026-10-13 的原始几何。原因：那套修法会压缩绘图区（43 个点下每侧约 24dp），
            //    且首个 X 标签与 Y 轴最低刻度仍会挤在同一块左下角，收益不抵代价 —— 用户裁决回滚。
            //    末位标签被 clamp 左移的观感问题**保留现状**，不再处理。
            val maxLabels = ((plotRpx - plotLpx) / with(density) { 40.dp.toPx() }).toInt().coerceAtLeast(1)
            val sampled = sampleLabelIndices(data.size, maxLabels)
            val frame = ChartFrame(
                plotL = plotLpx,
                plotR = plotRpx,
                plotT = with(density) { plotTopReserveDp.toPx() },
                plotB = size.height - with(density) { labelReserveDp.toPx() },
                lo = axis.lo,
                hi = axis.hi,
            )
            fun xAt(i: Int): Float = xBucketCenter(frame.plotL, frame.plotW, i, data.size)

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

            // 🔴 数据起点虚线（2026-11-03）：序列左侧可能有一整段「窗口早于数据起点」的空白
            //    （热度卡片选「本赛季」时前 23 天无记录）。不标的话那片空容易被读成「图没加载完」。
            //    只在 idx > 0 时画 —— idx == 0 说明起点就是窗口左缘，虚线会和 Y 轴重叠成一条脏线。
            //    样式与基准线同源（1dp / 6-6 虚线 / outlineVariant），不引入新视觉语言。
            dataStartIndex?.takeIf { it > 0 && it in data.indices }?.let { idx ->
                val x = xAt(idx)
                drawLine(
                    color = scheme.outlineVariant,
                    start = Offset(x, frame.plotT),
                    end = Offset(x, frame.plotB),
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
            val plotB = size.height - with(density) { labelReserveDp.toPx() }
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

// 🔴 2026-11-18：Java 的 %g 默认 6 位有效数字且**保留尾零**——0.5 会渲染成「0.500000」（真机截图事故）。
//    含小数点时剥掉尾零与裸小数点（"0.500000"→"0.5"、"123.400"→"123.4"）；无小数点的整数形态
//    （如 "100000"）与科学计数法形态原样保留。internal：ChartGeometryTest 断言。
internal fun fmtTick(v: Double): String {
    if (v == floor(v) && abs(v) < 1e7) return String.format(Locale.US, "%.0f", v)
    val g = String.format(Locale.US, "%g", v)
    if ('e' in g || '.' !in g) return g
    return g.trimEnd('0').trimEnd('.')
}
