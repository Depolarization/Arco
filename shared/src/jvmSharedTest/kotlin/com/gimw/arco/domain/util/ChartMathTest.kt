package com.gimw.arco.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ChartMath 单测（T9 §4.2 / 测试策略）：nice-number 刻度取整、Wilson 区间边界（n=0/1、全胜、全负、大样本）。
 */
class ChartMathTest {

    @Test
    fun niceTicksIntegerRanges() {
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 4.0), niceTicks(0.0, 4.0))
        assertEquals(listOf(0.0, 5.0, 10.0), niceTicks(0.0, 10.0))
        assertEquals(listOf(0.0, 2.0, 4.0, 6.0, 8.0), niceTicks(0.0, 7.0))
    }

    @Test
    fun niceTicksSubUnitStep() {
        assertEquals(listOf(0.0, 0.5, 1.0, 1.5), niceTicks(0.0, 1.5))
    }

    @Test
    fun niceTicksDegenerateRangeReturnsSingleValue() {
        assertEquals(listOf(3.0), niceTicks(3.0, 3.0))
    }

    @Test
    fun niceTicksSymmetricAroundNegativeMin() {
        assertEquals(listOf(-4.0, -2.0, 0.0, 2.0, 4.0), niceTicks(-3.0, 3.0))
    }

    @Test
    fun niceTicksNoFloatingTail() {
        listOf(niceTicks(0.0, 1.5), niceTicks(0.0, 0.3), niceTicks(0.1, 0.4)).forEach { ticks ->
            ticks.forEach { v ->
                assertEquals("tail: $v", v, java.math.BigDecimal.valueOf(v).stripTrailingZeros().toDouble(), 0.0)
                assertTrue("sci: $v", !v.toString().contains("E"))
            }
        }
    }

    @Test
    fun wilsonSingleWin() {
        val r = wilsonBounds(1, 0)
        assertNotNull(r)
        // n=1 全胜：Wilson 上界数学上恰为 1
        assertEquals(0.207, r!!.start, 1e-3)
        assertEquals(1.0, r.endInclusive, 1e-3)
    }

    @Test
    fun wilsonSingleLose() {
        val r = wilsonBounds(0, 1)
        assertNotNull(r)
        // n=1 全负：Wilson 下界数学上恰为 0（rule-of-three 的 0.008 是另一套口径）
        assertEquals(0.0, r!!.start, 1e-3)
        assertEquals(0.793, r.endInclusive, 1e-3)
    }

    @Test
    fun wilsonLargeSample() {
        val r = wilsonBounds(50, 50)
        assertNotNull(r)
        assertEquals(0.404, r!!.start, 1e-3)
        assertEquals(0.596, r.endInclusive, 1e-3)
    }

    @Test
    fun wilsonNoSampleIsNull() {
        assertNull(wilsonBounds(0, 0))
    }

    @Test
    fun wilsonAlwaysInsideUnit() {
        listOf(
            1 to 0, 0 to 1, 10 to 0, 0 to 10, 7 to 3, 50 to 50, 99 to 1, 1 to 99, 500 to 500,
        ).forEach { (w, l) ->
            val r = wilsonBounds(w, l)!!
            assertTrue("$w/$l lower=${r.start}", r.start >= 0.0)
            assertTrue("$w/$l upper=${r.endInclusive}", r.endInclusive <= 1.0)
            assertTrue("$w/$l order", r.start <= r.endInclusive)
        }
    }
}
