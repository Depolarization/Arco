package com.gimw.arco.domain.rank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * inherit() 单测（派单 T11b §6 / 数据文档 §3.3）：
 * 穷举表 33 条逐行断言、传奇任意星、巨匠全星、继承初分 ≤1100 且为下界值。
 */
class RankInheritTest {

    @Test
    fun exhaustiveTableAll33Rows() {
        assertEquals("表必须为 33 条", 33, RankInherit.INHERIT_TABLE.size)
        // 逐行断言：33 条全覆盖（含巨匠展开 6 条、传奇 3 条压缩行代表键）
        for ((from, to) in RankInherit.INHERIT_TABLE) {
            assertEquals("inherit($from)", to, inherit(from))
        }
    }

    @Test
    fun legendAnyStarMapsToBackbone3() {
        // 传奇 0–49 / 50–99 / 100–999 三行同果；区间内外代表值都断言
        listOf(0, 7, 49, 50, 73, 99, 100, 250, 500, 999).forEach { star ->
            assertEquals("传奇 $star 星", Rank(2, 3), inherit(Rank(6, star)))
        }
    }

    @Test
    fun masterAllStarsMapToBackbone2() {
        // 巨匠 0–5 星 → 中坚 2 星（官方压缩行，逐星断言）
        for (star in 0..5) {
            assertEquals("巨匠 $star 星", Rank(2, 2), inherit(Rank(5, star)))
        }
    }

    @Test
    fun inheritedStartScoreBoundedAndLowerBoundValues() {
        val validLowerBounds = (0..11).map { it * 100L }.toSet()
        // inheritedStartScore(locate(任意分))：结果为下界值，且上限 1100
        val sampleScores = (0..103000 step 37).toList() +
            listOf(0, 399, 400, 799, 800, 1299, 1300, 2399, 2400, 2999, 3000, 7360, 102900, 103000)
        for (score in sampleScores) {
            val start = inheritedStartScore(locate(score.toLong()))
            assertTrue("score=$score start=$start 必须是区间下界", start in validLowerBounds)
            assertTrue("score=$score start=$start 不得超过继承上限 1100", start <= 1100L)
        }
        // 继承上限本身
        assertEquals(1100L, inheritedStartScore(Rank(6, 43)))
        assertEquals(1100L, inheritedStartScore(Rank(6, 999)))
    }
}
