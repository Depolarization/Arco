package com.gimw.arco.ui.screens.records

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F8a 列宽余量断言（GIGI 纪律：定宽列装不装得下最坏内容、总预算容不容得下最窄屏，靠单测钉死、不靠肉眼）。
 * 表头与数据行共用 [RecordsColumnMetrics] 同一套常量 ⇒ 这里断言的是「列宽设计余量」本身。
 */
class RecordsColumnMetricsTest {

    private val m = RecordsColumnMetrics

    private companion object {
        /**
         * K/D/A 专用最小余量。2026-10-13 用户实测「三列拥挤」⇒ 列宽 22 → 28dp，同时把该列余量口径
         * 从 4dp 提到 8dp，钉死防回归「又改窄」。
         * 🔴 不改全局 MIN_MARGIN_DP(=4)：它被状态列/分数列断言共用，提到 8 会让那两条失败
         * （状态列最坏 42+8=50 > 48；分数列 45+8=53 > 50）。
         */
        const val KDA_MIN_MARGIN_DP = 8f
    }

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

    /** K/D/A 列：表头单个拉丁字母，数据最坏 2 位数字，取二者较宽；余量走本列专用 8dp 口径。 */
    @Test
    fun kdaColumnFitsHeaderAndWidestNumber() {
        val worst = maxOf(m.latinRun(1), m.digitRun(m.MAX_KDA_DIGITS))
        assertTrue(
            "K/D/A 列宽 ${m.kdaWidth.value}dp 需 ≥ 最坏内容 ${worst}dp + 余量 ${KDA_MIN_MARGIN_DP}dp",
            m.kdaWidth.value >= worst + KDA_MIN_MARGIN_DP,
        )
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

    /** 双侧 inset 归零 + 时间权重合理（防手滑改成负）。左/右色条均已删（2026-10-13）。 */
    @Test
    fun barMetricsAreSane() {
        assertTrue(m.leftInset.value == 0f)
        assertTrue(m.rightInset.value == 0f)
        assertTrue(m.timeColumnWeight > 0f)
    }

    /**
     * 行首/行尾必须正好落在规格 §8.0.2 的「页面水平边距 16dp」上：
     * 外层 Row 已有 padding(horizontal = ArcoSpacing.lg)=16dp ⇒ 内侧 edgeOuterPad /
     * edgeInnerPad / 双侧色条占位都必须归零，否则内容会从 16dp 再往里缩、与页面其它内容
     * 两缘不齐。（2026-10-13：左右边距相等，各 16dp。）
     */
    @Test
    fun edgeBarSitsOnPageHorizontalMargin() {
        assertTrue(m.edgeOuterPad.value == 0f)
        assertTrue(m.edgeInnerPad.value == 0f)
    }

    /**
     * 名次榜行固定宽（名次 + 胜负 + K/D/A 三列）在最窄屏仍给跨天时间列留出最小可见宽。
     * 2026-10-17 用户裁决：KDA 合并列/单值列取消 ⇒ 固定宽 = 32 + 48 + 34×3 = 182dp。
     */
    @Test
    fun rankRowFitsNarrowestScreen() {
        val fixedTotal = m.rankWidth.value + m.resultWidth.value + m.rankKdaWidth.value * 3f
        val budget = m.NARROWEST_SCREEN_DP - m.H_PADDING_TOTAL_DP - m.MIN_TIME_DP
        assertTrue(
            "名次榜固定列总宽 ${fixedTotal}dp 需 ≤ 最窄屏可用预算 ${budget}dp",
            fixedTotal <= budget,
        )
    }

    /**
     * 排行榜表头必须给「文字 + 纵向双三角」两行留出高度 ⇒ ≥ 44dp。
     * 2026-10-17 用户裁决：排序 flag 走纵向双三角（横向箭头在 320dp 屏必溢出）。
     */
    @Test
    fun rankHeaderFitsTwoLineFlag() {
        assertTrue(
            "排行榜表头高 ${m.rankHeaderHeight.value}dp 需 ≥ 44dp（文字行 + 双三角行）",
            m.rankHeaderHeight.value >= 44f,
        )
    }
}
