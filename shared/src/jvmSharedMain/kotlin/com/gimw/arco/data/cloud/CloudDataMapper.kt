package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.MatchSource
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import com.gimw.arco.domain.model.mapResult

object CloudDataMapper {

    private val DEFAULT_SCHEMA_VERSION: Int =
        LEVEL_FIELD_MAPPINGS[ArcoConstants.LEVEL_ID]?.schemaVersion ?: 1

    fun matches(
        snap: CloudSnapshot,
        fallbackGameUid: String,
        nowMs: Long,
    ): List<MatchEntity> {
        val mapping = LEVEL_FIELD_MAPPINGS[ArcoConstants.LEVEL_ID]
        return snap.matches.mapNotNull { row ->
            val playAt = row.asLong("play_at") ?: return@mapNotNull null
            val gameUid = row.asString("game_uid") ?: fallbackGameUid
            // 🔴 2026-10-14 云侧精简（R10）：云端只存数字态 result_raw（0=FINISHED/1=WIN/
            //    2=LOSE/3=UNFINISHED），result 文本经 LevelFieldMapping 在客户端还原。
            //    云端不存原始 kv ⇒ 恢复行标记 source=cloud（无 fetchedByUid）。
            val resultRaw = row.asInt("result_raw")
            MatchEntity(
                gameUid = gameUid,
                playAt = playAt,
                kill = row.asInt("kill"),
                death = row.asInt("death"),
                assist = row.asInt("assist"),
                result = resultRaw?.let { raw -> mapping?.let { mapResult(raw, it) } },
                resultRaw = resultRaw,
                source = MatchSource.CLOUD,
                fetchedByUid = null,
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
            LevelStatEntity(
                gameUid = gameUid,
                capturedAt = capturedAt,
                // 🔴 官方累计时长 / 官方总局数已不再上行（用户裁决）：下行恒 null，展示一律以本地
                //    每次同步现拉的官方值为准。落库走 IGNORE，同主键的本地行不会被空值覆盖。
                totalPlaySeconds = null,
                lastPlayAt = row.asLong("last_play_at"),
                officialTotalMatches = null,
                // 🔴 2026-12-13：云端不再存 `is_favorited`（已停止上行，后续会随 vc69 删列），
                //    下行恒 null。本地收藏态只由官方收藏列表在同步时现取，不从云恢复。
                isFavorited = null,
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
