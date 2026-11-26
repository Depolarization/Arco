package com.gimw.arco.domain.heat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [fillDailyGaps] 的回归测试。
 *
 * 钉住三件事：① 缺失日补 `null` 而不是补 0 / 插值；② 无法确定日历范围时**原样返回**；
 * ③ 输出升序且 x 标签与值严格一一对应（调用方直接逐项配对，错位会画错图）。
 */
class DailySeriesTest {

    @Test
    fun `fills missing days with null instead of zero`() {
        // 实测缺口：10-16 与 10-27 官方没采到
        val input = listOf(
            "2026-10-15" to 2860.0,
            "2026-10-17" to 2895.0,
            "2026-10-18" to 2902.0,
        )
        val out = fillDailyGaps(input)

        assertEquals(4, out.size)
        assertEquals(listOf("2026-10-15", "2026-10-16", "2026-10-17", "2026-10-18"), out.map { it.first })
        assertEquals(2860.0, out[0].second)
        // 🔴 关键：缺口是 null（断点），不是 0.0
        assertNull(out[1].second)
        assertEquals(2895.0, out[2].second)
    }

    @Test
    fun `keeps a gapless series unchanged`() {
        val input = listOf(
            "2026-10-15" to 2860.0,
            "2026-10-16" to 2870.0,
            "2026-10-17" to 2895.0,
        )
        val out = fillDailyGaps(input)

        assertEquals(3, out.size)
        assertEquals(input.map { it.first }, out.map { it.first })
        assertEquals(input.map { it.second }, out.map { it.second })
    }

    @Test
    fun `empty and single-point series pass through`() {
        assertTrue(fillDailyGaps(emptyList()).isEmpty())
        val one = listOf("2026-10-15" to 2860.0)
        assertEquals(one, fillDailyGaps(one))
    }

    @Test
    fun `unparsable day returns input untouched`() {
        // 任一日期解析不了 ⇒ 不补（宁可少补，也不产出半对不齐的序列）
        val input = listOf(
            "2026-10-15" to 2860.0,
            "not-a-date" to 2895.0,
        )
        assertEquals(input, fillDailyGaps(input))
    }

    @Test
    fun `over-long span returns input untouched`() {
        val input = listOf(
            "2020-01-01" to 1.0,
            "2026-10-15" to 2.0,
        )
        assertEquals(input, fillDailyGaps(input))
    }

    @Test
    fun `null value on an existing day stays null`() {
        // 官方当日给 `--` ⇒ 落库就是 null；补缺后仍是 null，不能因为「行存在」就填数
        val input = listOf(
            "2026-10-15" to 2860.0,
            "2026-10-16" to null,
            "2026-10-17" to 2895.0,
        )
        val out = fillDailyGaps(input)

        assertEquals(3, out.size)
        assertNull(out[1].second)
    }

    @Test
    fun `output is sorted by day even if input is not`() {
        val input = listOf(
            "2026-10-17" to 2895.0,
            "2026-10-15" to 2860.0,
        )
        val out = fillDailyGaps(input)

        assertEquals(listOf("2026-10-15", "2026-10-16", "2026-10-17"), out.map { it.first })
        assertEquals(2860.0, out[0].second)
        assertNull(out[1].second)
        assertEquals(2895.0, out[2].second)
    }

    @Test
    fun `crosses month boundary correctly`() {
        val input = listOf(
            "2026-10-30" to 2904.0,
            "2026-11-02" to 2747.0,
        )
        val out = fillDailyGaps(input)

        assertEquals(
            listOf("2026-10-30", "2026-10-31", "2026-11-01", "2026-11-02"),
            out.map { it.first },
        )
    }
}
