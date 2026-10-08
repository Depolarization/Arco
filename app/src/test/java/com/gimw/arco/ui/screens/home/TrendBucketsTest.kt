package com.gimw.arco.ui.screens.home

import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.stats.Match
import com.gimw.arco.domain.stats.MatchResults
import com.gimw.arco.domain.time.gameDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 趋势分桶单测（T9 §4 / §7）：日桶归属随 boundaryHour 翻转、空桶照铺、胜/负计数、粒度自适应与周桶周一锚点。
 * 时刻一律走 LocalDateTime × Asia/Shanghai 换算 epoch，本机默认时区不参与。
 */
class TrendBucketsTest {

    private fun sec(dt: LocalDateTime): Long = dt.atZone(ArcoConstants.ZONE).toEpochSecond()

    private fun match(day: LocalDate, hour: Int, minute: Int, second: Int, result: String): Match =
        Match(sec(day.atTime(hour, minute, second)), result = result)

    /** 分界 0 与 4：3:59:59 / 4:00:00 两局的日桶归属随 boundaryHour 翻转。 */
    @Test
    fun dayBucketsFlipWithBoundaryHour() {
        val d = LocalDate.of(2026, 3, 2)
        // 窗口覆盖 3/1..3/2：b=4 时 3:59:59 归 3/1 桶；b=0 两局都在 3/2 桶
        val window = TimeWindow(d.minusDays(1), d)
        val matches = listOf(
            match(d, 3, 59, 59, MatchResults.WIN),
            match(d, 4, 0, 0, MatchResults.LOSE),
        )
        for (b in intArrayOf(0, 4)) {
            val buckets = buildTrendBuckets(matches, window.copy(boundaryHour = b), gameDay(sec(d.atTime(12, 0)), b), b)
            assertEquals("b=$b", 2, buckets.size)
            // b=0：3:59:59 与 4:00:00 同属自然日 3/2 → 全在第二桶
            // b=4：3:59:59 归游戏天 3/1（第一桶）、4:00:00 归游戏天 3/2（第二桶）
            val dist = buckets.map { it.matchCount }
            if (b == 0) assertEquals(listOf(0, 2), dist)
            else assertEquals(listOf(1, 1), dist)
        }
    }

    /** 近 7 天 0 局：7 桶照铺，winRate=null、winCount=0。 */
    @Test
    fun emptyBucketsStillLaidOut() {
        val today = LocalDate.of(2026, 3, 8)
        val window = TimeWindow(today.minusDays(6), today, boundaryHour = 4)
        val buckets = buildTrendBuckets(emptyList(), window, today, 4)
        assertEquals(7, buckets.size)
        buckets.forEach {
            assertEquals(0, it.matchCount)
            assertNull(it.winRate)
            assertEquals(0, it.winCount)
            assertEquals(0, it.loseCount)
            assertTrue(it.label.isNotEmpty())
        }
    }

    /** 3 胜 2 负的单日桶：winCount/loseCount/winRate 数值正确。 */
    @Test
    fun winLoseCountsInsideBucket() {
        val day = LocalDate.of(2026, 3, 3)
        val window = TimeWindow(day, day, boundaryHour = 4)
        val matches = listOf(
            match(day, 10, 0, 0, MatchResults.WIN),
            match(day, 11, 0, 0, MatchResults.WIN),
            match(day, 12, 0, 0, MatchResults.WIN),
            match(day, 13, 0, 0, MatchResults.LOSE),
            match(day, 14, 0, 0, MatchResults.LOSE),
        )
        val buckets = buildTrendBuckets(matches, window, day, 4)
        assertEquals(1, buckets.size)
        val b0 = buckets[0]
        assertEquals(5, b0.matchCount)
        assertEquals(3, b0.winCount)
        assertEquals(2, b0.loseCount)
        assertNotNull(b0.winRate)
        assertEquals(0.6, b0.winRate!!, 1e-9)
    }

    /** 粒度自适应：30 天日桶、100 天周桶（周一锚点）、400 天月桶（yyyy-MM 标签）。 */
    @Test
    fun granularityAdapts() {
        val today = LocalDate.of(2026, 3, 3)

        val dayWindow = TimeWindow(today.minusDays(29), today, boundaryHour = 4)
        val dayBuckets = buildTrendBuckets(emptyList(), dayWindow, today, 4)
        assertEquals(30, dayBuckets.size)
        dayBuckets.forEach { assertTrue(it.label, it.label.matches(Regex("\\d{2}-\\d{2}"))) }

        val weekWindow = TimeWindow(today.minusDays(99), today, boundaryHour = 4)
        val weekBuckets = buildTrendBuckets(emptyList(), weekWindow, today, 4)
        assertTrue(weekBuckets.toString(), weekBuckets.size in 11..16)
        val firstWeekAnchor = today.minusDays(99)
            .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        assertEquals(firstWeekAnchor.format(java.time.format.DateTimeFormatter.ofPattern("MM-dd", java.util.Locale.US)), weekBuckets.first().label)
        assertEquals(java.time.DayOfWeek.MONDAY, firstWeekAnchor.dayOfWeek)

        val monthWindow = TimeWindow(today.minusDays(399), today, boundaryHour = 4)
        val monthBuckets = buildTrendBuckets(emptyList(), monthWindow, today, 4)
        // 下界 2025-01-28，月桶 2025-01 .. 2026-03 共 15 个
        assertEquals(15, monthBuckets.size)
        assertEquals("2025-01", monthBuckets.first().label)
        monthBuckets.forEach { assertTrue(it.label, it.label.matches(Regex("\\d{4}-\\d{2}"))) }
    }
}
