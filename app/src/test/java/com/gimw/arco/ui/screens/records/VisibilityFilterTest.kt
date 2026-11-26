package com.gimw.arco.ui.screens.records

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.stats.MatchResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R-06 可见性过滤单测（[filterVisibleRows]）：
 * 开关只影响**当前活跃账号**的 FINISHED 行可见性；peer 的任何结果一律保留；
 * 账号池内其他账号的行只作公开同玩者展示，同样不受影响（2026-10-28 口径）。
 * 数据照存照传不由此函数负责。
 */
class VisibilityFilterTest {

    private val self = "100000001"
    private val peer = "200000002"

    /** 照 RecordsContractTest 的 match() helper：必填字段给全。 */
    private fun match(
        uid: String,
        playAt: Long,
        result: String? = null,
    ): MatchEntity = MatchEntity(
        gameUid = uid,
        playAt = playAt,
        kill = null,
        death = null,
        assist = null,
        result = result,
        resultRaw = null,
        schemaVersion = ArcoConstants.MAPPING_SCHEMA_VERSION,
        syncedAt = 0L,
        cloudSynced = true,
    )

    /** 关闭忽略：列表原样返回（元素与顺序不变，含自己的 FINISHED）。 */
    @Test
    fun ignoreFinishedFalseKeepsEverything() {
        val rows = listOf(
            match(self, 30L, MatchResults.WIN),
            match(self, 20L, MatchResults.FINISHED),
            match(peer, 20L, MatchResults.LOSE),
        )
        assertEquals(rows, filterVisibleRows(rows, self, ignoreFinished = false))
    }

    /** 打开忽略：自己的 FINISHED 被移除；自己的 WIN / UNFINISHED 保留。 */
    @Test
    fun ignoreFinishedTrueRemovesOnlyOwnFinished() {
        val rows = listOf(
            match(self, 40L, MatchResults.WIN),
            match(self, 30L, MatchResults.FINISHED),
            match(self, 20L, MatchResults.UNFINISHED),
            match(self, 10L, MatchResults.LOSE),
        )
        val visible = filterVisibleRows(rows, self, ignoreFinished = true)
        assertEquals(
            listOf(MatchResults.WIN, MatchResults.UNFINISHED, MatchResults.LOSE),
            visible.map { it.result },
        )
        assertTrue(visible.none { it.result == MatchResults.FINISHED })
    }

    /** 打开忽略：peer 的 FINISHED（及其它结果）一律保留——完成局仍上云，他人侧不受影响。 */
    @Test
    fun ignoreFinishedTrueKeepsPeerFinished() {
        val rows = listOf(
            match(peer, 30L, MatchResults.FINISHED),
            match(peer, 20L, MatchResults.WIN),
        )
        val visible = filterVisibleRows(rows, self, ignoreFinished = true)
        assertEquals(rows, visible)
    }

    /** 账号池内其他账号的行只作公开同玩者展示：不受本开关影响（2026-10-28 口径）。 */
    @Test
    fun otherLocalAccountFinishedRow_isNotHidden() {
        val otherAccount = "100000009"
        val rows = listOf(
            match(self, 30L, MatchResults.FINISHED),
            match(otherAccount, 30L, MatchResults.FINISHED),
        )
        val visible = filterVisibleRows(rows, self, ignoreFinished = true)
        assertEquals(listOf(otherAccount), visible.map { it.gameUid })
    }

    /** 空列表：两种口径都返回空。 */
    @Test
    fun emptyListStaysEmpty() {
        assertTrue(filterVisibleRows(emptyList(), self, ignoreFinished = true).isEmpty())
        assertTrue(filterVisibleRows(emptyList(), self, ignoreFinished = false).isEmpty())
    }

    /** 混合：同秒 own FINISHED + peer 行 ⇒ own 行消失后只剩 peer 行（整卡随之消失由上游分组决定）。 */
    @Test
    fun sameSecondOwnFinishedDisappearsAndPeersRemain() {
        val t = 1_000L
        val rows = listOf(
            match(peer, t, MatchResults.LOSE),
            match("300000003", t, MatchResults.UNFINISHED),
            match(self, t, MatchResults.FINISHED),
        )
        val visible = filterVisibleRows(rows, self, ignoreFinished = true)
        assertEquals(2, visible.size)
        assertTrue(visible.none { it.gameUid == self })
        assertEquals(setOf(peer, "300000003"), visible.map { it.gameUid }.toSet())
    }
}
