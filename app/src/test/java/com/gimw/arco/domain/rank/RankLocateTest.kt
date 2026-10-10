package com.gimw.arco.domain.rank

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * locate() 单测（派单 T11b §6 / 数据文档 §3.2）：
 * 各档分界、负数钳制、官方交叉验证值 7360→传奇43星、传奇高星边界。
 */
class RankLocateTest {

    @Test
    fun tierBoundariesAllSpecifiedScores() {
        // 初程 / 新星
        assertEquals(Rank(0, 0), locate(0))
        assertEquals(Rank(0, 0), locate(99))
        assertEquals(Rank(0, 1), locate(100))
        assertEquals(Rank(0, 3), locate(399))
        assertEquals(Rank(1, 0), locate(400))
        assertEquals(Rank(1, 3), locate(799))
        // 中坚 / 菁英
        assertEquals(Rank(2, 0), locate(800))
        assertEquals(Rank(2, 4), locate(1299))
        assertEquals(Rank(3, 0), locate(1300))
        // 宗师 / 巨匠
        assertEquals(Rank(4, 5), locate(2399))
        assertEquals(Rank(5, 0), locate(2400))
        assertEquals(Rank(5, 5), locate(2999))
        assertEquals(Rank(6, 0), locate(3000))
    }

    @Test
    fun negativeScoreClampsToRookieZeroStar() {
        assertEquals(Rank(0, 0), locate(-1))
        assertEquals(Rank(0, 0), locate(-100000))
    }

    @Test
    fun legend7360Is43StarsOfficialCrossCheck() {
        // 官方接口对照关卡实测：传奇 / 7360 分 / 43 星（§3.2 / §5.1）
        assertEquals(Rank(6, 43), locate(7360))
    }

    @Test
    fun legendHighStarBoundaries() {
        // (102899-3000)/100 = 998
        assertEquals(Rank(6, 998), locate(102899))
        // (102900-3000)/100 = 999
        assertEquals(Rank(6, 999), locate(102900))
        // 原始 1000 星 → coerceAtMost 999
        assertEquals(Rank(6, 999), locate(103000))
    }

    @Test
    fun rankLowerBoundScores() {
        assertEquals(0L, scoreOfRankLowerBound(0, 0))
        assertEquals(1100L, scoreOfRankLowerBound(2, 3))
        assertEquals(3000L, scoreOfRankLowerBound(6, 0))
    }
}
