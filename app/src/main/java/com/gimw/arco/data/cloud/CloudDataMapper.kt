package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS

object CloudDataMapper {

    private val DEFAULT_SCHEMA_VERSION: Int =
        LEVEL_FIELD_MAPPINGS[ArcoConstants.LEVEL_ID]?.schemaVersion ?: 1

    fun matches(
        snap: CloudSnapshot,
        fallbackGameUid: String,
        nowMs: Long,
    ): List<MatchEntity> {
        return snap.matches.mapNotNull { row ->
            val playAt = row.asLong("play_at") ?: return@mapNotNull null
            val gameUid = row.asString("game_uid") ?: fallbackGameUid
            val levelId = row.asString("level_id") ?: ArcoConstants.LEVEL_ID
            MatchEntity(
                gameUid = gameUid,
                levelId = levelId,
                playAt = playAt,
                kill = row.asInt("kill"),
                death = row.asInt("death"),
                assist = row.asInt("assist"),
                result = row.asString("result"),
                resultRaw = row.asInt("result_raw"),
                rawKv = row.asString("raw_kv") ?: "[]",
                schemaVersion = row.asInt("schema_version") ?: DEFAULT_SCHEMA_VERSION,
                syncedAt = nowMs,
                cloudSynced = true,
            )
        }
    }

    fun levelStats(
        snap: CloudSnapshot,
        fallbackGameUid: String,
        nowMs: Long,
    ): List<LevelStatEntity> {
        return snap.levelStats.mapNotNull { row ->
            val capturedAt = row.asLong("captured_at") ?: return@mapNotNull null
            val gameUid = row.asString("game_uid") ?: fallbackGameUid
            val levelId = row.asString("level_id") ?: ArcoConstants.LEVEL_ID
            LevelStatEntity(
                gameUid = gameUid,
                levelId = levelId,
                capturedAt = capturedAt,
                totalPlaySeconds = row.asLong("total_play_seconds"),
                lastPlayAt = row.asLong("last_play_at"),
                officialTotalMatches = row.asLong("official_total_matches"),
                isFavorited = row["is_favorited"] as? Boolean,
            )
        }
    }

    fun seasons(snap: CloudSnapshot, nowMs: Long): List<SeasonEntity> {
        return snap.seasons.mapNotNull { row ->
            val seasonKey = row.asString("season_key") ?: return@mapNotNull null
            val name = row.asString("name") ?: return@mapNotNull null
            SeasonEntity(
                seasonKey = seasonKey,
                name = name,
                versionLabel = row.asString("version_label"),
                prepStart = row.asLong("prep_start"),
                prepEnd = row.asLong("prep_end"),
                playStart = row.asLong("play_start"),
                playEnd = row.asLong("play_end"),
                showStart = row.asLong("show_start"),
                showEnd = row.asLong("show_end"),
                wholeStart = row.asLong("whole_start"),
                wholeEnd = row.asLong("whole_end"),
                annId = row.asLong("ann_id"),
                source = row.asString("source") ?: "",
                parsedBy = row.asInt("parsed_by") ?: 1,
                capturedAt = row.asLong("captured_at") ?: nowMs,
            )
        }
    }

    fun missingPlayats(
        cloud: List<MatchEntity>,
        localPlayats: Set<Long>,
    ): List<MatchEntity> = cloud.filter { it.playAt !in localPlayats }

    private fun Map<String, Any?>.asString(key: String): String? =
        (this[key] as? String)

    private fun Map<String, Any?>.asInt(key: String): Int? =
        (this[key] as? Number)?.toInt()

    private fun Map<String, Any?>.asLong(key: String): Long? =
        (this[key] as? Number)?.toLong()
}
