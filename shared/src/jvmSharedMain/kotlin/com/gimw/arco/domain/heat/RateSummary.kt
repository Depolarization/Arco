package com.gimw.arco.domain.heat

/**
 * 推荐率摘要：**只含结构与数值，不含字符串**（文案由 UI 按档位取资源串）。
 *
 * 🔴 与 [HeatSummary] 的关键差异：推荐率本身是百分比，变化必须用**百分点差**（pp），
 *    不能用相对百分比。68.0% → 67.9% 的绝对变化是 **-0.1 个百分点**，
 *    而相对变化是 -0.15% —— 后者容易被读成「降了 0.15%」，差一个数量级。
 */
sealed interface RateSummary {
    /** 窗口内 ≥2 个有效点。 */
    data class Trend(
        val tier: HeatTrendTier,
        val first: Double,
        val last: Double,
        /** 末值 − 首值，单位：百分点。 */
        val changePp: Double,
        val validPoints: Int,
    ) : RateSummary

    /** 窗口内恰好 1 个有效点 ⇒ 无法对比，只报值。 */
    data class SingleDay(val day: String, val value: Double) : RateSummary

    /** 窗口内一个有效点都没有。 */
    data object Empty : RateSummary
}

/** 持平阈值（百分点）：推荐率按一位小数上报，±0.5pp 以内视为上报精度抖动。 */
const val RATE_FLAT_PP = 0.5

/** 显著阈值（百分点）：接近 5% 的玩家改变了评价。 */
const val RATE_STRONG_PP = 3.0

/**
 * 由窗口内序列算推荐率摘要。**内部自行丢弃 null 值**，调用方不必先过滤。
 *
 * @param points 已按日期升序的窗口序列（值可空）。
 */
fun rateSummaryOf(points: List<Pair<String, Double?>>): RateSummary {
    val valid = points.filter { it.second != null }
    if (valid.isEmpty()) return RateSummary.Empty
    if (valid.size == 1) {
        val (day, value) = valid.single()
        return RateSummary.SingleDay(day = day, value = value!!)
    }

    val first = valid.first().second!!
    val last = valid.last().second!!
    return RateSummary.Trend(
        tier = rateTierOf(last - first),
        first = first,
        last = last,
        changePp = last - first,
        validPoints = valid.size,
    )
}

/**
 * 百分点差 → 档位。
 *
 * 边界语义：**恰好 ±0.5pp 算持平**（上报精度量级），**恰好 ±3pp 算显著**。
 */
fun rateTierOf(pp: Double): HeatTrendTier = when {
    pp >= RATE_STRONG_PP -> HeatTrendTier.STRONG_UP
    pp > RATE_FLAT_PP -> HeatTrendTier.MILD_UP
    pp >= -RATE_FLAT_PP -> HeatTrendTier.FLAT
    pp > -RATE_STRONG_PP -> HeatTrendTier.MILD_DOWN
    else -> HeatTrendTier.STRONG_DOWN
}
