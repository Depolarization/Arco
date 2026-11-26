package com.gimw.arco.ui.screens.records

import com.gimw.arco.domain.stats.MatchResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 详情对话框「上段/下段 + 分隔线」规则（设计报告 §3.3/§4.1）的纯函数单测。 */
class DetailSectionsTest {

    private fun peer(uid: String, result: String?) =
        PeerPlayer(gameUid = uid, nickname = uid, avatarType = null, avatarThumbKey = null, result = result)

    @Test
    fun `有胜负时分两段 上段同胜负 下段对手在前无胜负在后`() {
        val peers = listOf(
            peer("a", MatchResults.WIN),
            peer("b", MatchResults.LOSE),
            peer("c", MatchResults.FINISHED),
            peer("d", null),
            peer("e", MatchResults.WIN),
        )
        val s = detailSections(ownResult = MatchResults.WIN, peers = peers)
        assertEquals(listOf("a", "e"), s.upperPeers.map { it.gameUid })
        assertEquals(listOf("b", "c", "d"), s.lowerPeers.map { it.gameUid })
        assertTrue(s.showDivider)
    }

    @Test
    fun `自己输时 输的进上段 赢的进下段`() {
        val peers = listOf(peer("a", MatchResults.WIN), peer("b", MatchResults.LOSE))
        val s = detailSections(ownResult = MatchResults.LOSE, peers = peers)
        assertEquals(listOf("b"), s.upperPeers.map { it.gameUid })
        assertEquals(listOf("a"), s.lowerPeers.map { it.gameUid })
        assertTrue(s.showDivider)
    }

    @Test
    fun `只有同胜负者时下段为空 不画分隔线`() {
        val s = detailSections(MatchResults.LOSE, listOf(peer("a", MatchResults.LOSE)))
        assertEquals(listOf("a"), s.upperPeers.map { it.gameUid })
        assertTrue(s.lowerPeers.isEmpty())
        assertFalse(s.showDivider)
    }

    @Test
    fun `只有对手时上段为空 仍画分隔线`() {
        val s = detailSections(MatchResults.WIN, listOf(peer("a", MatchResults.LOSE)))
        assertTrue(s.upperPeers.isEmpty())
        assertEquals(listOf("a"), s.lowerPeers.map { it.gameUid })
        assertTrue(s.showDivider)
    }

    @Test
    fun `自己无胜负语义时全体进上段且不画线`() {
        val peers = listOf(peer("a", MatchResults.WIN), peer("b", MatchResults.LOSE), peer("c", null))
        for (own in listOf(MatchResults.FINISHED, MatchResults.UNFINISHED, null)) {
            val s = detailSections(ownResult = own, peers = peers)
            // 原顺序保持（不重排，渲染不跳动）
            assertEquals(peers, s.upperPeers)
            assertTrue(s.lowerPeers.isEmpty())
            assertFalse(s.showDivider)
        }
    }

    @Test
    fun `空名单不画线`() {
        val s = detailSections(MatchResults.WIN, emptyList())
        assertTrue(s.upperPeers.isEmpty())
        assertTrue(s.lowerPeers.isEmpty())
        assertFalse(s.showDivider)
    }
}
