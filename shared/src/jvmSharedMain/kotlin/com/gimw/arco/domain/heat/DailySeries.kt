package com.gimw.arco.domain.heat

import java.time.LocalDate
import java.time.format.DateTimeParseException

/** 日序列补缺的跨度上限：超过就原样返回，不生成超长数组（防御异常输入）。 */
private const val MAX_FILL_SPAN_DAYS = 366L

/**
 * 把「只有采样到的那几天」的序列补成**连续日历日**，缺失日填 `null`。
 *
 * 🔴 为什么需要（2026-11-03 解冻热度曲线时发现）：
 *    `arco_level_heat` 是每日采样表，但**采样本身会漏**——实测 17 天里有 2 天缺行
 *    （10-16、10-27 官方接口没取到）。原实现直接把 17 个点按序连线，x 轴标签也是
 *    实际存在的 17 个日期 ⇒ 折线上「10-15 直接连到 10-17」，视觉上两天之间的真实间隔
 *    被压成一个点距，**看起来像当天有数据，其实是断档**。补成连续日 + null 后，
 *    折线在该处断开（[com.gimw.arco.ui.components.LineChart] 对 null 就是断点，不插值）。
 *
 * 🔴 三条纪律：
 *   1. **不插值、不补 0**：缺失日一律 `null`。补 0 会把「没数据」画成「热度归零」，
 *      补插值则是凭空编造官方没给的数。
 *   2. **只在能确定日历范围时补**：首尾日期任一解析失败、或跨度超过 [MAX_FILL_SPAN_DAYS]，
 *      一律原样返回（宁可少补，也不产出半对不齐的序列）。
 *   3. 输出与输入**同序**（升序日历日），调用方可直接逐项配对 x 标签。
 *
 * @param points 每项为 (`yyyy-MM-dd`, 值)。值本身可空（官方当日给 `--`）。
 * @return 补齐后的连续日序列；无法补齐时返回入参原样。
 */
fun fillDailyGaps(points: List<Pair<String, Double?>>): List<Pair<String, Double?>> {
    if (points.size < 2) return points

    val parsed = points.map { (day, value) ->
        val date = try {
            LocalDate.parse(day)
        } catch (e: DateTimeParseException) {
            return points
        }
        date to value
    }

    val sorted = parsed.sortedBy { it.first }
    val first = sorted.first().first
    val last = sorted.last().first
    val span = last.toEpochDay() - first.toEpochDay()
    if (span < 0 || span > MAX_FILL_SPAN_DAYS) return points

    val byDay = sorted.associate { it.first to it.second }
    return generateSequence(first) { it.plusDays(1) }
        .takeWhile { !it.isAfter(last) }
        .map { it.toString() to byDay[it] }
        .toList()
}
