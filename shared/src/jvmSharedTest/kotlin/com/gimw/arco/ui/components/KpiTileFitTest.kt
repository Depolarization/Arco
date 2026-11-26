package com.gimw.arco.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * F8c 数值不截断（2026-10-26）：KPI 数值放不下时按宽度比例缩字号。
 * 纯函数单测钉死三件事：放得下就原样、放不下按比例且留 2% 安全余量、再窄也不低于 12sp。
 */
class KpiTileFitTest {

    private companion object {
        const val EPS = 0.0001f
    }

    @Test
    fun valueThatFits_keepsBaseFontSize() {
        assertEquals(28f, fittedKpiFontSizeSp(28f, measuredWidthPx = 120, availableWidthPx = 120), EPS)
        assertEquals(28f, fittedKpiFontSizeSp(28f, measuredWidthPx = 80, availableWidthPx = 120), EPS)
    }

    @Test
    fun overflow_shrinksProportionally_withSafetyMargin() {
        // 200px 内容塞进 100px ⇒ 28 × (100/200) × 0.98 = 13.72sp
        assertEquals(13.72f, fittedKpiFontSizeSp(28f, measuredWidthPx = 200, availableWidthPx = 100), EPS)
    }

    @Test
    fun extremeOverflow_neverGoesBelowMinimum() {
        assertEquals(12f, fittedKpiFontSizeSp(28f, measuredWidthPx = 400, availableWidthPx = 50), EPS)
    }

    @Test
    fun degenerateInputs_returnBaseInsteadOfNaN() {
        assertEquals(0f, fittedKpiFontSizeSp(0f, measuredWidthPx = 100, availableWidthPx = 50), EPS)
        assertEquals(28f, fittedKpiFontSizeSp(28f, measuredWidthPx = 100, availableWidthPx = 0), EPS)
    }
}
