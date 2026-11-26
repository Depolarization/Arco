package com.gimw.arco.domain.heat

import com.gimw.arco.domain.model.TimeWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * [rateSummaryOf] / [rateTierOf] / [buildSeriesWindow] 的回归测试。
 *
 * 重点钉住两件事：① 变化率必须是**百分点差**而不是相对百分比；
 * ② 阈值边界（±0.5pp 持平、±3pp 显著）与真实数据（68.0 → 67.9）的落档。
 */
class RateSummaryTest {

    private fun window(from: String, to: String) = TimeWindow(LocalDate.parse(from), LocalDate.parse(to), 0)

    /** 实测真实数据：17 条里 68.0 出现 14 次、67.9 出现 3 次。 */
    private val realRates = listOf(
        "2026-10-15" to 68.0, "2026-10-17" to 68.0, "2026-10-18" to 68.0,
        "2026-10-19" to 68.0, "2026-10-20" to 68.0, "2026-10-21" to 68.0,
        "2026-10-22" to 68.0, "2026-10-23" to 68.0, "2026-10-24" to 68.0,
        "2026-10-25" to 68.0, "2026-10-26" to 68.0, "2026-10-28" to 68.0,
        "2026-10-29" to 68.0, "2026-10-30" to 68.0, "2026-10-31" to 67.9,
        "2026-11-01" to 67.9, "2026-11-02" to 67.9,
    )

    // ── 口径：百分点差，不是相对百分比 ───────────────────────────

    @Test
    fun `change is measured in percentage points not relative percent`() {
        val s = rateSummaryOf(listOf("2026-10-15" to 68.0, "2026-11-02" to 67.9)) as RateSummary.Trend
        // 绝对差 = -0.1pp；若误用相对百分比会是 -0.147%
        assertEquals(-0.1, s.changePp, 1e-9)
        assertEquals(68.0, s.first, 1e-9)
        assertEquals(67.9, s.last, 1e-9)
    }

    @Test
    fun `real data falls into flat`() {
        val s = rateSummaryOf(realRates) as RateSummary.Trend
        assertEquals(HeatTrendTier.FLAT, s.tier)
        assertEquals(17, s.validPoints)
        assertEquals(-0.1, s.changePp, 0.05)
    }

    // ── 档位边界 ───────────────────────────────────────────────

    @Test
    fun `tier boundaries treat 0_5 and 3 pp as inclusive`() {
        assertEquals(HeatTrendTier.STRONG_UP, rateTierOf(3.0))
        assertEquals(HeatTrendTier.STRONG_UP, rateTierOf(4.2))
        assertEquals(HeatTrendTier.MILD_UP, rateTierOf(2.9))
        assertEquals(HeatTrendTier.MILD_UP, rateTierOf(0.6))
        assertEquals(HeatTrendTier.FLAT, rateTierOf(0.5))
        assertEquals(HeatTrendTier.FLAT, rateTierOf(0.0))
        assertEquals(HeatTrendTier.FLAT, rateTierOf(-0.5))
        assertEquals(HeatTrendTier.MILD_DOWN, rateTierOf(-0.6))
        assertEquals(HeatTrendTier.MILD_DOWN, rateTierOf(-2.9))
        assertEquals(HeatTrendTier.STRONG_DOWN, rateTierOf(-3.0))
        assertEquals(HeatTrendTier.STRONG_DOWN, rateTierOf(-5.2))
    }

    @Test
    fun `floating point residue still lands in flat`() {
        // 67.9 - 68.0 在 IEEE754 下是 -0.09999999999999432，必须仍判持平
        val pp = 67.9 - 68.0
        assertTrue(pp < 0)
        assertEquals(HeatTrendTier.FLAT, rateTierOf(pp))
    }

    // ── 降级 ───────────────────────────────────────────────────

    @Test
    fun `empty and single point degrade`() {
        assertEquals(RateSummary.Empty, rateSummaryOf(emptyList()))
        val one = rateSummaryOf(listOf("2026-11-02" to 67.9)) as RateSummary.SingleDay
        assertEquals("2026-11-02", one.day)
        assertEquals(67.9, one.value, 1e-9)
    }

    @Test
    fun `null values are skipped`() {
        val s = rateSummaryOf(
            listOf("2026-10-30" to 68.0, "2026-10-31" to null, "2026-11-02" to 67.0),
        ) as RateSummary.Trend
        assertEquals(2, s.validPoints)
        assertEquals(-1.0, s.changePp, 1e-9)
    }

    // ── 窗口构建（与热度共用）─────────────────────────────────────

    @Test
    fun `series window keeps leading gap when window starts before data`() {
        // 本赛季 09-23 ~ 11-04，数据从 10-15 起 ⇒ 前 22 天留白
        val w = buildSeriesWindow(realRates, window("2026-09-23", "2026-11-04"), allPreset = false)
        assertTrue(w.hasLeadingGap)
        assertEquals(22, w.dataStartIndex)
        assertEquals("2026-09-23", w.points.first().first)
    }

    @Test
    fun `all preset uses full record without gap`() {
        val w = buildSeriesWindow(realRates, window("2026-10-01", "2026-11-03"), allPreset = true)
        assertFalse(w.hasLeadingGap)
        assertEquals(0, w.dataStartIndex)
        assertEquals("2026-10-15", w.points.first().first)
        assertEquals("2026-11-02", w.points.last().first)
    }
}
