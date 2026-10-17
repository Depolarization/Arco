// 周报 / 月报契约：周期解析 + 覆盖度判定 + TOP-N（全纯函数，不碰 Room / 网络 / 资源）。
//
// 🔴 周期规则（用户 2026-10-17 补充裁决）：
//    报告只呈现**已完结的自然周期**。本周期尚未走完（「不足一周」/「不足一月」）时，
//    用户只能查看**上一个已完结周期**的报告 —— 因此 weekly 恒为「上周」、monthly 恒为「上月」，
//    不提供更早的历史翻页，也不做滚动窗口（此条覆盖 2026-10-16 调研里「不做自然月对齐」的建议）。
//
// 🔴 与排序视图共用同一套口径：TOP3 直接由 rankMatches 取前 3 名，
//    保证「战报 TOP1」与「名次榜第 1 名」永远是同一局（见 ARCO-逐局流水排序-设计报告 §4.2）。
package com.gimw.arco.ui.screens.report

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.time.dayBoundsEpoch
import com.gimw.arco.ui.screens.records.RankedRow
import com.gimw.arco.ui.screens.records.SortDirection
import com.gimw.arco.ui.screens.records.SortMetric
import com.gimw.arco.ui.screens.records.rankMatches
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** 报告粒度。 */
enum class ReportGranularity { WEEK, MONTH }

/**
 * 一个报告周期。[startDay] / [endDay] 均为**游戏天**（含两端），
 * 实际 epoch 边界由 [periodBounds] 按 dayBoundaryHour 换算。
 */
data class ReportPeriod(
    val granularity: ReportGranularity,
    val startDay: LocalDate,
    val endDay: LocalDate,
)

/**
 * 上一个**已完结**周期（用户补充规则）。
 *
 * - WEEK：自然周（周一 00:00 起算的游戏天）。[today] 所在周尚未走完 ⇒ 返回其**前一周**。
 * - MONTH：自然月。[today] 所在月尚未走完 ⇒ 返回其**前一月**。
 *
 * ⇒ 因此「本周不足一周 ⇒ 只能看上周」「本月不足一月 ⇒ 只能看上月」由本函数天然保证，
 *    调用方不需要再判「够不够」。
 */
fun previousCompletedPeriod(granularity: ReportGranularity, today: LocalDate): ReportPeriod =
    when (granularity) {
        ReportGranularity.WEEK -> {
            val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            ReportPeriod(
                granularity = granularity,
                startDay = thisMonday.minusDays(7),
                endDay = thisMonday.minusDays(1),
            )
        }
        ReportGranularity.MONTH -> {
            val thisMonthFirst = today.withDayOfMonth(1)
            val lastMonthFirst = thisMonthFirst.minusMonths(1)
            ReportPeriod(
                granularity = granularity,
                startDay = lastMonthFirst,
                endDay = thisMonthFirst.minusDays(1),
            )
        }
    }

/** 再往前一个同粒度周期（仅供「环比」计算，不作为可浏览的历史）。 */
fun previousPeriod(period: ReportPeriod): ReportPeriod = when (period.granularity) {
    ReportGranularity.WEEK -> ReportPeriod(
        period.granularity,
        period.startDay.minusDays(7),
        period.endDay.minusDays(7),
    )
    ReportGranularity.MONTH -> {
        val prevFirst = period.startDay.minusMonths(1)
        ReportPeriod(period.granularity, prevFirst, period.startDay.minusDays(1))
    }
}

/** 周期的 epoch 闭区间（游戏天边界，沿用 dayBoundaryHour）。 */
fun periodBounds(period: ReportPeriod, boundaryHour: Int): LongRange {
    val (from, _) = dayBoundsEpoch(period.startDay, boundaryHour)
    val (_, to) = dayBoundsEpoch(period.endDay, boundaryHour)
    return from..to
}

/**
 * 数据覆盖度：官方逐局记录只保留约 30 天 ⇒ 上月（自然月）常常只覆盖到窗口内的后半段。
 * [oldestMatchEpoch] = 本机该周期内最早一条对局的 playAt；null = 该周期一条都没有。
 * 🔴 [isComplete] = false 时 UI **必须**如实标注「只覆盖 X 月 X 日之后」，不得声称全量。
 */
data class ReportCoverage(
    val periodStartEpoch: Long,
    val oldestMatchEpoch: Long?,
) {
    val hasAny: Boolean get() = oldestMatchEpoch != null
    val isComplete: Boolean get() = oldestMatchEpoch != null && oldestMatchEpoch <= periodStartEpoch
}

fun coverageOf(period: ReportPeriod, boundaryHour: Int, oldestMatchEpoch: Long?): ReportCoverage =
    ReportCoverage(periodBounds(period, boundaryHour).first, oldestMatchEpoch)

/**
 * TOP-N：直接复用排序视图的 rankMatches（🔴 禁止另写一套排序）。
 * 2026-10-17 起 rankMatches **只返回有 K/D/A 的行**（无数据行整行不进榜），
 * 所以这里不再需要过滤 rank == null。
 */
fun topN(rows: List<MatchEntity>, metric: SortMetric, direction: SortDirection, n: Int = 3): List<RankedRow> =
    rankMatches(rows, metric, direction).take(n)

/** 战报固定三榜（最高击杀 / 最少阵亡 / 最高助攻），顺序即展示顺序。 */
val REPORT_BOARDS: List<Pair<SortMetric, SortDirection>> = listOf(
    SortMetric.KILL to SortDirection.DESC,
    SortMetric.DEATH to SortDirection.ASC,
    SortMetric.ASSIST to SortDirection.DESC,
)
