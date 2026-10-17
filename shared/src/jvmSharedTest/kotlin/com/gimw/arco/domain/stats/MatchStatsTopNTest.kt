package com.gimw.arco.domain.stats

import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 规格 §6.1「顶级局」字段单测：最少阵亡局（minSingleDeath）/ 最高助攻局（maxSingleAssist）。
 * 口径与 maxSingleKill 同构 —— 只在有战绩局（胜+负）里选、并列取最早、缺值局该字段不参与比较（禁止用幻影 0 顶替 null）。
 */
class MatchStatsTopNTest {

    private val window = TimeWindow(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5))

    /** ①阵亡并列取最早：两局同为 0 阵亡 ⇒ 取 playAt 更早那局。 */
    @Test
    fun minDeathTiesResolveToEarliestMatch() {
        val stats = summarize(
            listOf(
                m(2026, 3, 2, 10, 0, k = 4, d = 0, a = 1),
                m(2026, 3, 1, 10, 0, k = 4, d = 0, a = 1),
                m(2026, 3, 3, 10, 0, k = 4, d = 3, a = 1),
            ),
            window,
        )
        val earliest = LocalDateTime.of(2026, 3, 1, 10, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        assertEquals(0, stats.minSingleDeath!!)
        assertEquals(earliest, stats.minSingleDeathPlayAt)
    }

    /** ②助攻并列取最早。 */
    @Test
    fun maxAssistTiesResolveToEarliestMatch() {
        val stats = summarize(
            listOf(
                m(2026, 3, 4, 10, 0, k = 1, d = 1, a = 9),
                m(2026, 3, 1, 10, 0, k = 1, d = 1, a = 9),
                m(2026, 3, 2, 10, 0, k = 1, d = 1, a = 5),
            ),
            window,
        )
        val earliest = LocalDateTime.of(2026, 3, 1, 10, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        assertEquals(9, stats.maxSingleAssist!!)
        assertEquals(earliest, stats.maxSingleAssistPlayAt)
    }

    /** ③0 阵亡是真实值：不得被「≤0 视为无数据」写成 null。 */
    @Test
    fun zeroDeathIsARealValueNotNull() {
        val playAt = LocalDateTime.of(2026, 3, 2, 9, 30).atZone(ArcoConstants.ZONE).toEpochSecond()
        val stats = summarize(listOf(at(playAt, k = 7, d = 0, a = 1)), window)
        assertEquals("0 阵亡必须返回 0 而非 null", 0, stats.minSingleDeath!!)
        assertEquals(playAt, stats.minSingleDeathPlayAt)
        assertEquals(1, stats.maxSingleAssist!!)
        assertEquals(playAt, stats.maxSingleAssistPlayAt)
    }

    /** ④缺值局（death / assist 为 null）不参与比较，也不把结果污染成 null。 */
    @Test
    fun nullDeathOrAssistSkippedNotComparedAsZero() {
        val stats = summarize(
            listOf(
                m(2026, 3, 1, 10, 0, k = 1, d = null, a = null),   // 有结果、无战绩 kv
                m(2026, 3, 2, 10, 0, k = 2, d = 4, a = 7),
                m(2026, 3, 3, 10, 0, k = 3, d = 2, a = 7),
            ),
            window,
        )
        val deathAt = LocalDateTime.of(2026, 3, 3, 10, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        val assistAt = LocalDateTime.of(2026, 3, 2, 10, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        assertEquals("null 阵亡局不得当成 0 夺走最小值", 2, stats.minSingleDeath!!)
        assertEquals(deathAt, stats.minSingleDeathPlayAt)
        assertEquals(7, stats.maxSingleAssist!!)
        assertEquals("助攻并列仍取最早", assistAt, stats.maxSingleAssistPlayAt)
    }

    /** ⑤空集 / 无战绩局：4 个顶级字段全 null。 */
    @Test
    fun emptyOrNoDecidedMatchesYieldsNullTopFields() {
        val empty = summarize(emptyList(), window)
        assertNull(empty.minSingleDeath)
        assertNull(empty.minSingleDeathPlayAt)
        assertNull(empty.maxSingleAssist)
        assertNull(empty.maxSingleAssistPlayAt)

        val noStats = summarize(
            listOf(
                m(2026, 3, 1, 10, 0, k = 99, d = 0, a = 99, result = MatchResults.FINISHED),
                m(2026, 3, 2, 10, 0, k = 99, d = 0, a = 99, result = MatchResults.UNFINISHED),
            ),
            window,
        )
        assertEquals(2, noStats.matchCount)
        assertEquals(0, noStats.statsMatchCount)
        assertNull(noStats.minSingleDeath)
        assertNull(noStats.minSingleDeathPlayAt)
        assertNull(noStats.maxSingleAssist)
        assertNull(noStats.maxSingleAssistPlayAt)
    }

    /** ⑥最少阵亡局与最高击杀局互相独立：不是同一局时 playAt 各自成立。 */
    @Test
    fun minDeathAndMaxKillAreIndependent() {
        val stats = summarize(
            listOf(
                m(2026, 3, 1, 10, 0, k = 2, d = 0, a = 0),
                m(2026, 3, 4, 10, 0, k = 20, d = 6, a = 0),
            ),
            window,
        )
        val killAt = LocalDateTime.of(2026, 3, 4, 10, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        val deathAt = LocalDateTime.of(2026, 3, 1, 10, 0).atZone(ArcoConstants.ZONE).toEpochSecond()
        assertEquals(20, stats.maxSingleKill!!)
        assertEquals(killAt, stats.maxSingleKillPlayAt)
        assertEquals(0, stats.minSingleDeath!!)
        assertEquals(deathAt, stats.minSingleDeathPlayAt)
        assertNotEquals("最高击杀局 ≠ 最少阵亡局", stats.maxSingleKillPlayAt, stats.minSingleDeathPlayAt)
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
}
