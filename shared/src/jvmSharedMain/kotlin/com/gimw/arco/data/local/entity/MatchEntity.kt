package com.gimw.arco.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import kotlinx.serialization.Serializable

/** `matches` 行来源。peer 行不得计入任何「本人是否已有数据」判据。 */
object MatchSource {
    /** 官方 `game_records` 拉取（本次转写落库）。 */
    const val OFFICIAL = "official"

    /** 云端 `arco_matches` 下行恢复（云端不存原始 kv）。 */
    const val CLOUD = "cloud"

    /** `arco_public_games` 同玩占位行：只有 playAt/result，KDA 可空。 */
    const val PEER = "peer"

    /** 合法来源集合（备份导入闸用）。 */
    val ALL: Set<String> = setOf(OFFICIAL, CLOUD, PEER)
}

@Serializable
@Entity(
    tableName = "matches",
    primaryKeys = ["gameUid", "playAt"],
    indices = [Index("gameUid", "playAt")]
)
data class MatchEntity(
    val gameUid: String,
    val playAt: Long,
    val kill: Int?,
    val death: Int?,
    val assist: Int?,
    val result: String?,
    val resultRaw: Int?,
    /** 行来源：见 [MatchSource]。 */
    val source: String = MatchSource.OFFICIAL,
    /**
     * 官方拉取时实际使用的凭据 uid（精确副本判据）。
     * cloud/peer 行无此身份 ⇒ null；旧数据迁移时 official 行回填自身 gameUid。
     */
    val fetchedByUid: String? = null,
    val schemaVersion: Int,
    val syncedAt: Long,
    val cloudSynced: Boolean,
)
