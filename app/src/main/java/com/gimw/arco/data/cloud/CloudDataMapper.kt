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
            val playAt = row.asLong("playAt") ?: return@mapNotNull null
            val gameUid = row.asString("gameUid") ?: fallbackGameUid
            val levelId = row.asString("levelId") ?: ArcoConstants.LEVEL_ID
            MatchEntity(
                gameUid = gameUid,
                levelId = levelId,
                playAt = playAt,
                kill = row.asInt("kill"),
                death = row.asInt("death"),
                assist = row.asInt("assist"),
                result = row.asString("result"),
                resultRaw = row.asInt("resultRaw"),
                rawKv = row.asString("rawKv") ?: "[]",
                schemaVersion = row.asInt("schemaVersion") ?: DEFAULT_SCHEMA_VERSION,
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
            val capturedAt = row.asLong("capturedAt") ?: return@mapNotNull null
            val gameUid = row.asString("gameUid") ?: fallbackGameUid
            val levelId = row.asString("levelId") ?: ArcoConstants.LEVEL_ID
            LevelStatEntity(
                gameUid = gameUid,
                levelId = levelId,
                capturedAt = capturedAt,
                totalPlaySeconds = row.asLong("totalPlaySeconds"),
                lastPlayAt = row.asLong("lastPlayAt"),
                officialTotalMatches = row.asLong("officialTotalMatches"),
                isFavorited = (row["isFavorited"] as? String)?.toBooleanStrictOrNull()
                    ?: (row["isFavorited"] as? Boolean),
            )
        }
    }

    fun seasons(snap: CloudSnapshot, nowMs: Long): List<SeasonEntity> {
        return snap.seasons.mapNotNull { row ->
            val seasonKey = row.asString("seasonKey") ?: return@mapNotNull null
            val name = row.asString("name") ?: return@mapNotNull null
            SeasonEntity(
                seasonKey = seasonKey,
                name = name,
                versionLabel = row.asString("versionLabel"),
                prepStart = row.asLong("prepStart"),
                prepEnd = row.asLong("prepEnd"),
                playStart = row.asLong("playStart"),
                playEnd = row.asLong("playEnd"),
                showStart = row.asLong("showStart"),
                showEnd = row.asLong("showEnd"),
                wholeStart = row.asLong("wholeStart"),
                wholeEnd = row.asLong("wholeEnd"),
                annId = row.asLong("annId"),
                source = row.asString("source") ?: "",
                parsedBy = row.asInt("parsedBy") ?: 1,
                capturedAt = row.asLong("capturedAt") ?: nowMs,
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
