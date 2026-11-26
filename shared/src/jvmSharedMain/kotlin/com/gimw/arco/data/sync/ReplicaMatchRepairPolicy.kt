package com.gimw.arco.data.sync

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.MatchSource
import com.gimw.arco.domain.ArcoConstants

/**
 * F1 串号副本的判定纯函数（无 Android 依赖，单测直接覆盖事故形态）。
 *
 * 行身份不再依赖原始 kv，改用 [MatchEntity.source] + [MatchEntity.fetchedByUid]：
 * - official 行：`fetchedByUid` = 实际拉取凭据 uid。真实同玩双号各自凭据不同 ⇒ 即便
 *   K/D/A 巧合全同（如 0-0-0）也不孪生；串号副本保留原凭据 uid ⇒ 必孪生。
 * - cloud / peer 行：无拉取身份（null）⇒ 作为**被判方**时通配（这类行可重拉/可重建）。
 * 方向性不变：真实 official 行只作参照方，绝不因对方占位而被判孪生。
 */
// 🔴 W3c：迁 jvmSharedMain 供桌面复用；internal→public——调用者 SyncOrchestrator 在 :app（跨模块）。行为不变。
object ReplicaMatchRepairPolicy {

    /**
     * 云行内容指纹（防回灌专用）。
     *
     * 🔴 2026-10-27 串味事故实证：云端不存原始 kv（R10 精简），
     *    旧 `(playAt, 原始内容)` 指纹拿它对比其它账号本地行 **永不相等** ⇒
     *    云恢复防回灌形同虚设，串号副本可被反复恢复回本地、再随上行固化为永久污染。
     *    改比内容：playAt + K/D/A + resultRaw，本地真行与云行都能算出。
     *    真实同玩同秒行 K/D 不同 ⇒ 键不同，不误伤；唯「同秒同结果且双方 K/D 全空」的
     *    同玩行不可分辨，按「宁可漏留」的既有取舍剔除（云恢复可重拉，永不误删本地行）。
     */
    data class ContentKey(
        val playAt: Long,
        val kill: Int?,
        val death: Int?,
        val assist: Int?,
        val resultRaw: Int?,
    )

    fun contentKey(m: MatchEntity) = ContentKey(m.playAt, m.kill, m.death, m.assist, m.resultRaw)

    /**
     * 孪生判定（本地行 ↔ 本地行）：同 playAt、内容键全同，且行身份可对上。
     *
     * 身份规则：
     * - 被判方 `official` ⇒ 参照方也必须是 `official`，且双方 `fetchedByUid` 非空且相同。
     *   真实同玩双号来自不同凭据 ⇒ uid 不同 ⇒ 不孪生；串号副本保留原拉取凭据 uid ⇒ 孪生。
     * - 被判方 `cloud` / `peer` ⇒ 无拉取身份，直接通配（这类行可重拉/可重建）。
     * - 未知 source ⇒ false（宁漏修不误删）。
     *
     * 🔴 通配是**方向性**的：只允许「被判方 [judged]」是 cloud/peer 时通配。
     *    真实 official 行必须是判据的**参照方**，不能是被删方；参照方是否为 cloud/peer 不影响判定。
     */
    fun isTwin(judged: MatchEntity, reference: MatchEntity): Boolean {
        if (judged.playAt != reference.playAt) return false
        if (contentKey(judged) != contentKey(reference)) return false
        return when (judged.source) {
            MatchSource.OFFICIAL ->
                reference.source == MatchSource.OFFICIAL &&
                    judged.fetchedByUid != null &&
                    judged.fetchedByUid == reference.fetchedByUid
            MatchSource.CLOUD, MatchSource.PEER -> true
            else -> false
        }
    }

    private fun twinWith(row: MatchEntity, otherByPlayAt: Map<Long, MatchEntity>): Boolean =
        otherByPlayAt[row.playAt]?.let { isTwin(row, it) } == true

    /**
     * self 是否为 other 的「串号副本」：
     * 1. self 非空，且 self 的每一行都与 other 同秒行孪生（混有自有行 ⇒ false）；
     * 2. self 的最早 syncedAt **严格晚于** other 的最早 syncedAt（真数据先落库，副本后写入）。
     *
     * 两条同时成立才判副本——宁可漏修（数据仍在，可复查），不可误删真局。
     */
    fun isReplicaCopy(self: List<MatchEntity>, other: List<MatchEntity>): Boolean {
        if (self.isEmpty()) return false
        val otherByPlayAt = other.associateBy { it.playAt }
        if (!self.all { twinWith(it, otherByPlayAt) }) return false
        val selfMin = self.minOf { it.syncedAt }
        val otherMin = other.minOf { it.syncedAt }
        // 🔴 T25 混口径防御（**永久保留**，不能因为做过迁移就撤）：
        //    两侧一边是秒（< 1e11）、一边是毫秒（≥ 1e11）时，「谁更晚」不可比 ⇒ 直接判 false（宁漏修不误删）。
        //    迁移只订正存量；`BackupModels.AccountBackup.matches` 逐字段原样序列化，
        //    导入一份迁移前导出的旧备份会把秒口径行原封不动带回库里。
        val selfIsSeconds = selfMin in 1 until ArcoConstants.EPOCH_SECONDS_CEILING
        val otherIsSeconds = otherMin in 1 until ArcoConstants.EPOCH_SECONDS_CEILING
        if (selfIsSeconds != otherIsSeconds) return false
        return selfMin > otherMin
    }

    /**
     * 混合集精确剪枝：[rows] 中与 [other] 同秒行孪生的 playAt 集合。
     * 整账号副本判定不成立（混有真局）时，仍可按行剔除有孪生证据的行，其余一律保留。
     */
    fun twinPlayAts(rows: List<MatchEntity>, other: List<MatchEntity>): Set<Long> {
        if (rows.isEmpty() || other.isEmpty()) return emptySet()
        val otherByPlayAt = other.associateBy { it.playAt }
        return rows.asSequence()
            .filter { twinWith(it, otherByPlayAt) }
            .map { it.playAt }
            .toSet()
    }

    /** 云恢复防回灌：剔除与 [contaminated]（其它登录账号本地行的 [ContentKey]）碰撞的恢复行。 */
    fun filterPolluted(
        rows: List<MatchEntity>,
        contaminated: Set<ContentKey>,
    ): List<MatchEntity> =
        if (contaminated.isEmpty()) rows else rows.filterNot { contentKey(it) in contaminated }
}
