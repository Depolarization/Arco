// 图表数学纯函数（T9 §4）：nice-number 刻度与 95% Wilson 置信区间。
// 🔴 无任何 UI / Android 依赖，与 ArcoCharts 组件解耦，供 domain 与 UI 双向复用。
package com.gimw.arco.domain.util

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

/**
 * 标准 nice-number 刻度（1/2/5 × 10^k）：step = mag × (f≤1→1, f≤2→2, f≤5→5, 否则 10)。
 * 从 floor(min/step)·step 到 ceil(max/step)·step 逐 step 出刻度；max≤min 时只返回 [min]。
 * 浮点修正：累积用 k×step，再 BigDecimal 去掉 0.30000000000000004 一类的尾数。
 */
fun niceTicks(min: Double, max: Double, targetCount: Int = 4): List<Double> {
    if (max <= min) return listOf(min)
    val tc = targetCount.coerceAtLeast(1)
    val rawStep = (max - min) / tc
    val mag = 10.0.pow(floor(log10(rawStep)))
    val f = rawStep / mag
    val step = mag * (if (f <= 1.0) 1.0 else if (f <= 2.0) 2.0 else if (f <= 5.0) 5.0 else 10.0)
    val kStart = floor(min / step).toInt()
    val kEnd = ceil(max / step).toInt()
    return (kStart..kEnd).map { clean(it * step) }
}

private fun clean(v: Double): Double =
    if (v == 0.0) 0.0 else java.math.BigDecimal.valueOf(round(v * 1e10) / 1e10).toDouble()

/**
 * 95% Wilson score interval（z=1.959964）：胜率小样本的置信上下界。
 * n = wins+losses = 0 → null（无样本，不画带）；区间不夹逼到 [0,1]，由调用域裁剪。
 */
fun wilsonBounds(wins: Int, losses: Int): ClosedFloatingPointRange<Double>? {
    val n = wins + losses
    if (n == 0) return null
    val z = 1.959964
    val p = wins.toDouble() / n
    val denom = 1.0 + z * z / n
    val center = (p + z * z / (2.0 * n)) / denom
    val half = (z * sqrt(p * (1.0 - p) / n + z * z / (4.0 * n * n))) / denom
    return center - half..center + half
}
