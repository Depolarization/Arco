package com.gimw.arco.domain.rank

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * longestWinStreak() 单测（派单 T11b §6 / 数据文档 §6.4）：
 * 纯胜、被 FINISHED/UNFINISHED/LOSE/未知中断、空表 0；按 playAt 升序。
 */
class RankStreakTest {

    @Test
    fun pureWins() {
        val matches = (1..5).map { MatchInput(it.toLong(), "WIN") }
        assertEquals(5, longestWinStreak(matches))
    }

    @Test
    fun interruptedByFinished() {
        val matches = listOf(
            MatchInput(1, "WIN"),
            MatchInput(2, "FINISHED"),
            MatchInput(3, "WIN"),
            MatchInput(4, "WIN"),
        )
        assertEquals(2, longestWinStreak(matches))
    }

    @Test
    fun interruptedByUnfinished() {
        val matches = listOf(
            MatchInput(1, "WIN"),
            MatchInput(2, "WIN"),
            MatchInput(3, "UNFINISHED"),
            MatchInput(4, "WIN"),
        )
        assertEquals(2, longestWinStreak(matches))
    }

    @Test
    fun interruptedByLose() {
        val matches = listOf(
            MatchInput(1, "LOSE"),
            MatchInput(2, "WIN"),
            MatchInput(3, "LOSE"),
        )
        assertEquals(1, longestWinStreak(matches))
    }

    @Test
    fun unknownAndNullInterrupt() {
        val matches = listOf(
            MatchInput(1, "WIN"),
            MatchInput(2, "UNKNOWN"),
            MatchInput(3, "WIN"),
            MatchInput(4, null),
        )
        assertEquals(1, longestWinStreak(matches))
    }

    @Test
    fun emptyListReturnsZero() {
        assertEquals(0, longestWinStreak(emptyList()))
    }

    @Test
    fun unorderedInputOrderedByPlayAt() {
        val matches = listOf(
            MatchInput(30, "WIN"),
            MatchInput(10, "WIN"),
            MatchInput(20, "LOSE"),
        )
        // 按 playAt：WIN(10)、LOSE(20)、WIN(30) ⇒ 最长 1
        assertEquals(1, longestWinStreak(matches))
    }
}
