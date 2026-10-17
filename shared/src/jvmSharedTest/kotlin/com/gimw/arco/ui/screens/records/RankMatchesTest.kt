package com.gimw.arco.ui.screens.records

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.stats.MatchResults
import com.gimw.arco.domain.time.dayBoundsEpoch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 排序视图纯函数(方案 B)独立单测。断言**按派单规格逐条推导**,不照抄实现表达式。
 * 被测 API 均在本包(同包直调,无需 import 被测源文件)。
 */
class RankMatchesTest {

    // ── A. KILL DESC:5 局固定 kill ⇒ 值大在前,名次依次 1..5 ──
    @Test
    fun killDescOrdersByValueDescending() {
        val out = rankMatches(killBatch(), SortMetric.KILL, SortDirection.DESC)
        assertEquals(listOf(5, 3, 3, 2, 1), out.rows.map { it.kill })
        assertEquals(listOf(1, 2, 3, 4, 5), out.rows.map { it.rank })
        // 同值(两个 kill=3)并列:playAt 新→旧 ⇒ p300 先于 p200
        assertEquals(listOf(100L, 300L, 200L, 400L, 500L), out.rows.map { it.playAt })
    }

    // ── B. KILL ASC:同一批数据,值小在前;同值并列仍按 playAt 新→旧(不翻转) ──
    @Test
    fun killAscReversesButTieBreakStaysNewToOld() {
        val out = rankMatches(killBatch(), SortMetric.KILL, SortDirection.ASC)
        assertEquals(listOf(1, 2, 3, 3, 5), out.rows.map { it.kill })
        assertEquals(listOf(1, 2, 3, 4, 5), out.rows.map { it.rank })
        // kill=3 的两局在 ASC 下依旧 p300 先于 p200
        assertEquals(listOf(500L, 400L, 300L, 200L, 100L), out.rows.map { it.playAt })
    }

    // ── C. DEATH ASC:最少阵亡在前 ⇒ death 小者 rank 小 ──
    @Test
    fun deathAscLeastDeathFirst() {
        val rows = listOf(
            row(10L, k = 4, d = 5, a = 1),
            row(20L, k = 4, d = 1, a = 1),
            row(30L, k = 4, d = 3, a = 1),
        )
        val out = rankMatches(rows, SortMetric.DEATH, SortDirection.ASC)
        assertEquals(listOf(1, 3, 5), out.rows.map { it.death })
        assertEquals(listOf(1, 2, 3), out.rows.map { it.rank })
    }

    // ── D. ASSIST DESC:助攻多在前 ──
    @Test
    fun assistDescMostFirst() {
        val rows = listOf(
            row(11L, k = 0, d = 0, a = 2),
            row(12L, k = 0, d = 0, a = 7),
            row(13L, k = 0, d = 0, a = 4),
        )
        val out = rankMatches(rows, SortMetric.ASSIST, SortDirection.DESC)
        assertEquals(listOf(7, 4, 2), out.rows.map { it.assist })
        assertEquals(listOf(1, 2, 3), out.rows.map { it.rank })
    }

    // ── E. KDA DESC + ASC:含 death=0 局(验 max(D,1) 生效、无 Infinity 干扰);KDA 并列按 playAt 新→旧 ──
    @Test
    fun kdaDescAndAscHandleZeroDeathWithoutInfinity() {
        // 期望 KDA(按规格 (K+A)/max(D,1) 手算):
        //   p100 k5 d0 a0 ⇒ 5.0 | p200 k10 d2 a0 ⇒ 5.0 | p300 k2 d1 a2 ⇒ 4.0 | p400 k3 d3 a0 ⇒ 1.0
        val rows = listOf(
            row(100L, k = 5, d = 0, a = 0),
            row(200L, k = 10, d = 2, a = 0),
            row(300L, k = 2, d = 1, a = 2),
            row(400L, k = 3, d = 3, a = 0),
        )
        val desc = rankMatches(rows, SortMetric.KDA, SortDirection.DESC)
        assertEquals(listOf(5.0, 5.0, 4.0, 1.0), desc.rows.map { it.kda })
        assertEquals(listOf(1, 2, 3, 4), desc.rows.map { it.rank })
        // 两个 5.0 并列 ⇒ p200(大) 先于 p100
        assertEquals(listOf(200L, 100L, 300L, 400L), desc.rows.map { it.playAt })
        assertTrue(desc.rows.map { it.kda }.all { it != null && it.isFinite() })

        val asc = rankMatches(rows, SortMetric.KDA, SortDirection.ASC)
        assertEquals(listOf(1.0, 4.0, 5.0, 5.0), asc.rows.map { it.kda })
        // ASC 下并列仍 playAt 新→旧 ⇒ p200 先于 p100
        assertEquals(listOf(400L, 300L, 200L, 100L), asc.rows.map { it.playAt })
    }

    // ── F. tie-break 确定性:三局 kill 相同、playAt 不同 ⇒ 严格 playAt 大→小,rank 依次 1/2/3 ──
    @Test
    fun equalMetricOrdersByPlayAtDescending() {
        val out = rankMatches(tieBatch(), SortMetric.KILL, SortDirection.DESC)
        assertEquals(listOf(300L, 200L, 100L), out.rows.map { it.playAt })
        assertEquals(listOf(1, 2, 3), out.rows.map { it.rank })
    }

    // ── G. tie-break 不随方向翻转:同一批同值数据 DESC 与 ASC 结果顺序完全相同 ──
    @Test
    fun tieBreakDoesNotFlipWithDirection() {
        val desc = rankMatches(tieBatch(), SortMetric.KILL, SortDirection.DESC)
        val asc = rankMatches(tieBatch(), SortMetric.KILL, SortDirection.ASC)
        assertEquals(desc.rows.map { it.playAt }, asc.rows.map { it.playAt })
        assertEquals(desc.rows.map { it.rank }, asc.rows.map { it.rank })
    }

    // ── H. 缺值行排末尾:3 有值 + 2 缺值(kill=null 一局;FINISHED 三字段全 null 一局) ──
    @Test
    fun missingStatRowsSentToTailWithNullRank() {
        val rows = listOf(
            row(100L, k = 3, d = 1, a = 1),
            row(200L, k = 5, d = 1, a = 1),
            row(300L, k = 1, d = 1, a = 1),
            row(400L, k = null, d = 2, a = 2),                              // 缺一字段 ⇒ 缺值
            row(500L, k = null, d = null, a = null, result = MatchResults.FINISHED), // 全 null ⇒ 缺值
        )
        val out = rankMatches(rows, SortMetric.KILL, SortDirection.DESC)
        assertEquals(5, out.rows.size)
        assertEquals(3, out.rankedCount)
        assertEquals(2, out.missingCount)
        assertEquals(listOf(1, 2, 3), out.rows.take(3).map { it.rank })
        assertNull(out.rows[3].rank)
        assertNull(out.rows[4].rank)
        // 缺值尾部彼此按 playAt 大→小 ⇒ p500 先于 p400
        assertEquals(listOf(500L, 400L), out.rows.drop(3).map { it.playAt })
        assertEquals(out.rows.size, out.rankedCount + out.missingCount)
    }

    // ── I. 全为缺值:rankedCount=0,missingCount=N,全部 rank=null 且 playAt 大→小 ──
    @Test
    fun allMissingRowsRankedNullInPlayAtDescendingOrder() {
        val rows = listOf(
            row(100L, k = null, d = 1, a = 1),
            row(300L, k = 1, d = null, a = 1),
            row(200L, k = 1, d = 1, a = null),
        )
        val out = rankMatches(rows, SortMetric.KILL, SortDirection.DESC)
        assertEquals(0, out.rankedCount)
        assertEquals(3, out.missingCount)
        assertTrue(out.rows.all { it.rank == null })
        assertEquals(listOf(300L, 200L, 100L), out.rows.map { it.playAt })
    }

    // ── J. 空输入:rows 空、两计数 0,不抛异常 ──
    @Test
    fun emptyInputYieldsEmptyResult() {
        val out = rankMatches(emptyList(), SortMetric.KDA, SortDirection.ASC)
        assertTrue(out.rows.isEmpty())
        assertEquals(0, out.rankedCount)
        assertEquals(0, out.missingCount)
    }

    // ── K. 单局有值 ⇒ rank==1 ──
    @Test
    fun singleStatRowGetsRankOne() {
        val out = rankMatches(listOf(row(100L, k = 2, d = 1, a = 1)), SortMetric.KILL, SortDirection.DESC)
        assertEquals(1, out.rows.size)
        assertEquals(1, out.rows[0].rank)
        assertEquals(1, out.rankedCount)
        assertEquals(0, out.missingCount)
    }

    // ── L. singleMatchKda 边界:death=0 有限、(0,0,0)=0.0、常规值精确 ──
    @Test
    fun singleMatchKdaBoundaries() {
        assertEquals(5.0, singleMatchKda(5, 0, 0), 1e-9)   // max(0,1)=1 ⇒ 5/1
        assertEquals(0.0, singleMatchKda(0, 0, 0), 1e-9)   // 0/1
        assertEquals(8.0 / 3.0, singleMatchKda(7, 3, 1), 1e-9) // (7+1)/max(3,1)
        assertFalse(singleMatchKda(5, 0, 0).isInfinite())
        assertFalse(singleMatchKda(0, 0, 0).isNaN())
    }

    // ── M. rangeBounds 四档:ALL_LOCAL=null;其余端点逐字取 dayBoundsEpoch ──
    @Test
    fun rangeBoundsUsesGameDayEdges() {
        val currentDay = LocalDate.of(2026, 3, 10)
        val boundaryHour = 4

        assertNull(rangeBounds(RankRange.ALL_LOCAL, currentDay, boundaryHour))

        val (dayStart, dayEnd) = dayBoundsEpoch(currentDay, boundaryHour)
        assertEquals(dayStart..dayEnd, rangeBounds(RankRange.CURRENT_DAY, currentDay, boundaryHour))

        val (from7, _) = dayBoundsEpoch(currentDay.minusDays(6), boundaryHour)
        assertEquals(from7..dayEnd, rangeBounds(RankRange.DAY_7, currentDay, boundaryHour))

        val (from30, _) = dayBoundsEpoch(currentDay.minusDays(29), boundaryHour)
        assertEquals(from30..dayEnd, rangeBounds(RankRange.DAY_30, currentDay, boundaryHour))
    }

    // ── N. hasStats:三字段齐全 true;任一 null false ──
    @Test
    fun hasStatsRequiresAllThreeNonNull() {
        assertTrue(row(1L, k = 0, d = 0, a = 0).hasStats())
        assertFalse(row(1L, k = null, d = 1, a = 1).hasStats())
        assertFalse(row(1L, k = 1, d = null, a = 1).hasStats())
        assertFalse(row(1L, k = 1, d = 1, a = null).hasStats())
        assertFalse(row(1L, k = null, d = null, a = null).hasStats())
    }

    // ───────────────────────────────────────────────────────────── helpers

    /** A/B 共用批次:kill 含并列(两个 3),playAt 各不相同。 */
    private fun killBatch(): List<MatchEntity> = listOf(
        row(100L, k = 5, d = 0, a = 0),
        row(300L, k = 3, d = 0, a = 0),
        row(200L, k = 3, d = 0, a = 0),
        row(500L, k = 1, d = 0, a = 0),
        row(400L, k = 2, d = 0, a = 0),
    )

    /** F/G 共用批次:kill 全相同(4)、playAt 各不相同 ⇒ 纯靠 tie-break 定序。 */
    private fun tieBatch(): List<MatchEntity> = listOf(
        row(100L, k = 4, d = 1, a = 1),
        row(300L, k = 4, d = 1, a = 1),
        row(200L, k = 4, d = 1, a = 1),
    )

    private fun row(
        playAt: Long,
        k: Int?,
        d: Int?,
        a: Int?,
        result: String? = MatchResults.WIN,
    ): MatchEntity = MatchEntity(
        gameUid = "U1",
        playAt = playAt,
        kill = k,
        death = d,
        assist = a,
        result = result,
        resultRaw = null,
        rawKv = "",
        schemaVersion = 1,
        syncedAt = 0L,
        cloudSynced = false,
    )
}
