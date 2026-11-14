package com.gimw.arco.ui.screens.ladder

import com.gimw.arco.data.cloud.LadderRow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ladderSelfReportNeeded] 纯判定（2026-11-14 P0-1，用户批准「放宽限流」）。
 *
 * 天梯页自愈补报的判定规则：
 * - 本地分 > 云端分 ⇒ 报（自愈：刚打的新分当场上榜，不等下一次同步轮）；
 * - 榜上没有自己且本地有分（>0）⇒ 报（从未上报/被钳掉的行补上榜）；
 * - 本地分 ≤ 云端分 ⇒ **不报**（宁升不降：本地滞后的账号绝不因打开天梯页把榜分拉低）；
 * - uid 未就绪 / 本地分取不到 / 不可见 ⇒ 不报（Task 1-C「绝不猜值」纪律的双闸镜像）。
 */
class LadderSelfReportDecisionTest {

    private fun row(uid: String, score: Long) = LadderRow(
        gameUid = uid,
        score = score,
        updatedAtIso = null,
    )

    @Test
    fun `1 local ahead of cloud - report`() {
        val rows = listOf(row("other", 900), row("me", 800))
        assertTrue(ladderSelfReportNeeded(rows, "me", localEndScore = 1000, selfVisible = true))
    }

    @Test
    fun `2 local equals cloud - converged, no report`() {
        val rows = listOf(row("me", 1000))
        assertFalse(ladderSelfReportNeeded(rows, "me", localEndScore = 1000, selfVisible = true))
    }

    @Test
    fun `3 cloud ahead of local - never downgrade stale local must not pull the score down`() {
        val rows = listOf(row("me", 1200))
        assertFalse(ladderSelfReportNeeded(rows, "me", localEndScore = 1000, selfVisible = true))
    }

    @Test
    fun `4 self row missing and local score positive - report never reported or clamped away`() {
        val rows = listOf(row("other", 900))
        assertTrue(ladderSelfReportNeeded(rows, "me", localEndScore = 600, selfVisible = true))
    }

    @Test
    fun `5 self row missing and local score zero - no report zero-score row is meaningless`() {
        val rows = listOf(row("other", 900))
        assertFalse(ladderSelfReportNeeded(rows, "me", localEndScore = 0, selfVisible = true))
    }

    @Test
    fun `6 uid not ready - no report Task 1C discipline`() {
        val rows = listOf(row("me", 800))
        assertFalse(ladderSelfReportNeeded(rows, null, localEndScore = 1000, selfVisible = true))
    }

    @Test
    fun `7 local score unavailable - no report never guess a value`() {
        val rows = listOf(row("me", 800))
        assertFalse(ladderSelfReportNeeded(rows, "me", localEndScore = null, selfVisible = true))
    }

    @Test
    fun `8 invisible backup or ladder switch off - no report`() {
        val rows = listOf(row("me", 800))
        assertFalse(ladderSelfReportNeeded(rows, "me", localEndScore = 1000, selfVisible = false))
    }

    @Test
    fun `9 empty board with positive local score - report`() {
        assertTrue(ladderSelfReportNeeded(emptyList(), "me", localEndScore = 600, selfVisible = true))
    }
}
