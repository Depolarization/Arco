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
        // 🔴 两个赛季都必须有对局，才能验继承链（零对局赛季不产出行，见 zeroMatchSeasonProducesNoRow...）
        // 链 A：上赛季 24 个 WIN → endScore=3020（传奇0星）⇒ 下赛季 startScore=1100
        val winsA = (1..24).map { MatchInput(it.toLong(), "WIN") } + MatchInput(1500, "WIN")
        val seasonsA = listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L))
        val resultA = simulate(seasonsA, winsA)
        assertEquals(3020L, resultA[0].endScore)
        assertEquals(Rank(6, 0), locate(resultA[0].endScore))
        // 传奇任意星 → 中坚3星 → 1100
        assertEquals(1100L, resultA[1].startScore)
        assertEquals(80L, resultA[1].delta)
        assertEquals(1180L, resultA[1].endScore)

        // 链 B（§3.3 权威表）：上赛季 20 个 WIN → endScore=2700（巨匠3星）⇒ 下赛季 startScore=1000
        val winsB = (1..20).map { MatchInput(it.toLong(), "WIN") } + MatchInput(1500, "WIN")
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
    fun nullBoundarySeasonSkipped() {
        // 🔴 2026-10-18 改语义：两端点缺失的赛季**不产出行、也不推进继承链**
        //（旧行为是产出 delta=0 的一行并让下季继承它的 1100 → 下季被拉到 500，已作废）
        val seasons = listOf(
            SeasonInput("nullSeason", null, null),
            SeasonInput("real", 100L, 200L),
        )
        val result = simulate(seasons, listOf(MatchInput(150, "WIN")))
        assertEquals(1, result.size)
        assertEquals("real", result.single().seasonKey)
        // 首个**参与**赛季 = 目标赛季起点 1100（不再被空赛季拉低）
        assertEquals(1100L, result.single().startScore)
        assertEquals(80L, result.single().delta)
        assertEquals(1180L, result.single().endScore)

        // 只有 null 赛季且无对局 ⇒ 零行
        assertEquals(emptyList<SeasonRankResult>(), simulate(listOf(SeasonInput("only", null, null)), emptyList()))
    }

    /** 🔴 回归闸（2026-10-18 事故）：零对局赛季不得产出行，也不得推进继承链。 */
    @Test
    fun zeroMatchSeasonProducesNoRowAndDoesNotAdvanceChain() {
        val seasons = listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L))

        // 只在 s2 打过 ⇒ 只有 s2 一行，且起点是 1100（不是被 s1 的空行拉到 500）
        val newUser = simulate(seasons, listOf(MatchInput(1500, "WIN")))
        assertEquals(1, newUser.size)
        assertEquals("s2", newUser.single().seasonKey)
        assertEquals(1100L, newUser.single().startScore)
        assertEquals(1180L, newUser.single().endScore)

        // 老用户：只在 s1 打过，s2 刚开还没打 ⇒ 只保留 s1 一行，不得凭空产出 s2 的继承行
        val oldUser = simulate(seasons, listOf(MatchInput(500, "WIN")))
        assertEquals(1, oldUser.size)
        assertEquals("s1", oldUser.single().seasonKey)
        assertEquals(1180L, oldUser.single().endScore)

        // 完全零对局 ⇒ 零行（否则会让「一场没打却有 1100 分」的条目被上报到天梯）
        assertEquals(emptyList<SeasonRankResult>(), simulate(seasons, emptyList()))
    }

    /** 🔴 继承链只在**有对局的相邻赛季**之间传递，跨过零对局赛季仍取上一个真打过的赛季。 */
    @Test
    fun inheritanceSkipsOverEmptyMiddleSeason() {
        val seasons = listOf(
            SeasonInput("s1", 0L, 1000L),
            SeasonInput("s2", 1001L, 2000L),   // 空
            SeasonInput("s3", 2001L, 3000L),
        )
        // s1 打 20 个 WIN → 2700 → 巨匠3星 → 继承 1000
        val matches = (1..20).map { MatchInput(it.toLong(), "WIN") } + MatchInput(2500, "WIN")
        val result = simulate(seasons, matches)
        assertEquals(listOf("s1", "s3"), result.map { it.seasonKey })
        assertEquals(2700L, result[0].endScore)
        assertEquals(1000L, result[1].startScore)
        assertEquals(1080L, result[1].endScore)
    }

    @Test
    fun seasonsSortedByPlayStartRegardlessOfInputOrder() {
        val seasons = listOf(
            SeasonInput("late", 2000L, 3000L),
            SeasonInput("early", 0L, 1000L),
        )
        val result = simulate(seasons, listOf(MatchInput(500, "WIN")))
        // 「late」零对局 ⇒ 只剩 early 一行
        assertEquals(listOf("early"), result.map { it.seasonKey })
        assertEquals(1180L, result[0].endScore)

        // 两季都有对局时才输出两行，且顺序按 playStart 升序
        val both = simulate(seasons, listOf(MatchInput(500, "WIN"), MatchInput(2500, "WIN")))
        assertEquals(listOf("early", "late"), both.map { it.seasonKey })
        // locate(1180)=中坚3星 → 新星1星 → 500
        assertEquals(500L, both[1].startScore)

        // 空赛季 → 空结果
        assertEquals(emptyList<SeasonRankResult>(), simulate(emptyList(), emptyList()))
    }
}
