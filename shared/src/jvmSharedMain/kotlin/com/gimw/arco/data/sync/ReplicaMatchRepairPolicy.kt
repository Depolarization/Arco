package com.gimw.arco.data.sync

import com.gimw.arco.data.local.entity.MatchEntity

/**
 * F1 串号副本的判定纯函数（无 Android 依赖，单测直接覆盖事故形态）。
 *
 * 指纹 = `(playAt, rawKv)`：不同角色不可能在同一秒打出逐字段全同的一局，
 * 所以「A 的两行指纹在 B 名下逐字节复现」只可能是同一次拉取被按错的 uid 落库。
 * 同玩队友同秒但 kv 不同 ⇒ 指纹不同，不会误伤真实同玩数据。
 */
// 🔴 W3c：迁 jvmSharedMain 供桌面复用；internal→public——调用者 SyncOrchestrator 在 :app（跨模块）。行为不变。
object ReplicaMatchRepairPolicy {

    fun fingerprint(m: MatchEntity): Pair<Long, String> = m.playAt to m.rawKv

    /**
     * self 是否为 other 的「串号副本」：
     * 1. self 非空，且 self 的每一行指纹都出现在 other 中（全量命中，混有自有行 ⇒ false）；
     * 2. self 的最早 syncedAt **严格晚于** other 的最早 syncedAt（真数据先落库，副本后写入）。
     *
     * 两条同时成立才判副本——宁可漏修（数据仍在，可复查），不可误删真局。
     */
    fun isReplicaCopy(self: List<MatchEntity>, other: List<MatchEntity>): Boolean {
        if (self.isEmpty()) return false
        val selfFingerprints = self.map(::fingerprint).toSet()
        val otherFingerprints = other.map(::fingerprint).toSet()
        if (!otherFingerprints.containsAll(selfFingerprints)) return false
        return self.minOf { it.syncedAt } > other.minOf { it.syncedAt }
    }

    /** 云恢复防回灌：剔除与 [contaminated]（其它登录账号的本地行指纹）碰撞的恢复行。 */
    fun filterPolluted(
        rows: List<MatchEntity>,
        contaminated: Set<Pair<Long, String>>,
    ): List<MatchEntity> =
        if (contaminated.isEmpty()) rows else rows.filterNot { fingerprint(it) in contaminated }
}
