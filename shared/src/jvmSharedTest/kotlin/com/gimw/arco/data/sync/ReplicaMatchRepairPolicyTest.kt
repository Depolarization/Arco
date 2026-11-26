package com.gimw.arco.data.sync

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.MatchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** F1 串号副本判定与云恢复防回灌的纯函数回归（事故形态：261958214 ↔ 277195128 全量同指纹）。 */
class ReplicaMatchRepairPolicyTest {

    /**
     * @param fetchedByUid 官方行的拉取凭据 uid；cloud/peer 行传 null。
     *   默认 = 自身 uid（真实官方行）；串号副本把 source 保持 official、fetchedByUid 设为**原账号** uid。
     */
    private fun match(
        uid: String,
        playAt: Long,
        syncedAt: Long,
        source: String = MatchSource.OFFICIAL,
        fetchedByUid: String? = uid,
        kill: Int? = 3,
        death: Int? = 2,
        assist: Int? = 1,
        resultRaw: Int? = 1,
    ) = MatchEntity(
        gameUid = uid,
        playAt = playAt,
        kill = kill,
        death = death,
        assist = assist,
        result = "胜",
        resultRaw = resultRaw,
        source = source,
        fetchedByUid = fetchedByUid,
        schemaVersion = 1,
        syncedAt = syncedAt,
        cloudSynced = false,
    )

    @Test
    fun `事故形态——self 全部行命中 other 且写入更晚 ⇒ 判副本`() {
        val real = listOf(
            match("A", 1000, syncedAt = 100),
            match("A", 2000, syncedAt = 110),
            match("A", 3000, syncedAt = 120),
        )
        // 串号副本：行被写到 B 名下，但 fetchedByUid 仍是实际拉取凭据 A。
        val replica = listOf(
            match("B", 1000, syncedAt = 500, fetchedByUid = "A"),
            match("B", 2000, syncedAt = 500, fetchedByUid = "A"),
            match("B", 3000, syncedAt = 500, fetchedByUid = "A"),
        )
        assertTrue(ReplicaMatchRepairPolicy.isReplicaCopy(replica, real))
    }

    @Test
    fun `混有自有行（未全量命中）⇒ 不修，绝不误删真局`() {
        val other = listOf(match("A", 1000, syncedAt = 100))
        val mixed = listOf(
            match("B", 1000, syncedAt = 500, fetchedByUid = "A"),
            match("B", 9999, syncedAt = 500, fetchedByUid = "B"), // 自有真行
        )
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(mixed, other))
    }

    @Test
    fun `同秒同 KDA 但双方 fetchedByUid 不同（真实同玩双号）⇒ 不孪生不判副本`() {
        val x = listOf(match("A", 1000, syncedAt = 500, fetchedByUid = "A"))
        val y = listOf(match("B", 1000, syncedAt = 510, fetchedByUid = "B"))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(x, y))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(y, x))
        assertFalse(ReplicaMatchRepairPolicy.isTwin(x.single(), y.single()))
    }

    @Test
    fun `云恢复副本（cloud 无拉取身份）⇒ 孪生`() {
        val real = match("B", 1000, syncedAt = 100)
        val restoredCopy = match(
            "A", 1000, syncedAt = 900,
            source = MatchSource.CLOUD, fetchedByUid = null,
        )
        assertTrue(ReplicaMatchRepairPolicy.isTwin(restoredCopy, real))
    }

    @Test
    fun `写入时刻方向判据——self 不更晚就不判副本（真数据先落库）`() {
        val selfEarlier = listOf(match("X", 1000, syncedAt = 40, fetchedByUid = "A"))
        val otherLater = listOf(match("A", 1000, syncedAt = 50, fetchedByUid = "A"))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(selfEarlier, otherLater))
        val equal = listOf(match("B", 1000, syncedAt = 50, fetchedByUid = "A"))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(equal, otherLater))
    }

    @Test
    fun `T25 混口径——一侧秒一侧毫秒时判据不可比，宁漏修不误删`() {
        // other 是毫秒（2026），self 是秒（1970）——若不设防，ms 行恒大于秒行 ⇒ 误判副本 ⇒ 整账号删除。
        val otherMs = listOf(match("A", 1000, syncedAt = 1_760_000_000_000L, fetchedByUid = "A"))
        val selfSec = listOf(match("B", 1000, syncedAt = 1_760_000_000L, fetchedByUid = "A"))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(selfSec, otherMs))
        assertFalse("反向同样不可比", ReplicaMatchRepairPolicy.isReplicaCopy(otherMs, selfSec))
    }

    @Test
    fun `T25 同口径——两侧都是毫秒时方向判据照常生效`() {
        val real = listOf(match("A", 1000, syncedAt = 1_760_000_000_000L, fetchedByUid = "A"))
        val replica = listOf(match("B", 1000, syncedAt = 1_760_000_100_000L, fetchedByUid = "A"))
        assertTrue(ReplicaMatchRepairPolicy.isReplicaCopy(replica, real))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(real, replica))
    }

    @Test
    fun `空集两侧都不可判定（幂等：清完后二次进入直接放行）`() {
        val nonEmpty = listOf(match("A", 1000, syncedAt = 100, source = MatchSource.CLOUD, fetchedByUid = null))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(emptyList(), nonEmpty))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(nonEmpty, emptyList()))
    }

    @Test
    fun `云恢复防回灌——只剔碰撞行其余照常合并`() {
        val localOfOther = setOf(
            ReplicaMatchRepairPolicy.contentKey(match("A", 1000, syncedAt = 100)),
        )
        val restored = listOf(
            match("B", 1000, syncedAt = 900, source = MatchSource.CLOUD, fetchedByUid = null),
            match("B", 2000, syncedAt = 900, source = MatchSource.CLOUD, fetchedByUid = null),
        )
        val kept = ReplicaMatchRepairPolicy.filterPolluted(restored, localOfOther)
        assertEquals(1, kept.size)
        assertEquals(2000L, kept.first().playAt)
    }

    @Test
    fun `污染集为空时原样返回同一列表（无冲突零开销）`() {
        val restored = listOf(match("B", 1000, syncedAt = 1, source = MatchSource.CLOUD, fetchedByUid = null))
        assertSame(restored, ReplicaMatchRepairPolicy.filterPolluted(restored, emptySet()))
    }

    @Test
    fun `事故回归——云行无拉取身份与本地真行内容同 ⇒ 仍被剔除`() {
        // 2026-10-27 串味事故：旧指纹对云行/本地真行恒失配 ⇒ 防回灌形同虚设。内容键必须能抓住这批行。
        val localOfOther = setOf(
            ReplicaMatchRepairPolicy.contentKey(
                match("B", 1791117814, syncedAt = 100, kill = 26, death = 7, assist = 8),
            ),
        )
        val restored = listOf(
            match(
                "A", 1791117814, syncedAt = 900,
                source = MatchSource.CLOUD, fetchedByUid = null,
                kill = 26, death = 7, assist = 8,
            ),
            match(
                "A", 1791200000, syncedAt = 900,
                source = MatchSource.CLOUD, fetchedByUid = null,
                kill = 1, death = 2, assist = 3,
            ),
        )
        val kept = ReplicaMatchRepairPolicy.filterPolluted(restored, localOfOther)
        assertEquals(1, kept.size)
        assertEquals(1791200000L, kept.first().playAt)
    }

    @Test
    fun `真实同玩同秒 K,D 不同 ⇒ 内容键不同不误伤`() {
        val localOfOther = setOf(
            ReplicaMatchRepairPolicy.contentKey(
                match("B", 1000, syncedAt = 100, kill = 9, death = 9, assist = 9),
            ),
        )
        val restored = listOf(
            match(
                "A", 1000, syncedAt = 900,
                source = MatchSource.CLOUD, fetchedByUid = null,
                kill = 2, death = 5, assist = 6,
            ),
        )
        val kept = ReplicaMatchRepairPolicy.filterPolluted(restored, localOfOther)
        assertEquals(1, kept.size)
    }

    @Test
    fun `双方 K,D 全空的同秒同结果行不可分辨 ⇒ 按既有取舍剔除（云可重拉、不误删本地）`() {
        val localOfOther = setOf(
            ReplicaMatchRepairPolicy.contentKey(
                match("B", 1000, syncedAt = 100, source = MatchSource.CLOUD, fetchedByUid = null,
                    kill = null, death = null, assist = null, resultRaw = 0),
            ),
        )
        val restored = listOf(
            match("A", 1000, syncedAt = 900, source = MatchSource.CLOUD, fetchedByUid = null,
                kill = null, death = null, assist = null, resultRaw = 0),
        )
        val kept = ReplicaMatchRepairPolicy.filterPolluted(restored, localOfOther)
        assertEquals(0, kept.size)
    }

    @Test
    fun `混合集剪枝——只挑出孪生行的 playAt，真局全保留`() {
        val other = listOf(
            match("B", 1000, syncedAt = 100),
            match("B", 2000, syncedAt = 100),
        )
        val self = listOf(
            match("A", 1000, syncedAt = 900, fetchedByUid = "B"), // 照抄副本（拉取身份是 B）⇒ 剪
            match("A", 2000, syncedAt = 900, source = MatchSource.CLOUD, fetchedByUid = null), // 云恢复副本 ⇒ 剪
            match("A", 3000, syncedAt = 910, fetchedByUid = "A"), // 真局 ⇒ 留
        )
        val twinAts = ReplicaMatchRepairPolicy.twinPlayAts(self, other)
        assertEquals(setOf(1000L, 2000L), twinAts)
    }

    @Test
    fun `混合集剪枝——真实同玩行（同秒同 KDA 但拉取身份不同）不剪`() {
        val other = listOf(match("B", 1000, syncedAt = 100, fetchedByUid = "B"))
        val self = listOf(
            // 0-0-0 巧合同 KDA 的真实同玩：内容键相同，但 fetchedByUid 是各自账号 ⇒ 不孪生。
            match("A", 1000, syncedAt = 900, fetchedByUid = "A",
                kill = 0, death = 0, assist = 0, resultRaw = 2),
            match("B", 1000, syncedAt = 100, fetchedByUid = "B",
                kill = 0, death = 0, assist = 0, resultRaw = 2),
        )
        assertTrue(ReplicaMatchRepairPolicy.twinPlayAts(self, other).isEmpty())
    }

    @Test
    fun `方向性孪生——本机真实行不会被他人 peer 行判孪生误删（反向仍成立）`() {
        // 同秒同结果、双方 K/D/A 全空 ⇒ 内容键相同。
        val realOwn = match("A", 1000, syncedAt = 100, fetchedByUid = "A",
            kill = null, death = null, assist = null, resultRaw = 0)
        val peerPlaceholder = match("B", 1000, syncedAt = 900, source = MatchSource.PEER, fetchedByUid = null,
            kill = null, death = null, assist = null, resultRaw = 0)
        assertFalse(ReplicaMatchRepairPolicy.isTwin(realOwn, peerPlaceholder))
        // 被判方是 peer ⇒ 通配，这是要修的那类行。
        assertTrue(ReplicaMatchRepairPolicy.isTwin(peerPlaceholder, realOwn))
        // 剪枝恒以「被判方」方向调用 ⇒ 真行绝不进删除集。
        assertTrue(ReplicaMatchRepairPolicy.twinPlayAts(listOf(realOwn), listOf(peerPlaceholder)).isEmpty())
    }
}
