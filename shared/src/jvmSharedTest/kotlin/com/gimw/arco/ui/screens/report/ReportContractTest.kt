package com.gimw.arco.ui.screens.report

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.time.dayBoundsEpoch
import com.gimw.arco.ui.screens.records.SortDirection
import com.gimw.arco.ui.screens.records.SortMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 周报 / 月报周期契约单测。
 * 钉死的是**用户 2026-10-17 补充规则**：报告只呈现已完结周期 ⇒ weekly 恒为上周、monthly 恒为上月。
 * 边界最容易写错的三处全部在这里：周一当天、月末、跨年。
 */
class ReportContractTest {

    // ── 1. 周报：无论今天是周几，都取「上一个已完结的自然周」 ──

    @Test
    fun weekOnSaturdayReturnsPreviousMondayToSunday() {
        // 2026-10-17 是周六 ⇒ 本周一 = 10-12 ⇒ 上一周 = 10-05 .. 10-11
        val p = previousCompletedPeriod(ReportGranularity.WEEK, LocalDate.of(2026, 10, 17))
        assertEquals(LocalDate.of(2026, 10, 5), p.startDay)
        assertEquals(LocalDate.of(2026, 10, 11), p.endDay)
    }

    @Test
    fun weekOnMondayItselfStillReturnsPreviousWeek() {
        // 2026-10-12 是周一 ⇒ 本周刚起步（「不足一周」）⇒ 仍只能看上周 10-05 .. 10-11
        val p = previousCompletedPeriod(ReportGranularity.WEEK, LocalDate.of(2026, 10, 12))
        assertEquals(LocalDate.of(2026, 10, 5), p.startDay)
        assertEquals(LocalDate.of(2026, 10, 11), p.endDay)
    }

    @Test
    fun weekOnSundayReturnsPreviousWeek() {
        // 2026-10-18 是周日 ⇒ 本周尚未走完 ⇒ 上周 10-05 .. 10-11
        val p = previousCompletedPeriod(ReportGranularity.WEEK, LocalDate.of(2026, 10, 18))
        assertEquals(LocalDate.of(2026, 10, 5), p.startDay)
        assertEquals(LocalDate.of(2026, 10, 11), p.endDay)
    }

    @Test
    fun weekSpanIsAlwaysSevenDays() {
        val p = previousCompletedPeriod(ReportGranularity.WEEK, LocalDate.of(2026, 10, 17))
        assertEquals(7L, p.endDay.toEpochDay() - p.startDay.toEpochDay() + 1)
    }

    // ── 2. 月报：恒为「上一个已完结的自然月」 ──

    @Test
    fun monthReturnsPreviousCalendarMonth() {
        val p = previousCompletedPeriod(ReportGranularity.MONTH, LocalDate.of(2026, 10, 17))
        assertEquals(LocalDate.of(2026, 9, 1), p.startDay)
        assertEquals(LocalDate.of(2026, 9, 30), p.endDay)
    }

    @Test
    fun monthOnFirstDayStillReturnsPreviousMonth() {
        // 2026-10-01 ⇒ 本月刚起步（「不足一月」）⇒ 上月 09-01 .. 09-30
        val p = previousCompletedPeriod(ReportGranularity.MONTH, LocalDate.of(2026, 10, 1))
        assertEquals(LocalDate.of(2026, 9, 1), p.startDay)
        assertEquals(LocalDate.of(2026, 9, 30), p.endDay)
    }

    @Test
    fun monthCrossesYearBoundary() {
        val p = previousCompletedPeriod(ReportGranularity.MONTH, LocalDate.of(2026, 1, 15))
        assertEquals(LocalDate.of(2025, 12, 1), p.startDay)
        assertEquals(LocalDate.of(2025, 12, 31), p.endDay)
    }

    @Test
    fun monthAfterFebruaryHandlesShortMonth() {
        // 2026 非闰年 ⇒ 2 月 28 天
        val p = previousCompletedPeriod(ReportGranularity.MONTH, LocalDate.of(2026, 3, 31))
        assertEquals(LocalDate.of(2026, 2, 1), p.startDay)
        assertEquals(LocalDate.of(2026, 2, 28), p.endDay)
    }

    // ── 3. previousPeriod 只服务「环比」，不做可浏览历史 ──

    @Test
    fun previousWeekPeriodShiftsBySevenDays() {
        val p = previousCompletedPeriod(ReportGranularity.WEEK, LocalDate.of(2026, 10, 17))
        val q = previousPeriod(p)
        assertEquals(LocalDate.of(2026, 9, 28), q.startDay)
        assertEquals(LocalDate.of(2026, 10, 4), q.endDay)
    }

    @Test
    fun previousMonthPeriodShiftsByOneMonth() {
        val p = previousCompletedPeriod(ReportGranularity.MONTH, LocalDate.of(2026, 10, 17))
        val q = previousPeriod(p)
        assertEquals(LocalDate.of(2026, 8, 1), q.startDay)
        assertEquals(LocalDate.of(2026, 8, 31), q.endDay)
    }

    // ── 4. periodBounds 必须与既有 dayBoundsEpoch 逐字一致（不手算时区） ──

    @Test
    fun periodBoundsMatchesDayBoundsEpochForWeek() {
        val p = previousCompletedPeriod(ReportGranularity.WEEK, LocalDate.of(2026, 10, 17))
        val expectedFrom = dayBoundsEpoch(p.startDay, 4).first
        val expectedTo = dayBoundsEpoch(p.endDay, 4).second
        val actual = periodBounds(p, 4)
        assertEquals(expectedFrom, actual.first)
        assertEquals(expectedTo, actual.last)
    }

    @Test
    fun periodBoundsMatchesDayBoundsEpochForMonth() {
        val p = previousCompletedPeriod(ReportGranularity.MONTH, LocalDate.of(2026, 10, 17))
        val actual = periodBounds(p, 0)
        assertEquals(dayBoundsEpoch(p.startDay, 0).first, actual.first)
        assertEquals(dayBoundsEpoch(p.endDay, 0).second, actual.last)
    }

    // ── 5. 覆盖度：30 天留存会让上月常常不完整，必须能判出来 ──

    @Test
    fun coverageIsCompleteWhenOldestMatchReachesPeriodStart() {
        val p = previousCompletedPeriod(ReportGranularity.WEEK, LocalDate.of(2026, 10, 17))
        val c = coverageOf(p, 4, periodBounds(p, 4).first)
        assertTrue(c.hasAny)
        assertTrue(c.isComplete)
    }

    @Test
    fun coverageIsIncompleteWhenOldestMatchIsLaterThanPeriodStart() {
        val p = previousCompletedPeriod(ReportGranularity.MONTH, LocalDate.of(2026, 10, 17))
        val later = periodBounds(p, 4).first + 86_400L * 16 // 缺前 16 天
        val c = coverageOf(p, 4, later)
        assertTrue(c.hasAny)
        assertFalse(c.isComplete)
    }

    @Test
    fun coverageHasNoDataWhenPeriodIsEmpty() {
        val p = previousCompletedPeriod(ReportGranularity.WEEK, LocalDate.of(2026, 10, 17))
        val c = coverageOf(p, 4, null)
        assertFalse(c.hasAny)
        assertFalse(c.isComplete)
    }

    // ── 6. TOP-N 复用 rankMatches：缺值行不得混进榜 ──

    @Test
    fun topNExcludesRowsWithoutStats() {
        val rows = listOf(
            row(100L, 5, 1, 2),
            row(200L, 9, 3, 1),
            row(300L, 2, 0, 7),
            row(400L, null, null, null), // 完成局：无 K/D/A
        )
        val top = topN(rows, SortMetric.KILL, SortDirection.DESC, 3)
        assertEquals(listOf(9, 5, 2), top.map { it.kill })
        assertEquals(listOf(1, 2, 3), top.map { it.rank })
    }

    @Test
    fun topNDeathAscendingReturnsLeastDeathFirst() {
        val rows = listOf(row(100L, 5, 4, 2), row(200L, 1, 0, 1), row(300L, 3, 2, 0))
        val top = topN(rows, SortMetric.DEATH, SortDirection.ASC, 3)
        assertEquals(listOf(0, 2, 4), top.map { it.death })
    }

    @Test
    fun topNReturnsEmptyForEmptyInput() {
        assertTrue(topN(emptyList(), SortMetric.KDA, SortDirection.DESC).isEmpty())
    }

    @Test
    fun reportBoardsAreTheThreeAgreedMetrics() {
        assertEquals(3, REPORT_BOARDS.size)
        assertEquals(SortMetric.KILL to SortDirection.DESC, REPORT_BOARDS[0])
        assertEquals(SortMetric.DEATH to SortDirection.ASC, REPORT_BOARDS[1])
        assertEquals(SortMetric.ASSIST to SortDirection.DESC, REPORT_BOARDS[2])
    }

    // ── helper ──

    private fun row(playAt: Long, k: Int?, d: Int?, a: Int?): MatchEntity = MatchEntity(
        gameUid = "u1",
        playAt = playAt,
        kill = k,
        death = d,
        assist = a,
        result = if (k == null) "FINISHED" else "WIN",
        resultRaw = if (k == null) null else 1,
        rawKv = "{}",
        schemaVersion = 1,
        syncedAt = playAt,
        cloudSynced = false,
    )
}
