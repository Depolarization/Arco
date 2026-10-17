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
 * 名次榜纯函数单测（2026-10-17 用户裁决版）。断言**按派单比较链逐条手推**，不照抄实现表达式。
 * 🔴 被测口径：只排「有胜负」的局（完成/未完成行整行不进列表）；
 *    续排 = 固定优先级 K→D→A，主指标提到最前，其余两个各按**自己的默认方向**（K↓ D↑ A↓）；
 *    最终 tie-break = playAt 新→旧。
 * 被测 API 均在本包（同包直调，无需 import 被测源文件）。
 */
class RankMatchesTest {

    // ── A. 非胜负（无 K/D/A）行**被排除**：3 有值 + 2 无值 ⇒ 只剩 3 行、名次 1..3 ──
    @Test
    fun rowsWithoutStatsAreExcludedEntirely() {
        val out = rankMatches(mixedBatch(), SortMetric.KILL, SortDirection.DESC)
        assertEquals(3, out.size)
        assertEquals(listOf(1, 2, 3), out.map { it.rank })
        assertEquals(listOf(5, 3, 1), out.map { it.kill })
        // 被排除的两行（playAt 400/500）任何一档都不该出现
        assertTrue(out.none { it.playAt == 400L || it.playAt == 500L })
    }

    // ── B. 按 K↓：链 K↓ → D↑ → A↓（用户确认口径三实例，逐字） ──
    //   K10/D4/A11 > K10/D4/A10 > K10/D5/A10
    @Test
    fun killDescChainsDeathAscThenAssistDesc() {
        val rows = listOf(
            row(100L, k = 10, d = 5, a = 10),   // 该当第三：D 最大
            row(200L, k = 10, d = 4, a = 10),   // 该当第二：D 与首行并列 ⇒ 比 A（A↓）
            row(300L, k = 10, d = 4, a = 11),   // 该当第一：K、D 并列 ⇒ A 多者先
        )
        val out = rankMatches(rows, SortMetric.KILL, SortDirection.DESC)
        assertEquals(listOf(300L, 200L, 100L), out.map { it.playAt })
        assertEquals(listOf(11, 10, 10), out.map { it.assist })
        assertEquals(listOf(4, 4, 5), out.map { it.death })
    }

    // ── C. 按 D↑：链 D↑ → K↓ → A↓ ⇒ D 少者先；D 相同则 K 多者先 ──
    @Test
    fun deathAscChainsKillDesc() {
        val rows = listOf(
            row(100L, k = 3, d = 4, a = 9),
            row(200L, k = 7, d = 4, a = 1),
            row(300L, k = 5, d = 5, a = 9),
        )
        val out = rankMatches(rows, SortMetric.DEATH, SortDirection.ASC)
        // D4 全在 D5 前；两条 D4 里 K7(p200) 先于 K3(p100)
        assertEquals(listOf(200L, 100L, 300L), out.map { it.playAt })
        assertEquals(listOf(4, 4, 5), out.map { it.death })
        assertEquals(listOf(7, 3, 5), out.map { it.kill })
    }

    // ── D. 按 A↓：链 A↓ → K↓ → D↑ ⇒ A 多者先；A 相同则 K 多者先 ──
    @Test
    fun assistDescChainsKillDescThenDeathAsc() {
        val rows = listOf(
            row(100L, k = 2, d = 1, a = 10),
            row(200L, k = 8, d = 1, a = 10),
            row(300L, k = 5, d = 1, a = 11),
        )
        val out = rankMatches(rows, SortMetric.ASSIST, SortDirection.DESC)
        assertEquals(listOf(300L, 200L, 100L), out.map { it.playAt })
        assertEquals(listOf(11, 10, 10), out.map { it.assist })
        assertEquals(listOf(5, 8, 2), out.map { it.kill })
    }

    // ── E. 🔴 同列再点翻转方向后，**续排方向不翻转**：K 升序时 D 仍是升序（自己的默认） ──
    @Test
    fun secondaryKeysKeepOwnDefaultDirectionWhenPrimaryFlips() {
        val rows = listOf(
            row(100L, k = 5, d = 5, a = 0),
            row(200L, k = 5, d = 3, a = 0),
            row(300L, k = 5, d = 4, a = 0),
        )
        val asc = rankMatches(rows, SortMetric.KILL, SortDirection.ASC)
        // K 全并列 ⇒ 续排 D↑（非 D↓）⇒ 3,4,5
        assertEquals(listOf(200L, 300L, 100L), asc.map { it.playAt })
        assertEquals(listOf(3, 4, 5), asc.map { it.death })

        val desc = rankMatches(rows, SortMetric.KILL, SortDirection.DESC)
        // 主指标翻向不影响续排：D 仍升序
        assertEquals(listOf(200L, 300L, 100L), desc.map { it.playAt })
        assertEquals(listOf(3, 4, 5), desc.map { it.death })
    }

    // ── F. A 相同且 K 也相同时，续排末档 D↑ 生效（链走完才轮到 playAt） ──
    @Test
    fun lastChainKeyDeathAscBreaksKillAndAssistTie() {
        val rows = listOf(
            row(100L, k = 6, d = 2, a = 6),
            row(200L, k = 6, d = 1, a = 6),
        )
        val out = rankMatches(rows, SortMetric.ASSIST, SortDirection.DESC)
        assertEquals(listOf(200L, 100L), out.map { it.playAt })
        assertEquals(listOf(1, 2), out.map { it.death })
    }

    // ── G. 最终 tie-break：三值全同 ⇒ playAt 新→旧 ──
    @Test
    fun equalAllChainKeysFallBackToPlayAtNewestFirst() {
        val out = rankMatches(tieBatch(), SortMetric.KILL, SortDirection.DESC)
        assertEquals(listOf(300L, 200L, 100L), out.map { it.playAt })
        assertEquals(listOf(1, 2, 3), out.map { it.rank })
    }

    // ── H. tie-break 不随方向翻转：同一批全同值数据 DESC 与 ASC 顺序完全相同 ──
    @Test
    fun playAtTieBreakDoesNotFlipWithDirection() {
        val desc = rankMatches(tieBatch(), SortMetric.KILL, SortDirection.DESC)
        val asc = rankMatches(tieBatch(), SortMetric.KILL, SortDirection.ASC)
        assertEquals(desc.map { it.playAt }, asc.map { it.playAt })
        assertEquals(desc.map { it.rank }, asc.map { it.rank })
    }

    // ── I. 全为非胜负（无值）⇒ 返回**空列表**（不再是「全排末尾」） ──
    @Test
    fun allRowsWithoutStatsYieldEmptyList() {
        val rows = listOf(
            row(100L, k = null, d = 1, a = 1),
            row(300L, k = 1, d = null, a = 1),
            row(200L, k = null, d = null, a = null, result = MatchResults.FINISHED),
        )
        val out = rankMatches(rows, SortMetric.KILL, SortDirection.DESC)
        assertTrue(out.isEmpty())
    }

    // ── J. 空输入 ⇒ 空列表，不抛异常 ──
    @Test
    fun emptyInputYieldsEmptyList() {
        assertTrue(rankMatches(emptyList(), SortMetric.KDA, SortDirection.ASC).isEmpty())
    }

    // ── K. 名次连续 1..n，无空洞、无重复（含 6 行混合批次里的有值行） ──
    @Test
    fun ranksAreContiguousOneToN() {
        val out = rankMatches(bigBatch(), SortMetric.DEATH, SortDirection.ASC)
        assertEquals((1..out.size).toList(), out.map { it.rank })
        assertEquals(out.size, out.map { it.rank }.distinct().size)
        assertTrue(out.all { it.rank >= 1 })
    }

    // ── L. 单局有值 ⇒ rank==1；混入的无值局不进列表 ──
    @Test
    fun singleStatRowGetsRankOne() {
        val rows = listOf(
            row(100L, k = 2, d = 1, a = 1),
            row(200L, k = null, d = null, a = null, result = MatchResults.UNFINISHED),
        )
        val out = rankMatches(rows, SortMetric.KILL, SortDirection.DESC)
        assertEquals(1, out.size)
        assertEquals(1, out[0].rank)
        assertEquals(100L, out[0].playAt)
    }

    // ── M. KDA 口径保留（UI 不暴露，但函数仍可排）：KDA 并列 ⇒ 续排 K↓ ──
    @Test
    fun kdaMetricStillSortsWithFiniteValuesAndKillTieBreak() {
        val rows = listOf(
            row(100L, k = 5, d = 0, a = 0),    // KDA 5.0
            row(200L, k = 10, d = 2, a = 0),   // KDA 5.0
            row(300L, k = 2, d = 1, a = 2),    // KDA 4.0
            row(400L, k = 3, d = 3, a = 0),    // KDA 1.0
        )
        val desc = rankMatches(rows, SortMetric.KDA, SortDirection.DESC)
        // 两个 5.0 并列 ⇒ 续排 K↓ ⇒ K10(p200) 先于 K5(p100)
        assertEquals(listOf(200L, 100L, 300L, 400L), desc.map { it.playAt })
        assertEquals(listOf(1, 2, 3, 4), desc.map { it.rank })

        val asc = rankMatches(rows, SortMetric.KDA, SortDirection.ASC)
        assertEquals(listOf(400L, 300L, 200L, 100L), asc.map { it.playAt })
    }

    // ── N. singleMatchKda 边界:death=0 有限、(0,0,0)=0.0、常规值精确 ──
    @Test
    fun singleMatchKdaBoundaries() {
        assertEquals(5.0, singleMatchKda(5, 0, 0), 1e-9)       // max(0,1)=1 ⇒ 5/1
        assertEquals(0.0, singleMatchKda(0, 0, 0), 1e-9)       // 0/1
        assertEquals(8.0 / 3.0, singleMatchKda(7, 3, 1), 1e-9) // (7+1)/max(3,1)
        assertFalse(singleMatchKda(5, 0, 0).isInfinite())
        assertFalse(singleMatchKda(0, 0, 0).isNaN())
    }

    // ── O. defaultDirection：阵亡升序，其余降序（KDA 口径同属降序档） ──
    @Test
    fun defaultDirectionIsAscOnlyForDeath() {
        assertEquals(SortDirection.ASC, defaultDirection(SortMetric.DEATH))
        assertEquals(SortDirection.DESC, defaultDirection(SortMetric.KILL))
        assertEquals(SortDirection.DESC, defaultDirection(SortMetric.ASSIST))
        assertEquals(SortDirection.DESC, defaultDirection(SortMetric.KDA))
    }

    // ── P. rangeBounds 四档:ALL_LOCAL=null;其余端点逐字取 dayBoundsEpoch ──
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

    // ── Q. hasStats:三字段齐全 true;任一 null false ──
    @Test
    fun hasStatsRequiresAllThreeNonNull() {
        assertTrue(row(1L, k = 0, d = 0, a = 0).hasStats())
        assertFalse(row(1L, k = null, d = 1, a = 1).hasStats())
        assertFalse(row(1L, k = 1, d = null, a = 1).hasStats())
        assertFalse(row(1L, k = 1, d = 1, a = null).hasStats())
        assertFalse(row(1L, k = null, d = null, a = null).hasStats())
    }

    // ── R. 结果列透传：RankedRow 只可能是 WIN/LOSE（无值行已被排除） ──
    @Test
    fun rankedRowsCarryResultForWinLoseTag() {
        val rows = listOf(
            row(100L, k = 5, d = 1, a = 1, result = MatchResults.WIN),
            row(200L, k = 3, d = 1, a = 1, result = MatchResults.LOSE),
        )
        val out = rankMatches(rows, SortMetric.KILL, SortDirection.DESC)
        assertEquals(listOf(MatchResults.WIN, MatchResults.LOSE), out.map { it.result })
    }

    // ───────────────────────────────────────────────────────────── helpers

    /** A/L 共用批次：3 局有值（kill 5/3/1）+ 2 局无值。 */
    private fun mixedBatch(): List<MatchEntity> = listOf(
        row(100L, k = 3, d = 1, a = 1),
        row(200L, k = 5, d = 1, a = 1),
        row(300L, k = 1, d = 1, a = 1),
        row(400L, k = null, d = 2, a = 2),                                     // 缺一字段 ⇒ 排除
        row(500L, k = null, d = null, a = null, result = MatchResults.FINISHED), // 全 null ⇒ 排除
    )

    /** G/H 共用批次:三值全同、playAt 各不相同 ⇒ 纯靠 playAt 定序。 */
    private fun tieBatch(): List<MatchEntity> = listOf(
        row(100L, k = 4, d = 1, a = 1),
        row(300L, k = 4, d = 1, a = 1),
        row(200L, k = 4, d = 1, a = 1),
    )

    /** K 用批次：4 有值 + 2 无值 ⇒ 只需验证名次连续。 */
    private fun bigBatch(): List<MatchEntity> = listOf(
        row(100L, k = 1, d = 2, a = 1),
        row(200L, k = 2, d = 1, a = 1),
        row(300L, k = 3, d = 4, a = 1),
        row(400L, k = null, d = null, a = null, result = MatchResults.FINISHED),
        row(500L, k = 4, d = 1, a = 1),
        row(600L, k = 5, d = null, a = null),
        row(700L, k = 6, d = 3, a = 1),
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
