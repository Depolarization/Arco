package com.gimw.arco.domain.rank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * scoreAfterEachMatch() 单测（F8 逐局「分数」列，自研口径）：
 * 单调性、新手保护、跨赛季连续、边界局不出列、赛季外不出分，以及与 simulate() 同源的一致性（每季末局 = endScore）。
 */
class ScoreAfterMatchTest {

    private fun s(vararg pairs: Pair<Long, String?>) = pairs.map { MatchInput(it.first, it.second) }

    // ── 单调性 + 单局分值 ──────────────────────────────────────────

    @Test
    fun winAlwaysAdds80() {
        val season = listOf(SeasonInput("s1", 0L, 100_000L))
        val scores = scoreAfterEachMatch(season, s(1L to "WIN", 2L to "WIN", 3L to "WIN"))
        assertEquals(mapOf(1L to 80L, 2L to 160L, 3L to 240L), scores)
    }

    @Test
    fun loseAt0ProtectedTo0() {
        // 0 分 < 800 ⇒ 新手保护生效，LOSE 不扣
        val season = listOf(SeasonInput("s1", 0L, 100_000L))
        val scores = scoreAfterEachMatch(season, s(1L to "LOSE"))
        assertEquals(0L, scores[1L])
    }

    @Test
    fun finishedKeepsScoreUnchanged() {
        val season = listOf(SeasonInput("s1", 0L, 100_000L))
        val scores = scoreAfterEachMatch(season, s(1L to "FINISHED", 2L to null))
        assertEquals(0L, scores[1L])
        assertEquals(0L, scores[2L])
    }

    /** 从 0 分起：10 个 WIN 冲到 800，第 11 个 LOSE 在 800 处扣 -20 → 780，第 12 个在 780 受保护。 */
    @Test
    fun loseNewbieProtectionFloorAt800() {
        val season = listOf(SeasonInput("s1", 0L, 100_000L))
        val matches = (1L..10L).map { MatchInput(it, "WIN") } +
            (11L..13L).map { MatchInput(it, "LOSE") }
        val scores = scoreAfterEachMatch(season, matches)
        assertEquals(800L, scores[10L])  // 10 * 80
        assertEquals(780L, scores[11L])  // 800 处仍扣 -20
        assertEquals(780L, scores[12L])  // 780 (<800) 受保护 → 不扣
        assertEquals(780L, scores[13L])
    }

    /** 🔴 UNFINISHED 不豁免：即便低于 800 保护线，UNFINISHED 仍 -80。 */
    @Test
    fun unfinishedNeverExempted() {
        val season = listOf(SeasonInput("s1", 0L, 100_000L))
        val matches = (1L..10L).map { MatchInput(it, "WIN") } + MatchInput(11L, "UNFINISHED")
        val scores = scoreAfterEachMatch(season, matches)
        assertEquals(800L, scores[10L])
        assertEquals(720L, scores[11L])  // 800 - 80
    }

    // ── 跨赛季连续 ────────────────────────────────────────────────

    /** 上季 24 胜 → 末分 1920（宗师0星）⇒ 下季继承 中坚0星（800）⇒ 首胜 880。 */
    @Test
    fun crossSeasonInheritanceContinuity() {
        val seasons = listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L))
        val wins1 = (1L..24L).map { MatchInput(it, "WIN") } // 全落 s1（<=1000）
        val scores = scoreAfterEachMatch(seasons, wins1 + MatchInput(1001L, "WIN"))
        assertEquals(1920L, scores[24L])   // s1 末局 = endScore
        assertEquals(880L, scores[1001L])  // s2 继承 800 起 + 80
    }

    /**
     * 🔴 2026-11-04：空季也推进继承链 —— 其后赛季的逐局分必须按「降档后的起点」算，
     * 否则逐局记录页的分数会与段位页的赛季分分叉。
     */
    @Test
    fun emptyMiddleSeasonAdvancesChainForLaterSeasons() {
        val seasons = listOf(
            SeasonInput("s1", 0L, 1000L),
            SeasonInput("s2", 1001L, 2000L),   // 空
            SeasonInput("s3", 2001L, 3000L),
        )
        // s1：20 胜 → 1600（菁英3星）→ 空季继承 800 → s3 再继承 400
        val matches = (1L..20L).map { MatchInput(it, "WIN") } + MatchInput(2500L, "WIN")
        val scores = scoreAfterEachMatch(seasons, matches)
        assertEquals(1600L, scores[20L])
        assertEquals(480L, scores[2500L])   // 400 + 80
    }

    // ── 边界局 / 赛季外 ──────────────────────────────────────────

    /** 落在任何赛季 [playStart,playEnd] 闭区间外的局 ⇒ 不进 map（不猜值）。 */
    @Test
    fun matchesOutsideAllSeasonsAbsent() {
        val seasons = listOf(SeasonInput("s1", 0L, 1000L))
        val scores = scoreAfterEachMatch(seasons, s(500L to "WIN", 1500L to "WIN", 2000L to "LOSE"))
        assertEquals(setOf(500L), scores.keys)
        assertFalse(scores.containsKey(1500L))
        assertFalse(scores.containsKey(2000L))
    }

    /** 🔴 2026-10-18 改语义：null 边界赛季不出分**且不推进继承链**，其后实边界赛季从初程 0 星起。 */
    @Test
    fun nullBoundarySeasonEmitsNothingAndDoesNotAdvanceChain() {
        val seasons = listOf(SeasonInput("null", null, null), SeasonInput("real", 100L, 200L))
        val scores = scoreAfterEachMatch(seasons, s(150L to "WIN"))
        assertEquals(1, scores.size)
        // 旧行为「null 季产一行 → 继承」已作废；现为 初程 0 星 + 80 = 80
        assertEquals(80L, scores[150L])
    }

    /** 只有 null 边界赛季 ⇒ 全 map 空。 */
    @Test
    fun onlyNullBoundarySeasonGivesEmpty() {
        val scores = scoreAfterEachMatch(listOf(SeasonInput("null", null, null)), s(5L to "WIN"))
        assertTrue(scores.isEmpty())
    }

    @Test
    fun emptySeasonsOrEmptyMatchesGiveEmpty() {
        assertTrue(scoreAfterEachMatch(emptyList(), s(1L to "WIN")).isEmpty())
        assertTrue(scoreAfterEachMatch(listOf(SeasonInput("s1", 0L, 100L)), emptyList()).isEmpty())
    }

    // ── 反向：单调性 / 一致性 ─────────────────────────────────────

    /** 纯 LOSE 序列分数非增。 */
    @Test
    fun loseOnlySequenceIsNonIncreasing() {
        val scores = scoreAfterEachMatch(listOf(SeasonInput("s1", 0L, 100_000L)), (1L..20L).map { MatchInput(it, "LOSE") })
        val seq = (1L..20L).mapNotNull { scores[it] }
        assertEquals(20, seq.size)
        seq.zipWithNext().forEach { (a, b) -> assertTrue("期望非增：$a -> $b", b <= a) }
    }

    /** 🔴 与 simulate() 同源：每季「窗内最后一局」的游标值 == 该季 simulate().endScore。 */
    @Test
    fun agreesWithSimulateEndScore() {
        val seasons = listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L))
        val matches = listOf(
            MatchInput(100, "WIN"), MatchInput(500, "LOSE"), MatchInput(900, "UNFINISHED"),
            MatchInput(1100, "WIN"), MatchInput(1101, "WIN"), MatchInput(2500, "WIN"), // 2500 出窗
        )
        val scores = scoreAfterEachMatch(seasons, matches)
        val sim = simulate(seasons, matches)
        for (season in seasons) {
            val start = season.playStartSec!!; val end = season.playEndSec!!
            val lastInWindow = matches.filter { it.playAtSec in start..end }.maxOfOrNull { it.playAtSec }
            val endResult = sim.first { it.seasonKey == season.seasonKey }
            if (lastInWindow != null) {
                assertEquals("${season.seasonKey} 末局应等于 simulate endScore", endResult.endScore, scores.getValue(lastInWindow))
            }
        }
        assertFalse("出窗局不应有分", scores.containsKey(2500L))
    }
}
