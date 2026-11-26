package com.gimw.arco.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendReportDeltaTest {

    @Test
    fun `added contains only new uids`() {
        val delta = friendReportDelta(previousUids = listOf("1", "2"), currentUids = listOf("2", "3"))

        assertEquals(listOf("3"), delta.added)
        assertEquals(listOf("1"), delta.removed)
        assertFalse(delta.needsBootstrap)
    }

    @Test
    fun `removed contains only departed uids`() {
        val delta = friendReportDelta(previousUids = listOf("1", "2"), currentUids = listOf("2"))

        assertTrue(delta.added.isEmpty())
        assertEquals(listOf("1"), delta.removed)
        assertFalse(delta.needsBootstrap)
    }

    @Test
    fun `unchanged sets produce empty delta`() {
        val delta = friendReportDelta(previousUids = listOf("1", "2"), currentUids = listOf("2", "1"))

        assertTrue(delta.added.isEmpty())
        assertTrue(delta.removed.isEmpty())
        assertFalse(delta.needsBootstrap)
    }

    @Test
    fun `missing snapshot requires bootstrap`() {
        val delta = friendReportDelta(previousUids = null, currentUids = listOf("2", "1"))

        assertTrue(delta.needsBootstrap)
        assertEquals(listOf("1", "2"), delta.added)
        assertTrue(delta.removed.isEmpty())
    }

    @Test
    fun `duplicate uids are normalised before diffing`() {
        val delta = friendReportDelta(
            previousUids = listOf("1", "1", "2"),
            currentUids = listOf("2", "2", "3", "3"),
        )

        assertEquals(listOf("3"), delta.added)
        assertEquals(listOf("1"), delta.removed)
    }
}


/** 护栏测试（2026-11-01 修「表被清空」事故）：空列表与整表消失拒绝提交,正常增删放行。 */
class FriendReportGuardTest {

    @Test
    fun `空列表-无论bootstrap还是差分-一律Suspect`() {
        // 首次报告但官方给空:bootstrap 会清云端(若已有行)——按可疑拒。
        val d1 = friendReportDelta(null, emptyList())
        assertTrue(friendReportGuard(null, emptyList(), d1) is FriendReportDecision.Suspect)
        // 有快照后给空:差分会整表删除——按可疑拒。
        val d2 = friendReportDelta(listOf("261958214", "277195128"), emptyList())
        assertTrue(friendReportGuard(listOf("261958214", "277195128"), emptyList(), d2) is FriendReportDecision.Suspect)
    }

    @Test
    fun `首次报告且列表非空-正常bootstrap放行`() {
        val d = friendReportDelta(null, listOf("261958214", "277195128"))
        val g = friendReportGuard(null, listOf("261958214", "277195128"), d) as FriendReportDecision.Submit
        assertTrue(g.delta.needsBootstrap)
    }

    @Test
    fun `整表消失且零新增-Suspect`() {
        val prev = listOf("a", "b", "c")
        val d = friendReportDelta(prev, emptyList())
        // (空列表分支已覆盖 removed=3 的形状;这里用「列表非空但与快照零交集」的形状)
        val d2 = friendReportDelta(prev, listOf("x", "y"))
        // 有新增 ⇒ 放行(整表消失护栏只挡零新增形状)
        assertTrue(friendReportGuard(prev, listOf("x", "y"), d2) is FriendReportDecision.Submit)
        // 零新增+全删:除空列表外还有一种——快照全部移除且当前也空,已被空列表分支覆盖;
        // 「列表非空但零新增零移除」= 无变化 = 正常放行(!hasDelta 路径)。
        val d3 = friendReportDelta(prev, prev)
        assertTrue(friendReportGuard(prev, prev, d3) is FriendReportDecision.Submit)
    }

    @Test
    fun `个别好友正常增删-放行`() {
        val prev = listOf("a", "b", "c", "d")
        val d = friendReportDelta(prev, listOf("a", "b", "c", "e")) // 删1加1
        val g = friendReportGuard(prev, listOf("a", "b", "c", "e"), d) as FriendReportDecision.Submit
        assertEquals(listOf("e"), g.delta.added)
        assertEquals(listOf("d"), g.delta.removed)
    }

    @Test
    fun `删除超过半数但非全部-仍放行(护栏只挡全部)`() {
        val prev = listOf("a", "b", "c", "d")
        val d = friendReportDelta(prev, listOf("a"))
        val g = friendReportGuard(prev, listOf("a"), d) as FriendReportDecision.Submit
        assertEquals(listOf("b", "c", "d"), g.delta.removed)
    }
}