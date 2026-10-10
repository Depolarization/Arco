package com.gimw.arco.domain.rank

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * matchDelta()/simulate() 单测（派单 T11b §6 / 数据文档 §4、§4.7、§6.1）：
 * 新手保护边界（799/800）、UNFINISHED 不豁免、穿越 800 的逐局序列、两赛季继承链、
 * 游玩期外不计分、endScore 恒等、null 边界赛季仍输出、赛季排序。
 */
class RankSimulationTest {

    // ── matchDelta ──

    @Test
    fun winAndZeroCases() {
        assertEquals(80L, matchDelta("WIN", 1000))
        assertEquals(0L, matchDelta("FINISHED", 1000))
        assertEquals(0L, matchDelta(null, 1000))
        assertEquals(0L, matchDelta("UNKNOWN", 1000))
        assertEquals(0L, matchDelta("GARBAGE", 1000))
    }

    @Test
    fun loseNewbieProtectionBoundary() {
        // 800 分以上 LOSE = -20
        assertEquals(-20L, matchDelta("LOSE", 800))
        assertEquals(-20L, matchDelta("LOSE", 1500))
        // 799 分 LOSE = 0（边界）
        assertEquals(0L, matchDelta("LOSE", 799))
        assertEquals(0L, matchDelta("LOSE", 0))
    }

    @Test
    fun unfinishedNotExemptEvenUnderProtection() {
        // 新手保护不豁免 UNFINISHED（§6.1 约束2）
        assertEquals(-80L, matchDelta("UNFINISHED", 799))
        assertEquals(-80L, matchDelta("UNFINISHED", 0))
        assertEquals(-80L, matchDelta("UNFINISHED", 2000))
    }

    // ── simulate ──

    @Test
    fun firstSeasonStartsAt1100Crossing800() {
        // 纯 WIN/LOSE 序列：1100 起，15 个 LOSE → 800，第 16 个 LOSE → 780，
        // 第 17/18 个 LOSE 在 780 受新手保护 = 0；随后 WIN→860、LOSE→840、WIN→920。
        val matches = buildList {
            (1..18).forEach { add(MatchInput(it.toLong(), "LOSE")) }
            add(MatchInput(19, "WIN"))
            add(MatchInput(20, "LOSE"))
            add(MatchInput(21, "WIN"))
        }
        val result = simulate(listOf(SeasonInput("s1", 0L, 1000L)), matches).single()
        assertEquals(1100L, result.startScore)
        // 保护消失前（800 及以上）16 个 LOSE 生效 = -320；保护后 2 个 LOSE = 0；
        // 两个 WIN = +160；860 处 LOSE = -20 ⇒ delta=-180
        assertEquals(-180L, result.delta)
        assertEquals(920L, result.endScore)
    }

    @Test
    fun twoSeasonInheritanceChain() {
        // 链 A：上赛季 24 个 WIN → endScore=3020（传奇0星）⇒ 下赛季 startScore=1100
        val winsA = (1..24).map { MatchInput(it.toLong(), "WIN") }
        val seasonsA = listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L))
        val resultA = simulate(seasonsA, winsA)
        assertEquals(3020L, resultA[0].endScore)
        assertEquals(Rank(6, 0), locate(resultA[0].endScore))
        assertEquals(1100L, resultA[1].startScore)
        assertEquals(0L, resultA[1].delta)
        assertEquals(1100L, resultA[1].endScore)

        // 链 B（§3.3 权威表）：上赛季 20 个 WIN → endScore=2700（巨匠3星）⇒ 下赛季 startScore=1000
        val winsB = (1..20).map { MatchInput(it.toLong(), "WIN") }
        val resultB = simulate(
            listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L)),
            winsB,
        )
        assertEquals(2700L, resultB[0].endScore)
        assertEquals(Rank(5, 3), locate(resultB[0].endScore))
        assertEquals(1000L, resultB[1].startScore)
    }

    @Test
    fun onlyPlayWindowMatchesCounted() {
        // 窗口 1000..2000：区间外 WIN/LOSE 不进 delta；两端点闭区间计入
        val matches = listOf(
            MatchInput(999, "WIN"),    // 准备期：不计
            MatchInput(1000, "WIN"),   // 左端点：计 +80
            MatchInput(2000, "WIN"),   // 右端点：计 +80
            MatchInput(2001, "LOSE"),  // 展示期：不计
        )
        val result = simulate(listOf(SeasonInput("s1", 1000L, 2000L)), matches).single()
        assertEquals(160L, result.delta)
        assertEquals(1260L, result.endScore)
    }

    @Test
    fun endScoreEqualsStartPlusDelta() {
        val matches = listOf(
            MatchInput(1, "WIN"),
            MatchInput(2, "LOSE"),
            MatchInput(3, "UNFINISHED"),
            MatchInput(4, "FINISHED"),
            MatchInput(5, null),
        )
        simulate(listOf(SeasonInput("s1", 0L, 1000L)), matches).forEach {
            assertEquals(it.endScore, it.startScore + it.delta)
        }
        // 1100: +80=1180, -20=1160, -80=1080, 后两局 +0
        val r = simulate(listOf(SeasonInput("s1", 0L, 1000L)), matches).single()
        assertEquals(-20L, r.delta)
        assertEquals(1080L, r.endScore)
    }

    @Test
    fun nullBoundarySeasonDeltaZeroButPresent() {
        val seasons = listOf(
            SeasonInput("nullSeason", null, null),
            SeasonInput("real", 100L, 200L),
        )
        val result = simulate(seasons, listOf(MatchInput(150, "WIN")))
        assertEquals(2, result.size)
        // null 排最前：delta=0，仍输出；初分 1100
        assertEquals("nullSeason", result[0].seasonKey)
        assertEquals(1100L, result[0].startScore)
        assertEquals(0L, result[0].delta)
        assertEquals(1100L, result[0].endScore)
        // 第二赛季继承 locate(1100)=中坚3星 → 新星1星 → 500 起
        assertEquals(500L, result[1].startScore)
        assertEquals(80L, result[1].delta)
        assertEquals(580L, result[1].endScore)

        // 单独的 null 赛季也照常输出
        val single = simulate(listOf(SeasonInput("only", null, null)), emptyList())
        assertEquals(1, single.size)
        assertEquals(0L, single.single().delta)
    }

    @Test
    fun seasonsSortedByPlayStartRegardlessOfInputOrder() {
        val seasons = listOf(
            SeasonInput("late", 2000L, 3000L),
            SeasonInput("early", 0L, 1000L),
        )
        val result = simulate(seasons, listOf(MatchInput(500, "WIN")))
        assertEquals(listOf("early", "late"), result.map { it.seasonKey })
        assertEquals(1180L, result[0].endScore)
        // locate(1180)=中坚3星 → 新星1星 → 500
        assertEquals(500L, result[1].startScore)

        // 空赛季 → 空结果
        assertEquals(emptyList<SeasonRankResult>(), simulate(emptyList(), emptyList()))
    }
}
