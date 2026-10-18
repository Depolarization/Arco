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
    fun firstSeasonStartsAt0AndNewbieProtectionAppliesImmediately() {
        // 🔴 2026-10-18 裁决后起点 = 初程 0 星 = 0 分（原 1100 已作废）。
        // 0 分已在 800 保护线之下 ⇒ 前 10 个 LOSE 全部不扣分；WIN 冲出保护线后才开始扣。
        val matches = buildList {
            (1..10).forEach { add(MatchInput(it.toLong(), "LOSE")) }   // 全在 <800，0 扣
            (11..20).forEach { add(MatchInput(it.toLong(), "WIN")) }   // 0 → 800
            add(MatchInput(21, "LOSE"))                                // 800 处仍扣 -20 → 780
            add(MatchInput(22, "LOSE"))                                // 780 <800 受保护 → 780
        }
        val result = simulate(listOf(SeasonInput("s1", 0L, 1000L)), matches).single()
        assertEquals(0L, result.startScore)
        // 10 LOSE 全免 = 0；10 WIN = +800；800 处 LOSE = -20；780 处 LOSE 免 = 0
        assertEquals(780L, result.delta)
        assertEquals(780L, result.endScore)
    }

    @Test
    fun twoSeasonInheritanceChain() {
        // 🔴 两个赛季都必须有对局，才能验继承链（零对局赛季不产出行，见 zeroMatchSeasonProducesNoRow...）
        // 链 A：s1 窗口 0..1000 内有 24 局 WIN（playAt=1..24）→ endScore = 0 + 24*80 = 1920
        //       playAt=1500 那局落在 s2（1001..2000），是本季唯一的对局，贡献 +80。
        val winsA = (1..24).map { MatchInput(it.toLong(), "WIN") } + MatchInput(1500, "WIN")
        val seasonsA = listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L))
        val resultA = simulate(seasonsA, winsA)
        assertEquals(2, resultA.size)
        assertEquals(1920L, resultA[0].endScore)
        // 起点 0 ⇒ 1920 落在宗师区间 [1800,2400)，(1920-1800)/100 = 1 → 宗师1星
        assertEquals(Rank(4, 1), locate(resultA[0].endScore))
        // 宗师1星 → 继承 中坚0星 → 下界 800
        assertEquals(800L, resultA[1].startScore)
        assertEquals(80L, resultA[1].delta)
        assertEquals(880L, resultA[1].endScore)

        // 链 B（§3.3 权威表）：s1 内 20 局 WIN → endScore = 1600（菁英3星）⇒ 下赛季 startScore=800
        val winsB = (1..20).map { MatchInput(it.toLong(), "WIN") } + MatchInput(1500, "WIN")
        val resultB = simulate(
            listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L)),
            winsB,
        )
        assertEquals(1600L, resultB[0].endScore)
        // 起点 0 ⇒ 1600 落在菁英区间 [1300,1800)，(1600-1300)/100 = 3 → 菁英3星
        assertEquals(Rank(3, 3), locate(1600L))
        // 菁英3星 → 继承 中坚0星 → 800
        assertEquals(800L, resultB[1].startScore)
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
        assertEquals(0L, result.startScore)   // 初程 0 星
        assertEquals(160L, result.delta)
        assertEquals(160L, result.endScore)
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
        // 0 起：WIN +80=80；LOSE 在 80<800 受保护 =0；UNFINISHED -80=0；后两局 +0 ⇒ delta=0
        val r = simulate(listOf(SeasonInput("s1", 0L, 1000L)), matches).single()
        assertEquals(0L, r.delta)
        assertEquals(0L, r.endScore)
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
        // 首个**参与**赛季 = 起点 初程 0 星（不被空赛季影响）
        assertEquals(0L, result.single().startScore)
        assertEquals(80L, result.single().delta)
        assertEquals(80L, result.single().endScore)

        // 只有 null 赛季且无对局 ⇒ 零行
        assertEquals(emptyList<SeasonRankResult>(), simulate(listOf(SeasonInput("only", null, null)), emptyList()))
    }

    /** 🔴 回归闸（2026-10-18 事故）：零对局赛季不得产出行，也不得推进继承链。 */
    @Test
    fun zeroMatchSeasonProducesNoRowAndDoesNotAdvanceChain() {
        val seasons = listOf(SeasonInput("s1", 0L, 1000L), SeasonInput("s2", 1001L, 2000L))

        // 只在 s2 打过 ⇒ 只有 s2 一行，且起点是 初程 0 星（"上赛季没玩就是没玩"）
        val newUser = simulate(seasons, listOf(MatchInput(1500, "WIN")))
        assertEquals(1, newUser.size)
        assertEquals("s2", newUser.single().seasonKey)
        assertEquals(0L, newUser.single().startScore)
        assertEquals(80L, newUser.single().endScore)

        // 老用户：只在 s1 打过，s2 刚开还没打 ⇒ 只保留 s1 一行，不得凭空产出 s2 的继承行
        val oldUser = simulate(seasons, listOf(MatchInput(500, "WIN")))
        assertEquals(1, oldUser.size)
        assertEquals("s1", oldUser.single().seasonKey)
        assertEquals(80L, oldUser.single().endScore)

        // 完全零对局 ⇒ 零行（否则会让「一场没打却有分」的条目被上报到天梯）
        assertEquals(emptyList<SeasonRankResult>(), simulate(seasons, emptyList()))
    }

    /**
     * 🔴 对局归属按 **whole**（准备期起 ~ 展示期止），不是游玩期（2026-10-18 裁决）。
     *
     * 线上实证：7.0 游玩期结束 09-21 19:59、7.1 游玩期开始 09-24 02:00，
     * 但中间并非「无主区间」—— 7.0 展示期 + 7.1 准备期都在 7.0 的 whole 里
     * （`7.0.wholeEnd == 7.1.wholeStart`，gap = 0）。按游玩期取数会把这段对局整批丢掉。
     */
    @Test
    fun matchInShowOrPrepPeriodBelongsToThatSeasonNotDropped() {
        val seasons = listOf(
            // 7.0：准备 0..99，游玩 100..1000，展示 1001..1200；whole = 0..1200
            SeasonInput("s1", 100L, 1000L, wholeStartSec = 0L, wholeEndSec = 1200L),
            // 7.1：准备 1200..1299，游玩 1300..2000；whole = 1200..2000（与 s1 无缝接续）
            SeasonInput("s2", 1300L, 2000L, wholeStartSec = 1200L, wholeEndSec = 2000L),
        )
        val matches = listOf(
            MatchInput(500, "WIN"),    // s1 游玩期
            MatchInput(1100, "WIN"),   // 🔴 s1 展示期（游玩期之外）—— 旧实现会丢弃
            MatchInput(1250, "WIN"),   // 🔴 s1 展示期尾 / 7.1 准备期不属于 s1，边界归 s1
            MatchInput(1500, "WIN"),   // s2 游玩期
        )
        val result = simulate(seasons, matches)

        // 两个赛季都必须出行（若 1100/1250 被丢，s1 仍有 500 那局，但分数会少）
        assertEquals(listOf("s1", "s2"), result.map { it.seasonKey })
        // s1：500/1100 落在 s1 的 whole(0..1200)，1250 落在 s2 的 whole(1200..2000)
        //     ⇒ s1 收 2 局 = 160
        assertEquals(160L, result[0].endScore)
        // s2：1250 + 1500 两局，起点 = inherit(locate(160)) = 0 ⇒ 160
        assertEquals(0L, result[1].startScore)
        assertEquals(160L, result[1].endScore)
    }

    /** whole 缺失时退化到 play 区间（老数据/未抓全时段仍可算，不静默变空）。 */
    @Test
    fun fallsBackToPlayWindowWhenWholeMissing() {
        val seasons = listOf(SeasonInput("s1", 100L, 200L))
        val result = simulate(
            seasons,
            listOf(MatchInput(150, "WIN"), MatchInput(50, "WIN")),  // 50 在窗口外
        ).single()
        assertEquals(80L, result.endScore)
    }

    /** 🔴 继承链只在**有对局的相邻赛季**之间传递，跨过零对局赛季仍取上一个真打过的赛季。 */
    @Test
    fun inheritanceSkipsOverEmptyMiddleSeason() {
        val seasons = listOf(
            SeasonInput("s1", 0L, 1000L),
            SeasonInput("s2", 1001L, 2000L),   // 空
            SeasonInput("s3", 2001L, 3000L),
        )
        // s1 打 20 个 WIN → 1600 → 菁英3星 → 继承 中坚0星 = 800
        val matches = (1..20).map { MatchInput(it.toLong(), "WIN") } + MatchInput(2500, "WIN")
        val result = simulate(seasons, matches)
        assertEquals(listOf("s1", "s3"), result.map { it.seasonKey })
        assertEquals(1600L, result[0].endScore)
        assertEquals(800L, result[1].startScore)
        assertEquals(880L, result[1].endScore)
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
        assertEquals(80L, result[0].endScore)

        // 两季都有对局时才输出两行，且顺序按 playStart 升序
        val both = simulate(seasons, listOf(MatchInput(500, "WIN"), MatchInput(2500, "WIN")))
        assertEquals(listOf("early", "late"), both.map { it.seasonKey })
        // locate(80)=初程0星 → 继承 初程0星 → 0
        assertEquals(0L, both[1].startScore)

        // 空赛季 → 空结果
        assertEquals(emptyList<SeasonRankResult>(), simulate(emptyList(), emptyList()))
    }
}
