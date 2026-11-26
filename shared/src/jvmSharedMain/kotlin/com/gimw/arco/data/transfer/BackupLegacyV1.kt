package com.gimw.arco.data.transfer

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.MatchSource
import com.gimw.arco.data.local.entity.ProfileEntity
import kotlinx.serialization.Serializable

/**
 * 旧 `.arco` 备份（schema = 1）的兼容模型。
 *
 * 🔴 这是 rawKv 在**迁移路径**上的唯一保留点（另一处是 Room 8→9 迁移）：
 * 新实体/DAO/同步/孪生代码均不再引用 rawKv。导入 v1 时按旧语义还原 source：
 * - `""`   ⇒ peer（同玩占位行）
 * - `"[]"` ⇒ cloud（云恢复行；旧官方空 kv 行同值，按旧语义一并视为无原始内容）
 * - 其它   ⇒ official，fetchedByUid 回填自身 gameUid
 */
@Serializable
internal data class LegacyBackupPayloadV1(
    val schema: Int = 1, // 旧 App 省略 schema 字段 ⇒ 默认 v1
    val appVersion: String,
    val exportedAt: Long,
    val accounts: List<LegacyAccountBackupV1>,
) {
    fun toPayload(): BackupPayload = BackupPayload(
        schema = SCHEMA_CURRENT,
        appVersion = appVersion,
        exportedAt = exportedAt,
        accounts = accounts.map { it.toCurrent() },
    )
}

@Serializable
internal data class LegacyAccountBackupV1(
    val profile: ProfileEntity,
    val matches: List<LegacyMatchV1>,
    val levelStats: List<LevelStatEntity>,
) {
    fun toCurrent(): AccountBackup = AccountBackup(
        profile = profile,
        matches = matches.map { it.toCurrent() },
        levelStats = levelStats,
    )
}

@Serializable
internal data class LegacyMatchV1(
    val gameUid: String,
    val playAt: Long,
    val kill: Int?,
    val death: Int?,
    val assist: Int?,
    val result: String?,
    val resultRaw: Int?,
    val rawKv: String = "",
    val schemaVersion: Int,
    val syncedAt: Long,
    val cloudSynced: Boolean,
) {
    fun toCurrent(): MatchEntity {
        val source = when (rawKv) {
            "" -> MatchSource.PEER
            "[]" -> MatchSource.CLOUD
            else -> MatchSource.OFFICIAL
        }
        return MatchEntity(
            gameUid = gameUid,
            playAt = playAt,
            kill = kill,
            death = death,
            assist = assist,
            result = result,
            resultRaw = resultRaw,
            source = source,
            fetchedByUid = if (source == MatchSource.OFFICIAL) gameUid else null,
            schemaVersion = schemaVersion,
            syncedAt = syncedAt,
            cloudSynced = cloudSynced,
        )
    }
}
