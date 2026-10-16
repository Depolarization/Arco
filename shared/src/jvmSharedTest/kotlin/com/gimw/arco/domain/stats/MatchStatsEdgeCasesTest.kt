package com.gimw.arco.domain.stats

import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 规格 §11.2「指标正确性」边界单测：四态口径最容易写错的地方全部钉死在这里。
 * 每例都对应一条「写错会怎样」的口径 —— 禁止用幻影 0 顶替 null。
 */
class MatchStatsEdgeCasesTest {

    private val window = TimeWindow(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5))

    /** ①空集：所有可空指标返回 null，不抛异常。 */
    @Test
    fun emptySetYieldsNullMetrics() {
        val stats = summarize(emptyList(), window)
        assertEquals(0, stats.matchCount)
        assertNull(stats.winRate)
        assertNull(stats.avgKill)
        assertNull(stats.avgDeath)
        assertNull(stats.avgAssist)
        assertNull(stats.kda)
        assertNull(stats.longestWinStreak)
        assertNull(stats.longestLoseStreak)
        assertNull(stats.currentStreak)
        assertNull(stats.maxSingleKill)
        assertNull(stats.maxSingleKillPlayAt)
        assertNull(stats.bestMatchKda)
        assertNull(stats.bestMatchKdaPlayAt)
        assertNull(stats.share(0))
        assertEquals(0, stats.activeDays)
        assertEquals(0.0, stats.matchesPerDay, 1e-9)
        assertEquals(List(24) { 0 }, stats.hourCounts)
        assertEquals(List(7) { 0 }, stats.weekdayCounts)
        assertTrue(stats.gapSeconds.isEmpty())
    }

    /** ②全为完成 / 未完成：既不进胜率分母，也不进场均分母。 */
    @Test
    fun onlyFinishedOrUnfinished() {
        val stats = summarize(
            listOf(
                m(2026, 3, 1, 10, 0, result = MatchResults.FINISHED),
                m(2026, 3, 2, 11, 0, result = MatchResults.FINISHED),
                m(2026, 3, 3, 12, 0, result = MatchResults.UNFINISHED),
            ),
            window,
        )
        assertEquals(3, stats.matchCount)
        assertEquals(2, stats.finished)
        assertEquals(1, stats.unfinished)
        assertEquals(0, stats.win)
        assertEquals(0, stats.lose)
        assertNull("胜+负=0 ⇒ 胜率 null（UI 显 —），不得当 0%", stats.winRate)
        assertEquals(0, stats.statsMatchCount)
        assertNull(stats.avgKill)
        assertNull(stats.kda)
        assertNull("无胜负局 ⇒ 连段 null", stats.longestWinStreak)
        assertNull(stats.longestLoseStreak)
        assertNull(stats.currentStreak)
        assertEquals(0, stats.netWins)
        assertEquals(3, stats.activeDays)
    }

    /** ③死亡全 0：KDA 分母按 max(ΣD,1)=1。 */
    @Test
    fun zeroDeathsUseOneAsDenominator() {
        val stats = summarize(
            listOf(
                m(2026, 3, 1, 10, 0, k = 5, d = 0, a = 2),
                m(2026, 3, 1, 11, 0, k = 3, d = 0, a = 1),
            ),
            window,
        )
        assertEquals(8, stats.totalKill)
        assertEquals(0, stats.totalDeath)
        assertEquals(3, stats.totalAssist)
        assertEquals(11.0, stats.kda!!, 1e-9)                    // (8+3)/max(0,1)
        assertEquals(0.0, stats.avgDeath!!, 1e-9)
        assertEquals(7.0, stats.bestMatchKda!!, 1e-9)            // 单局 (5+2)/max(0,1)
    }

    /** ④缺值局：null 项计 0 进 Σ，分母仍是有战绩局数（= 胜+负）。 */
    @Test
    fun missingValuesSumAsZeroDenominatorStaysDecidedCount() {
        val stats = summarize(
            listOf(
                m(2026, 3, 1, 10, 0, k = 10, d = 5, a = null),
                m(2026, 3, 2, 10, 0, k = null, d = null, a = null),  // 有结果、无战绩 kv
                m(2026, 3, 3, 10, 0, k = 2, d = 1, a = 4),
            ),
            window,
        )
        assertEquals(3, stats.statsMatchCount)
        assertEquals(12, stats.totalKill)
        assertEquals(6, stats.totalDeath)
        assertEquals(4, stats.totalAssist)
        assertEquals(4.0, stats.avgKill!!, 1e-9)                  // 12/3
        assertEquals(2.0, stats.avgDeath!!, 1e-9)                 // 6/3
        assertEquals(1.3333, round(stats.avgAssist!!, 4), 1e-9)   // 4/3
        assertEquals(2.6667, round(stats.kda!!, 4), 1e-9)         // (12+4)/max(6,1)
        assertEquals(10, stats.maxSingleKill!!)
        assertEquals(6.0, stats.bestMatchKda!!, 1e-9)             // (2+4)/max(1,1)
    }

    /** ⑤单局：最小有意义窗口，不给自己编出额外分母。 */
    @Test
    fun singleMatch() {
        val stats = summarize(listOf(m(2026, 3, 2, 9, 30, k = 7, d = 3, a = 1)), window)
        assertEquals(1, stats.matchCount)
        assertEquals(1.0, stats.winRate!!, 1e-9)
        assertEquals(1, stats.netWins)
        assertEquals(1, stats.statsMatchCount)
        assertEquals(7.0, stats.avgKill!!, 1e-9)
        assertEquals(2.6667, round(stats.kda!!, 4), 1e-9)         // (7+1)/max(3,1)
        assertEquals(1, stats.longestWinStreak!!)
        assertEquals("有胜负局时 0 是真实值（区别于 null 的「无胜负局」）", 0, stats.longestLoseStreak!!)
        assertEquals(1, stats.currentStreak!!)
        assertEquals(1, stats.activeDays)
        assertEquals(0.2, round(stats.matchesPerDay, 4), 1e-9)    // 1 局 / 5 天窗口
        assertTrue(stats.gapSeconds.isEmpty())
    }

    /** ⑥含未识别枚举（result=null）：D9 新口径归入 FINISHED —— 不进胜率与场均分母、中断连段。 */
    @Test
    fun unmappedResultTreatedAsFinished() {
        val stats = summarize(
            listOf(
                m(2026, 3, 1, 10, 0, k = 4, d = 2, a = 1),
                m(2026, 3, 2, 10, 0, k = 99, d = 99, a = 99, result = null),  // 映射未命中
                m(2026, 3, 3, 10, 0, k = 3, d = 1, a = 0),
            ),
            window,
        )
        assertEquals(3, stats.matchCount)
        assertEquals(1, stats.finished)
        assertEquals(2, stats.win)
        assertEquals(0, stats.lose)
        assertEquals("未识别不得当败局算", 1.0, stats.winRate!!, 1e-9)
        assertEquals(2, stats.statsMatchCount)
        assertEquals(7, stats.totalKill)                           // FINISHED 局的 kv 不进 Σ
        assertEquals(3.5, stats.avgKill!!, 1e-9)
        assertEquals(1, stats.longestWinStreak!!)                  // 被 FINISHED 中断 ⇒ 1 而非 2
        assertEquals(1, stats.currentStreak!!)
    }

    /** ⑦TimeWindow 边界：两端点各差一秒就出窗（闭区间）。 */
    @Test
    fun timeWindowBoundariesAreInclusive() {
        val firstSecond = LocalDateTime.of(2026, 3, 1, 0, 0, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        val lastSecond = LocalDateTime.of(2026, 3, 5, 23, 59, 59).atZone(ArcoConstants.ZONE).toEpochSecond()
        assertTrue(window.contains(firstSecond))
        assertTrue(window.contains(lastSecond))
        assertFalse(window.contains(firstSecond - 1))
        assertFalse(window.contains(lastSecond + 1))
        assertEquals(5, window.days)
        assertEquals(431999L, lastSecond - firstSecond)            // 5×86400 − 1
        assertEquals(firstSecond, window.fromEpochSecond)
        assertEquals(lastSecond, window.toEpochSecond)
        assertEquals(firstSecond * 1000, window.fromEpochMilli)
        assertEquals(lastSecond * 1000, window.toEpochMilli)

        val stats = summarize(
            listOf(
                at(firstSecond, k = 1, d = 1, a = 1),
                at(lastSecond, k = 1, d = 1, a = 1),
                at(firstSecond - 1, k = 8, d = 8, a = 8),          // 窗口外
                at(lastSecond + 1, k = 8, d = 8, a = 8),           // 窗口外
            ),
            window,
        )
        assertEquals("窗口外两条不得进任何统计", 2, stats.matchCount)
        assertEquals(2, stats.totalKill)
        assertEquals(1.0, stats.avgKill!!, 1e-9)
        assertEquals(2, stats.activeDays)
    }

    /** ⑦b 游戏天分界 boundaryHour=4：入窗首秒为当日 04:00:00，边界前一日 03:59:59 属上一游戏天。 */
    @Test
    fun timeWindowBoundaryHour4() {
        val w = TimeWindow(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1), boundaryHour = 4)
        val startSecond = LocalDateTime.of(2026, 3, 1, 4, 0, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        val endSecond = LocalDateTime.of(2026, 3, 2, 3, 59, 59).atZone(ArcoConstants.ZONE).toEpochSecond()
        val beforeBoundary = LocalDateTime.of(2026, 3, 1, 3, 59, 59).atZone(ArcoConstants.ZONE).toEpochSecond()
        val nextBoundary = LocalDateTime.of(2026, 3, 2, 4, 0, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        assertEquals(startSecond, w.fromEpochSecond)
        assertEquals(endSecond, w.toEpochSecond)
        assertEquals(1, w.days)
        assertFalse("03:59:59 出窗：属于上一个游戏天", w.contains(beforeBoundary))
        assertTrue("04:00:00 入窗：新游戏天首秒", w.contains(startSecond))
        assertTrue("终点秒闭区间内", w.contains(endSecond))
        assertFalse("次日 04:00:00 出窗：已换入下一游戏天", w.contains(nextBoundary))
    }

    /** ⑦c activeDays 走游戏天：跨分界的两局同属一个游戏天 ⇒ 1 天（自然日口径会误算 2 天）。 */
    @Test
    fun activeDaysUsesGameDayBoundary() {
        val w = TimeWindow(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1), boundaryHour = 4)
        val stats = summarize(
            listOf(
                m(2026, 3, 1, 10, 0, k = 1, d = 1, a = 1),
                m(2026, 3, 2, 3, 0, k = 1, d = 1, a = 1),   // 次日凌晨 3 点，仍属 3-01 这个游戏天
            ),
            w,
        )
        assertEquals(2, stats.matchCount)
        assertEquals("4 点分界下两局同一天", 1, stats.activeDays)
        assertEquals(2.0, stats.matchesPerDay, 1e-9)              // 2 局 / 窗口 1 天
    }

    /** ⑧连段：完成 / 未完成（含 D9 归入完成的未识别值）一律中断，且不单独成段。 */
    @Test
    fun neutralMatchesInterruptStreaks() {
        val interrupted = summarize(
            listOf(
                m(2026, 3, 1, 8, 0, result = MatchResults.WIN),
                m(2026, 3, 1, 9, 0, result = MatchResults.WIN),
                m(2026, 3, 1, 10, 0, result = MatchResults.FINISHED),
                m(2026, 3, 1, 11, 0, result = MatchResults.WIN),
            ),
            window,
        )
        assertEquals("FINISHED 中断连段 ⇒ 最长连胜 2 而非 3", 2, interrupted.longestWinStreak!!)
        assertEquals(0, interrupted.longestLoseStreak!!)
        assertEquals(1, interrupted.currentStreak!!)
        assertEquals(3, interrupted.win)
        assertEquals(1, interrupted.finished)

        val losing = summarize(
            listOf(
                m(2026, 3, 1, 8, 0, result = MatchResults.LOSE),
                m(2026, 3, 1, 9, 0, result = MatchResults.LOSE),
                m(2026, 3, 1, 10, 0, result = MatchResults.UNFINISHED),
                m(2026, 3, 1, 11, 0, result = MatchResults.LOSE),
                m(2026, 3, 1, 12, 0, result = MatchResults.LOSE),
            ),
            window,
        )
        assertEquals(2, losing.longestLoseStreak!!)
        assertEquals("负数=当前连败", -2, losing.currentStreak!!)

        val endsNeutral = summarize(
            listOf(
                m(2026, 3, 1, 8, 0, result = MatchResults.WIN),
                m(2026, 3, 1, 9, 0, result = MatchResults.WIN),
                m(2026, 3, 1, 10, 0, result = MatchResults.FINISHED),
            ),
            window,
        )
        assertNull("最新一局非胜负局 ⇒ null（§8.3.1 禁止 0、禁止沿用更早连段）", endsNeutral.currentStreak)
        assertEquals(2, endsNeutral.longestWinStreak!!)
    }

    /** 入参乱序 ⇒ 内部按时间升序算连段与间隔。 */
    @Test
    fun unorderedInputIsSortedAscendingInternally() {
        val stats = summarize(
            listOf(
                m(2026, 3, 3, 10, 0, result = MatchResults.WIN),
                m(2026, 3, 1, 10, 0, result = MatchResults.LOSE),
                m(2026, 3, 2, 10, 0, result = MatchResults.WIN),
            ),
            window,
        )
        assertEquals(2, stats.gapSeconds.size)
        assertTrue(stats.gapSeconds.all { it > 0 })
        assertEquals("升序后 LOSE,WIN,WIN ⇒ 最长连胜 2", 2, stats.longestWinStreak!!)
        assertEquals("末尾 2 连胜就是当前连段", 2, stats.currentStreak!!)
    }

    /** 并列取最早。 */
    @Test
    fun tiesResolveToEarliestMatch() {
        val stats = summarize(
            listOf(
                m(2026, 3, 2, 10, 0, k = 12, d = 4, a = 0),
                m(2026, 3, 1, 10, 0, k = 12, d = 4, a = 0),
            ),
            window,
        )
        val earliest = LocalDateTime.of(2026, 3, 1, 10, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        assertEquals(12, stats.maxSingleKill!!)
        assertEquals(earliest, stats.maxSingleKillPlayAt)
        assertEquals(3.0, stats.bestMatchKda!!, 1e-9)
        assertEquals(earliest, stats.bestMatchKdaPlayAt)
    }

    // ------------------------------------------------------------------ helpers

    private fun m(
        y: Int, mo: Int, day: Int, h: Int, mi: Int,
        k: Int? = null, d: Int? = null, a: Int? = null,
        result: String? = MatchResults.WIN,
    ): Match = Match(
        playAt = LocalDateTime.of(y, mo, day, h, mi).atZone(ArcoConstants.ZONE).toEpochSecond(),
        kill = k, death = d, assist = a, result = result,
    )

    private fun at(
        playAt: Long, k: Int? = null, d: Int? = null, a: Int? = null,
        result: String? = MatchResults.WIN,
    ): Match = Match(playAt = playAt, kill = k, death = d, assist = a, result = result)

    private fun round(value: Double, decimals: Int): Double =
        BigDecimal(value).setScale(decimals, RoundingMode.HALF_UP).toDouble()
}
