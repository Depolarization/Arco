package com.gimw.arco.data.sync

import com.gimw.arco.data.local.entity.MatchEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** F1 串号副本判定与云恢复防回灌的纯函数回归（事故形态：261958214 ↔ 277195128 全量同指纹）。 */
class ReplicaMatchRepairPolicyTest {

    private fun match(uid: String, playAt: Long, rawKv: String, syncedAt: Long) = MatchEntity(
        gameUid = uid,
        playAt = playAt,
        kill = 3,
        death = 2,
        assist = 1,
        result = "胜",
        resultRaw = 1,
        rawKv = rawKv,
        schemaVersion = 1,
        syncedAt = syncedAt,
        cloudSynced = false,
    )

    @Test
    fun `事故形态——self 全部行命中 other 且写入更晚 ⇒ 判副本`() {
        val real = listOf(
            match("A", 1000, "[[\"k\",1]]", syncedAt = 100),
            match("A", 2000, "[[\"k\",2]]", syncedAt = 110),
            match("A", 3000, "[[\"k\",3]]", syncedAt = 120),
        )
        val replica = listOf(
            match("B", 1000, "[[\"k\",1]]", syncedAt = 500),
            match("B", 2000, "[[\"k\",2]]", syncedAt = 500),
            match("B", 3000, "[[\"k\",3]]", syncedAt = 500),
        )
        assertTrue(ReplicaMatchRepairPolicy.isReplicaCopy(replica, real))
    }

    @Test
    fun `混有自有行（未全量命中）⇒ 不修，绝不误删真局`() {
        val other = listOf(match("A", 1000, "[[\"k\",1]]", syncedAt = 100))
        val mixed = listOf(
            match("B", 1000, "[[\"k\",1]]", syncedAt = 500),
            match("B", 9999, "[[\"own\",1]]", syncedAt = 500),
        )
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(mixed, other))
    }

    @Test
    fun `同秒但 rawKv 不同（真实同玩双号）⇒ 指纹不同不判副本`() {
        val x = listOf(match("A", 1000, "[[\"k\",1]]", syncedAt = 500))
        val y = listOf(match("B", 1000, "[[\"k\",9]]", syncedAt = 510))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(x, y))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(y, x))
    }

    @Test
    fun `写入时刻方向判据——self 不更晚就不判副本（真数据先落库）`() {
        val fp = "[[\"k\",1]]"
        val selfEarlier = listOf(match("X", 1000, fp, syncedAt = 40))
        val otherLater = listOf(match("A", 1000, fp, syncedAt = 50))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(selfEarlier, otherLater))
        val equal = listOf(match("B", 1000, fp, syncedAt = 50))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(equal, otherLater))
    }

    @Test
    fun `空集两侧都不可判定（幂等：清完后二次进入直接放行）`() {
        val nonEmpty = listOf(match("A", 1000, "[]", syncedAt = 100))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(emptyList(), nonEmpty))
        assertFalse(ReplicaMatchRepairPolicy.isReplicaCopy(nonEmpty, emptyList()))
    }

    @Test
    fun `云恢复防回灌——只剔碰撞行其余照常合并`() {
        val localOfOther = setOf(
            ReplicaMatchRepairPolicy.fingerprint(match("A", 1000, "[[\"k\",1]]", syncedAt = 100)),
        )
        val restored = listOf(
            match("B", 1000, "[[\"k\",1]]", syncedAt = 900), // 串号产物 ⇒ 剔
            match("B", 2000, "[[\"k\",2]]", syncedAt = 900), // 真数据 ⇒ 留
        )
        val kept = ReplicaMatchRepairPolicy.filterPolluted(restored, localOfOther)
        assertEquals(1, kept.size)
        assertEquals(2000L, kept.first().playAt)
    }

    @Test
    fun `污染集为空时原样返回同一列表（无冲突零开销）`() {
        val restored = listOf(match("B", 1000, "[]", syncedAt = 1))
        assertSame(restored, ReplicaMatchRepairPolicy.filterPolluted(restored, emptySet()))
    }
}
