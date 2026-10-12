package com.gimw.arco.ui.screens.records

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F8a 列宽余量断言（GIGI 纪律：定宽列装不装得下最坏内容、总预算容不容得下最窄屏，靠单测钉死、不靠肉眼）。
 * 表头与数据行共用 [RecordsColumnMetrics] 同一套常量 ⇒ 这里断言的是「列宽设计余量」本身。
 */
class RecordsColumnMetricsTest {

    private val m = RecordsColumnMetrics

    private fun assertFits(name: String, width: androidx.compose.ui.unit.Dp, required: Float) {
        assertTrue(
            "$name 列宽 ${width.value}dp 需 ≥ 最坏内容 ${required}dp + 余量 ${m.MIN_MARGIN_DP}dp",
            width.value >= required + m.MIN_MARGIN_DP,
        )
    }

    /** 状态列：最坏内容 = 数据「未完成」3 个中文字（表头「状态」2 字）。 */
    @Test
    fun resultColumnFitsWidestCjkWithMargin() {
        assertFits("状态", m.resultWidth, m.cjkRun(m.RESULT_CJK_CHARS))
    }

    /** 分数列：表头「分数」2 字，数据最坏 5 位数字，取二者较宽。 */
    @Test
    fun scoreColumnFitsHeaderAndWidestNumber() {
        val worst = maxOf(m.cjkRun(m.SCORE_HEADER_CJK_CHARS), m.digitRun(m.MAX_SCORE_DIGITS))
        assertFits("分数", m.scoreWidth, worst)
    }

    /** K/D/A 列：表头单个拉丁字母，数据最坏 2 位数字，取二者较宽。 */
    @Test
    fun kdaColumnFitsHeaderAndWidestNumber() {
        val worst = maxOf(m.latinRun(1), m.digitRun(m.MAX_KDA_DIGITS))
        assertFits("K/D/A", m.kdaWidth, worst)
    }

    /** 总预算：固定占位（左右色条槽 + 定宽列）在最窄屏上仍给时间列留出最小可见宽。 */
    @Test
    fun fixedFootprintLeavesRoomForTimeColumnOnNarrowestScreen() {
        val fixedTotal = m.leftInset.value + m.rightInset.value +
            m.resultWidth.value + m.scoreWidth.value + m.kdaWidth.value * 3f
        val budget = m.NARROWEST_SCREEN_DP - m.H_PADDING_TOTAL_DP - m.MIN_TIME_DP
        assertTrue(
            "固定列总宽 ${fixedTotal}dp 需 ≤ 最窄屏可用预算 ${budget}dp",
            fixedTotal <= budget,
        )
    }

    /** 色条尺寸与时间权重合理性（防手滑改成 0/负）。左条已删 ⇒ leftInset 恒 0。 */
    @Test
    fun barMetricsAreSane() {
        assertTrue(m.barWidth.value > 0f)
        assertTrue(m.barHeight.value > 0f)
        assertTrue(m.leftInset.value == 0f)
        assertTrue(m.rightInset.value > 0f)
        assertTrue(m.timeColumnWeight > 0f)
    }

    /**
     * 右色条外缘必须正好落在规格 §8.0.2 的「页面水平边距 16dp」上：
     * 外层 Row 已有 padding(horizontal = ArcoSpacing.lg)=16dp ⇒ 内侧 edgeOuterPad 必须归零，
     * 否则右色条会从 16dp 再往里缩、与页面其它内容右缘不齐（右侧总缩进 16 + (8+6+0) = 30dp）。
     * （左侧条已删，行首直接是时间列，左缘同样落在 16dp 上。）
     */
    @Test
    fun edgeBarSitsOnPageHorizontalMargin() {
        assertTrue(m.edgeOuterPad.value == 0f)
    }
}
