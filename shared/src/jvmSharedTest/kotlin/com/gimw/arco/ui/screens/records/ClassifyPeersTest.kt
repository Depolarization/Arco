package com.gimw.arco.ui.screens.records

import com.gimw.arco.domain.stats.MatchResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 详情对话框的队友/对手分组（2026-10-28 可行性报告 §2 获批规则）的单测。 */
class ClassifyPeersTest {

    private fun peer(uid: String, result: String?) =
        PeerPlayer(gameUid = uid, nickname = uid, avatarType = null, avatarThumbKey = null, result = result)

    @Test
    fun `同胜负分队友 异胜负分对手`() {
        val peers = listOf(
            peer("100001", MatchResults.WIN),
            peer("100002", MatchResults.LOSE),
            peer("100003", MatchResults.WIN),
        )
        val c = classifyPeers(ownResult = MatchResults.WIN, peers = peers)
        assertEquals(listOf("100001", "100003"), c.teammates.map { it.gameUid })
        assertEquals(listOf("100002"), c.opponents.map { it.gameUid })
        assertTrue(c.unclassified.isEmpty())
    }

    @Test
    fun `自己输时 赢的算对手 输的算队友`() {
        val peers = listOf(peer("100001", MatchResults.WIN), peer("100002", MatchResults.LOSE))
        val c = classifyPeers(ownResult = MatchResults.LOSE, peers = peers)
        assertEquals(listOf("100002"), c.teammates.map { it.gameUid })
        assertEquals(listOf("100001"), c.opponents.map { it.gameUid })
    }

    @Test
    fun `对方无胜负语义不误判为对手`() {
        // 完成/未完成/未知：没有胜负语义 ⇒ 不标注（报告 §2.3 排除项）
        val peers = listOf(
            peer("100001", MatchResults.FINISHED),
            peer("100002", MatchResults.UNFINISHED),
            peer("100003", null),
        )
        val c = classifyPeers(ownResult = MatchResults.WIN, peers = peers)
        assertTrue(c.teammates.isEmpty())
        assertTrue(c.opponents.isEmpty())
        assertEquals(peers, c.unclassified)
    }

    @Test
    fun `自己行不在胜负域时全体不标注`() {
        // 自己是完成/未完成/未知 ⇒ 谁都不是队友也不是对手
        val peers = listOf(peer("100001", MatchResults.WIN), peer("100002", MatchResults.LOSE))
        for (own in listOf(MatchResults.FINISHED, MatchResults.UNFINISHED, null)) {
            val c = classifyPeers(ownResult = own, peers = peers)
            assertTrue(c.teammates.isEmpty())
            assertTrue(c.opponents.isEmpty())
            assertEquals(peers, c.unclassified)
        }
    }

    @Test
    fun `空列表与顺序保持`() {
        val c = classifyPeers(ownResult = MatchResults.WIN, peers = emptyList())
        assertTrue(c.teammates.isEmpty() && c.opponents.isEmpty() && c.unclassified.isEmpty())
        val ordered = listOf(
            peer("a", MatchResults.LOSE),
            peer("b", MatchResults.WIN),
            peer("c", MatchResults.WIN),
        )
        val d = classifyPeers(ownResult = MatchResults.WIN, peers = ordered)
        // 各组内保持入参原顺序（渲染不跳动）
        assertEquals(listOf("b", "c"), d.teammates.map { it.gameUid })
        assertEquals(listOf("a"), d.opponents.map { it.gameUid })
    }
}
