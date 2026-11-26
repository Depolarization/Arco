package com.gimw.arco.domain.heat

import com.gimw.arco.domain.model.TimeWindow

/** 热度趋势档位。阈值见 [heatSummaryOf]：实测日波动约 4~5%，故 ±2% 视为噪声、±10% 视为显著。 */
enum class HeatTrendTier { STRONG_UP, MILD_UP, FLAT, MILD_DOWN, STRONG_DOWN }

/**
 * 摘要结论：**只含结构与数值，不含任何字符串**。
 * 文案由 UI 层按档位取资源串拼装 —— 这样阈值与判定可以被单测钉死，措辞可以随时改。
 */
sealed interface HeatSummary {
    /** 窗口内 ≥2 个有效点，且首值非 0（可算比例）。 */
    data class Trend(
        val tier: HeatTrendTier,
        val first: Int,
        val last: Int,
        val changePct: Double,
        val validPoints: Int,
    ) : HeatSummary

    /** 窗口内恰好 1 个有效点（典型：昨天档）⇒ 无法对比，只报值。 */
    data class SingleDay(val day: String, val value: Int) : HeatSummary

    /** 窗口内一个有效点都没有（典型：今天档还没采样）。 */
    data object Empty : HeatSummary

    /** 有 ≥2 个点但首值为 0，变化率无意义（除零）。 */
    data object Incomplete : HeatSummary
}

/**
 * 卡片要画的东西：补齐后的窗口序列 + 留白标记 + 摘要。
 *
 * @property points 窗口内**按日历日补齐**的序列（缺失日 null），直接喂 LineChart。
 * @property dataStartIndex 第一个有效点的下标；`null` 表示整窗无数据。> 0 说明左侧有留白。
 * @property recordedFrom 全量数据的最早采样日（`yyyy-MM-dd`），用于「记录自 X 起」提示；无数据时 null。
 * @property summary 摘要结论。
 */
data class HeatView(
    val points: List<Pair<String, Double?>>,
    val dataStartIndex: Int?,
    val recordedFrom: String?,
    val summary: HeatSummary,
) {
    /** 左侧是否有留白（窗口起点早于数据起点）。 */
    val hasLeadingGap: Boolean get() = (dataStartIndex ?: 0) > 0
}

/**
 * 只含「窗口序列 + 留白标记」的中间结果，**不含摘要**。
 *
 * 🔴 2026-11-03 拆出来：热度与推荐率两张卡片共用同一套裁剪/补齐/留白逻辑，
 *    但摘要口径不同（热度算**百分比变化**、推荐率算**百分点差**）。把序列部分抽出来，
 *    两卡各自调 [heatSummaryOf] / [rateSummaryOf]，避免把日历补齐复制两遍。
 */
data class SeriesWindow(
    val points: List<Pair<String, Double?>>,
    val dataStartIndex: Int?,
    val recordedFrom: String?,
) {
    val hasLeadingGap: Boolean get() = (dataStartIndex ?: 0) > 0
}

/** 档位阈值（百分点）。改这里必须同步 [HeatSummaryTest]。 */
const val HEAT_FLAT_PCT = 2.0
const val HEAT_STRONG_PCT = 10.0

/**
 * 按时间窗口裁剪热度序列并算摘要。
 *
 * 🔴 `allPreset = true`（游玩页「全部」档）时**不裁剪**，直接用数据自身的完整范围：
 *    游玩页的「全部」是「用户最早一局 ~ 今天」（当前账号 10-01 起），而热度记录从 10-15 才开始，
 *    跟用户窗口走会让左侧白掉 14 天（41%）。这一档按用户裁决取「有记载的全部数据」。
 *    ⚠️ 这是**特例**，其余档位严格跟随 [window]；改这里前先看 `ARCO-热度卡片迁移与交互评估-2026-11-03.md` §3.5。
 *
 * @param points 全量采样（`yyyy-MM-dd` → 热度值，值可空）。不要求有序。
 * @param window 游玩页当前窗口（`allPreset` 时不使用）。
 */
fun buildHeatView(
    points: List<Pair<String, Double?>>,
    window: TimeWindow,
    allPreset: Boolean,
): HeatView {
    val w = buildSeriesWindow(points, window, allPreset)
    return HeatView(
        points = w.points,
        dataStartIndex = w.dataStartIndex,
        recordedFrom = w.recordedFrom,
        summary = heatSummaryOf(w.points),
    )
}

/**
 * 按时间窗口裁剪 + 按日历日补齐，得到**不含摘要**的序列（热度 / 推荐率共用）。
 *
 * 🔴 必须按**窗口的完整日历范围**铺格子，不能先过滤再补齐 ——
 *    先过滤会让补齐从「第一个有采样的日子」开始，窗口起点到数据起点那段空白就被吃掉了，
 *    dataStartIndex 永远是 0，起点虚线与「记录自 X 起」的提示全部失效。
 *
 * 🔴 `allPreset = true` 时不裁剪，用数据自身的完整范围（见 [buildHeatView] 的 KDoc）。
 */
fun buildSeriesWindow(
    points: List<Pair<String, Double?>>,
    window: TimeWindow,
    allPreset: Boolean,
): SeriesWindow {
    val valueByDay = points.filter { it.second != null }.associate { it.first to it.second }
    val days = if (allPreset) {
        val sorted = points.map { it.first }.filter { it.length == 10 }.sorted()
        if (sorted.isEmpty()) emptyList() else dailyRange(sorted.first(), sorted.last())
    } else {
        dailyRange(window.from.toString(), window.to.toString())
    }

    val filled = days.map { it to valueByDay[it] }
    val firstValidIndex = filled.indexOfFirst { it.second != null }.takeIf { it >= 0 }

    return SeriesWindow(
        points = filled,
        dataStartIndex = firstValidIndex,
        recordedFrom = valueByDay.keys.minOrNull(),
    )
}

/** 闭区间日历日序列；解析失败、倒序、跨度超过一年 ⇒ 空（不生成超长数组）。 */
private fun dailyRange(from: String, to: String): List<String> {
    val start = runCatching { java.time.LocalDate.parse(from) }.getOrNull() ?: return emptyList()
    val end = runCatching { java.time.LocalDate.parse(to) }.getOrNull() ?: return emptyList()
    if (end.isBefore(start)) return emptyList()
    if (java.time.temporal.ChronoUnit.DAYS.between(start, end) > 366) return emptyList()
    return generateSequence(start) { it.plusDays(1) }
        .takeWhile { !it.isAfter(end) }
        .map { it.toString() }
        .toList()
}

/** 由序列算摘要（纯函数）。**内部自行丢弃 null 值**，调用方不必先过滤。 */
fun heatSummaryOf(points: List<Pair<String, Double?>>): HeatSummary {
    val valid = points.filter { it.second != null }
    if (valid.isEmpty()) return HeatSummary.Empty
    if (valid.size == 1) {
        val (day, value) = valid.single()
        return HeatSummary.SingleDay(day = day, value = value!!.toInt())
    }

    val first = valid.first().second!!.toInt()
    val last = valid.last().second!!.toInt()
    // 首值为 0 ⇒ 变化率无定义（除零）。热度为 0 现实中不该出现，但不许算出 Inf 显示给用户。
    if (first == 0) return HeatSummary.Incomplete

    val pct = (last - first).toDouble() / first * 100.0
    return HeatSummary.Trend(
        tier = tierOf(pct),
        first = first,
        last = last,
        changePct = pct,
        validPoints = valid.size,
    )
}

/** 变化率 → 档位。边界取闭区间语义：恰好 2% 算「小幅」，恰好 10% 算「显著」。 */
fun tierOf(pct: Double): HeatTrendTier = when {
    pct >= HEAT_STRONG_PCT -> HeatTrendTier.STRONG_UP
    pct >= HEAT_FLAT_PCT -> HeatTrendTier.MILD_UP
    pct > -HEAT_FLAT_PCT -> HeatTrendTier.FLAT
    pct > -HEAT_STRONG_PCT -> HeatTrendTier.MILD_DOWN
    else -> HeatTrendTier.STRONG_DOWN
}
