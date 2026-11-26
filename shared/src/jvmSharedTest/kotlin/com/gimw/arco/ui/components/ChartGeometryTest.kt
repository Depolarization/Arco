package com.gimw.arco.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R4 图表几何契约（.agent_work/R4-CHART-GEOMETRY.md §3.3）防回归：
 * 桶中心锚点等距 + 首末半槽、X 标签抽样均匀性与首末必显、顶/底预留常量下限。
 * 纯 JVM，不碰 Compose 渲染。
 */
class ChartGeometryTest {

    private fun assertClose(expected: Float, actual: Float, msg: String? = null) {
        assertEquals(msg, expected.toDouble(), actual.toDouble(), 1e-3)
    }

    @Test
    fun `xBucketCenter 相邻间距等距于槽宽`() {
        for (n in listOf(7, 30)) {
            val plotL = 100f
            val plotW = 800f
            val xs = (0 until n).map { xBucketCenter(plotL, plotW, it, n) }
            for (i in 1 until n) {
                assertClose(plotW / n, xs[i] - xs[i - 1], "n=$n gap#$i")
            }
        }
    }

    @Test
    fun `xBucketCenter 首末锚点距绘图区边缘半槽`() {
        for (n in listOf(7, 30)) {
            val plotL = 100f
            val plotW = 800f
            val halfSlot = plotW / (2f * n)
            assertClose(halfSlot, xBucketCenter(plotL, plotW, 0, n) - plotL, "n=$n first")
            assertClose(plotL + plotW, xBucketCenter(plotL, plotW, n - 1, n) + halfSlot, "n=$n last+halfSlot")
        }
    }

    @Test
    fun `xBucketCenter 单点退化为中心`() {
        assertClose(500f, xBucketCenter(100f, 800f, 0, 1))
    }

    @Test
    fun `sampleLabelIndices 放得下时全显`() {
        assertEquals((0..6).toList(), sampleLabelIndices(7, 30))
        assertEquals((0 until 30).toList(), sampleLabelIndices(30, 30))
    }

    @Test
    fun `sampleLabelIndices 30 点抽样首末必显且间隙均匀`() {
        val idx = sampleLabelIndices(30, 16)
        assertEquals(0, idx.first())
        assertEquals(29, idx.last())
        // 等分取整：相邻差只允许 ⌊均距⌋/⌈均距⌉ 两档（均距 29/14≈2.07 ⇒ 差 ∈ {2,3}）
        val meanGap = (idx.last() - idx.first()) / (idx.size - 1).toDouble()
        val lo = Math.floor(meanGap).toInt()
        val hi = Math.ceil(meanGap).toInt()
        for (i in 1 until idx.size) {
            val gap = idx[i] - idx[i - 1]
            assertTrue("gap=$gap 不在 [$lo,$hi]", gap in lo..hi)
        }
        // 全显档（n=30 / maxLabels≥30）：相邻差 ∈ {1,2}
        val full = sampleLabelIndices(30, 30)
        for (i in 1 until full.size) assertTrue(full[i] - full[i - 1] in 1..2)
    }

    @Test
    fun `R2 预留常量不低于几何下限`() {
        assertTrue(labelReserveDp.value >= 32f)
        assertTrue(plotTopReserveDp.value >= 10f)
    }

    @Test
    fun `ChartFrame yOf 域端点落到绘图区边界`() {
        val frame = ChartFrame(plotL = 100f, plotR = 900f, plotT = 10f, plotB = 100f, lo = 0.0, hi = 50.0)
        assertClose(100f, frame.yOf(0.0), "yOf(lo)=plotB")
        assertClose(10f, frame.yOf(50.0), "yOf(hi)=plotT")
        assertClose(55f, frame.yOf(25.0), "yOf(mid)")
    }

    // 🔴 2026-11-18 场次图「0.500000」事故防回归：Java %g 保留 6 位有效数字的尾零。
    @Test
    fun `fmtTick 整数走零位 分数剥尾零`() {
        assertEquals("0", fmtTick(0.0))
        assertEquals("1", fmtTick(1.0))
        assertEquals("40", fmtTick(40.0))
        assertEquals("0.5", fmtTick(0.5))
        assertEquals("-0.5", fmtTick(-0.5))
        assertEquals("0.25", fmtTick(0.25))
        assertEquals("12.5", fmtTick(12.5))
        assertEquals("123.4", fmtTick(123.4))
    }

    @Test
    fun `fmtTick 无小数点与科学计数法形态不被剥尾零`() {
        // "123450" 无小数点：trimEnd('0') 不得误伤成 "12345"
        assertEquals("123450", fmtTick(123450.4))
        // 科学计数法形态原样保留
        assertEquals("1.23457e+07", fmtTick(12345678.9))
    }
}
