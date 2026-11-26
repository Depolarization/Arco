package com.gimw.arco.domain.heat

import com.gimw.arco.domain.model.TimeWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * [buildHeatView] / [heatSummaryOf] / [tierOf] 的回归测试。
 *
 * 钉住四类事：① 五档阈值的边界（含「恰好 2% / 10%」的闭区间语义）；
 * ② 窗口裁剪与「全部」特例；③ 留白下标（决定要不要画起点虚线）；④ 空/单点/除零的降级。
 */
class HeatSummaryTest {

    private fun window(from: String, to: String) = TimeWindow(LocalDate.parse(from), LocalDate.parse(to), 0)

    /** 实测的真实采样（17 条，缺 10-16 / 10-27）。 */
    private val realSamples = listOf(
        "2026-10-15" to 2860.0, "2026-10-17" to 2895.0, "2026-10-18" to 2902.0,
        "2026-10-19" to 2887.0, "2026-10-20" to 2901.0, "2026-10-21" to 2909.0,
        "2026-10-22" to 2902.0, "2026-10-23" to 2919.0, "2026-10-24" to 2939.0,
        "2026-10-25" to 2962.0, "2026-10-26" to 2950.0, "2026-10-28" to 2919.0,
        "2026-10-29" to 2915.0, "2026-10-30" to 2904.0, "2026-10-31" to 2774.0,
        "2026-11-01" to 2751.0, "2026-11-02" to 2747.0,
    )

    // ── 档位阈值 ───────────────────────────────────────────────

    @Test
    fun `tier boundaries treat 2 and 10 percent as inclusive`() {
        assertEquals(HeatTrendTier.STRONG_UP, tierOf(10.0))
        assertEquals(HeatTrendTier.STRONG_UP, tierOf(10.1))
        assertEquals(HeatTrendTier.MILD_UP, tierOf(9.9))
        assertEquals(HeatTrendTier.MILD_UP, tierOf(2.0))
        assertEquals(HeatTrendTier.FLAT, tierOf(1.9))
        assertEquals(HeatTrendTier.FLAT, tierOf(0.0))
        assertEquals(HeatTrendTier.FLAT, tierOf(-1.9))
        assertEquals(HeatTrendTier.MILD_DOWN, tierOf(-2.0))
        assertEquals(HeatTrendTier.MILD_DOWN, tierOf(-9.9))
        assertEquals(HeatTrendTier.STRONG_DOWN, tierOf(-10.0))
        assertEquals(HeatTrendTier.STRONG_DOWN, tierOf(-21.5))
    }

    @Test
    fun `current real data falls into mild down`() {
        // 真实数据 2860 → 2747 = -4.0%，应落「小幅下跌」，与观感一致
        val view = buildHeatView(realSamples, window("2026-10-01", "2026-11-03"), allPreset = false)
        val s = view.summary as HeatSummary.Trend
        assertEquals(HeatTrendTier.MILD_DOWN, s.tier)
        assertEquals(2860, s.first)
        assertEquals(2747, s.last)
        assertEquals(-4.0, s.changePct, 0.05)
        assertEquals(17, s.validPoints)
    }

    // ── 窗口裁剪 ───────────────────────────────────────────────

    @Test
    fun `window clips both ends inclusively`() {
        val view = buildHeatView(realSamples, window("2026-10-28", "2026-11-02"), allPreset = false)
        val s = view.summary as HeatSummary.Trend
        assertEquals(2919, s.first)   // 10-28
        assertEquals(2747, s.last)    // 11-02
        assertEquals(6, s.validPoints) // 10-28,29,30,31,11-01,11-02
    }

    @Test
    fun `window covering a single day yields SingleDay`() {
        val view = buildHeatView(realSamples, window("2026-11-02", "2026-11-02"), allPreset = false)
        val s = view.summary as HeatSummary.SingleDay
        assertEquals("2026-11-02", s.day)
        assertEquals(2747, s.value)
    }

    @Test
    fun `window with no sampled day yields Empty`() {
        // 今天（11-03）还没有采样
        val view = buildHeatView(realSamples, window("2026-11-03", "2026-11-03"), allPreset = false)
        assertEquals(HeatSummary.Empty, view.summary)
        assertNull(view.dataStartIndex)
        assertFalse(view.hasLeadingGap)
    }

    // ── 「全部」特例 ────────────────────────────────────────────

    @Test
    fun `all preset ignores the window and uses the full record`() {
        // 用户最早一局 10-01，热度从 10-15 才有 —— 若跟窗口走会白掉 14 天
        val withWindow = buildHeatView(realSamples, window("2026-10-01", "2026-11-03"), allPreset = false)
        val allPreset = buildHeatView(realSamples, window("2026-10-01", "2026-11-03"), allPreset = true)

        // 跟窗口：左侧有留白（10-01 ~ 10-14 共 14 个空格）
        assertTrue(withWindow.hasLeadingGap)
        assertEquals(14, withWindow.dataStartIndex)

        // 全部档：从数据首日起，无留白
        assertFalse(allPreset.hasLeadingGap)
        assertEquals(0, allPreset.dataStartIndex)
        assertEquals("2026-10-15", allPreset.points.first().first)
        assertEquals("2026-11-02", allPreset.points.last().first)
    }

    // ── 留白标记 ───────────────────────────────────────────────

    @Test
    fun `leading gap index counts empty days before the first sample`() {
        // 本赛季 7.1：09-23 ~ 11-04，数据从 10-15 开始 ⇒ 前面 22 天空白
        val view = buildHeatView(realSamples, window("2026-09-23", "2026-11-04"), allPreset = false)
        assertTrue(view.hasLeadingGap)
        assertEquals(22, view.dataStartIndex)
        assertEquals("2026-09-23", view.points.first().first)
    }

    @Test
    fun `no gap when window starts on a sampled day`() {
        val view = buildHeatView(realSamples, window("2026-10-15", "2026-11-02"), allPreset = false)
        assertFalse(view.hasLeadingGap)
        assertEquals(0, view.dataStartIndex)
    }

    @Test
    fun `recordedFrom is the earliest sampled day`() {
        val view = buildHeatView(realSamples, window("2026-10-01", "2026-11-03"), allPreset = false)
        assertEquals("2026-10-15", view.recordedFrom)
    }

    // ── 降级 ───────────────────────────────────────────────────

    @Test
    fun `unchanged series reports flat with zero percent`() {
        val flat = listOf("2026-10-28" to 2747.0, "2026-10-29" to 2747.0)
        val s = heatSummaryOf(flat) as HeatSummary.Trend
        assertEquals(HeatTrendTier.FLAT, s.tier)
        assertEquals(0.0, s.changePct, 0.0001)
    }

    @Test
    fun `zero first value degrades to Incomplete instead of infinity`() {
        val s = heatSummaryOf(listOf("2026-10-28" to 0.0, "2026-10-29" to 100.0))
        assertEquals(HeatSummary.Incomplete, s)
    }

    @Test
    fun `null values inside the window do not break the comparison`() {
        // 中间缺口（null）不影响首末取值
        val withHole = listOf("2026-10-28" to 2900.0, "2026-10-29" to null, "2026-10-30" to 2700.0)
        val s = heatSummaryOf(withHole) as HeatSummary.Trend
        assertEquals(2900, s.first)
        assertEquals(2700, s.last)
        assertEquals(2, s.validPoints)
    }

    @Test
    fun `empty input yields Empty`() {
        assertEquals(HeatSummary.Empty, heatSummaryOf(emptyList()))
    }
}
