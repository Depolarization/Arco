package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Supabase PostgREST 网关（规格 §4.2 / §4.2.1 / §5.6 / §12.5）——`CloudGateway` 的真实现。
 *
 * T17 阶段 3 换库：底层由 CloudBase 网关换成 Supabase（PostgREST + Edge Function 签票），
 * 表名不变（arco_matches / arco_level_stats / arco_accounts / arco_seasons / arco_public_games），
 * 列名一律蛇形，bigint 直接发 JSON 数字。
 *
 * 三条硬约束不变：
 * 1. 拿不到 JWT（未登录 / 凭据不可得 / Edge Function 不通）⇒ 一个 REST 请求都不发
 *    （[CloudException.Disabled] 是正常状态，不是错误）。
 * 2. 写库前唯一出口过白名单（§4.2.1）。
 * 3. 每条行注入 `cloud_uid` = JWT `sub`：RLS `cloud_uid = jwt->>'sub'` 的判据。
 *
 * 🔴 401 只重取一张票、只重放一次（[call]），绝不循环；仍失败就按 CloudResultStore 的失败语义上报。
 */
class CloudBaseGateway(
    private val http: CloudBaseHttp,
    private val tokens: CloudTokens = CloudAccess.Shared,
) : CloudGateway {

    companion object {
        const val TABLE_MATCHES = "arco_matches"
        const val TABLE_LEVEL_STATS = "arco_level_stats"
        const val TABLE_ACCOUNTS = "arco_accounts"
        const val TABLE_SEASONS = "arco_seasons"
        const val TABLE_PUBLIC_GAMES = "arco_public_games"

        const val MESSAGE_DISABLED = "cloud_disabled"
        const val MESSAGE_NOTHING_TO_UPLOAD = "nothing_to_upload"

        /** 上行分批 & 下行页大小。 */
        const val PAGE_SIZE = 200

        /** R5：level_stats 取最近 N 条（desc 排序 + limit）。 */
        const val LEVEL_STATS_KEEP = 180

        /** 单次下行分页上限：只防「网关忽略 limit ⇒ 死循环」。 */
        const val MAX_PAGES = 1_000
    }

    /**
     * 带票执行 [op]；票被网关拒（[CloudException.Unauthorized]）就作废重取一张、**只重放一次**。
     *
     * 重放的是整个 [op]，因此 op 必须幂等：写侧靠 `Prefer: resolution=ignore-duplicates`
     * （同一批行重复提交只会全落空），读侧本就无副作用。
     */
    private suspend fun <T> call(gameUid: String, op: suspend (CloudToken) -> T): T {
        val first = tokens.token(gameUid)
        return try {
            op(first)
        } catch (e: CloudException.Unauthorized) {
            tokens.invalidate(gameUid)
            op(tokens.token(gameUid))
        }
    }

    override suspend fun uploadNew(
        matches: List<MatchEntity>,
        levelStat: LevelStatEntity?,
        profile: ProfileEntity?,
        seasons: List<SeasonEntity>,
    ): CloudUploadResult {
        val gameUid = matches.firstOrNull()?.gameUid ?: profile?.gameUid ?: levelStat?.gameUid
            ?: return CloudUploadResult(ok = true, uploadedMatches = 0, message = MESSAGE_NOTHING_TO_UPLOAD)

        return try {
            call(gameUid) { session ->
                var uploaded = 0
                matches.map { matchRow(it, session.uid) }.chunked(PAGE_SIZE).forEach { batch ->
                    uploaded += insertRows(session.jwt, TABLE_MATCHES, batch)
                }
                levelStat?.let { insertRows(session.jwt, TABLE_LEVEL_STATS, listOf(levelStatRow(it, session.uid))) }
                profile?.let { insertRows(session.jwt, TABLE_ACCOUNTS, listOf(accountRow(it, session.uid))) }
                val eligibleSeasons = seasons.filter { it.annId != null && it.parsedBy >= 1 }
                if (eligibleSeasons.isNotEmpty()) {
                    insertRows(session.jwt, TABLE_SEASONS, eligibleSeasons.map { seasonRow(it) })
                }
                CloudUploadResult(ok = true, uploadedMatches = uploaded)
            }
        } catch (e: CloudException.Disabled) {
            CloudUploadResult(ok = false, message = MESSAGE_DISABLED, code = null)
        } catch (e: IllegalStateException) {
            CloudUploadResult(ok = false, message = e.message, code = null)
        } catch (e: CloudException) {
            CloudUploadResult(ok = false, message = e.message, code = (e as? CloudException.InvalidCredentials)?.code)
        }
    }

    override suspend fun downloadCloudData(gameUid: String): CloudSnapshot =
        downloadCloudData(gameUid, sincePlayAtSec = null)

    override suspend fun downloadCloudData(gameUid: String, sincePlayAtSec: Long?): CloudSnapshot {
        return try {
            call(gameUid) { session ->
                // 增量水位：非 null 时只拉 play_at ≥ 水位的行；放在既有条件之后,不改既有条件、顺序不影响语义。
                val watermark = if (sincePlayAtSec != null) "&play_at=gte.$sincePlayAtSec" else ""
                val matches = pagedSelect(session.jwt, TABLE_MATCHES) { offset ->
                    "cloud_uid=eq.${enc(session.uid)}&game_uid=eq.${enc(gameUid)}" +
                        "&order=play_at.asc&limit=$PAGE_SIZE&offset=$offset" + watermark
                }
                val levelStats = http.pgSelect(
                    session.jwt, TABLE_LEVEL_STATS,
                    "cloud_uid=eq.${enc(session.uid)}&game_uid=eq.${enc(gameUid)}" +
                        "&order=captured_at.desc&limit=$LEVEL_STATS_KEEP",
                ).map { pgRowToMap(it) }
                val seasons = pagedSelect(session.jwt, TABLE_SEASONS) { offset ->
                    "order=season_key.asc&limit=$PAGE_SIZE&offset=$offset"
                }
                CloudSnapshot(ok = true, matches = matches, levelStats = levelStats, seasons = seasons)
            }
        } catch (e: CloudException.Disabled) {
            CloudSnapshot.DISABLED
        } catch (e: CloudException) {
            CloudSnapshot(ok = false, message = e.message)
        }
    }

    override suspend fun fetchPublicGames(gameUid: String, fromSec: Long, toSec: Long): PublicGamesResult {
        return try {
            call(gameUid) { session ->
                val rows = pagedSelect(session.jwt, TABLE_PUBLIC_GAMES) { offset ->
                    "play_at=gte.${enc(fromSec.toString())}&play_at=lte.${enc(toSec.toString())}" +
                        "&order=play_at.asc&limit=$PAGE_SIZE&offset=$offset"
                }
                PublicGamesResult(ok = true, rows = rows.mapNotNull(::mapPublicGameRow))
            }
        } catch (e: CloudException.Disabled) {
            PublicGamesResult.DISABLED
        } catch (e: CloudException) {
            PublicGamesResult(ok = false, message = e.message)
        }
    }

    // ------------------------------------------------------------------ 写：唯一出口

    internal suspend fun insertRows(accessToken: String, table: String, rows: List<JsonObject>): Int {
        assertDocsNoCredential(table, rows)
        return http.pgInsert(accessToken, table, rows)
    }

    // ------------------------------------------------------------------ 读：分页

    private suspend fun pagedSelect(
        accessToken: String,
        table: String,
        queryFor: (offset: Int) -> String,
    ): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        var offset = 0
        repeat(MAX_PAGES) {
            val rows = http.pgSelect(accessToken, table, queryFor(offset))
            if (rows.isEmpty()) return out
            out += rows.map { pgRowToMap(it) }
            if (rows.size < PAGE_SIZE) return out
            offset += PAGE_SIZE
        }
        return out
    }

    // ------------------------------------------------------------------ PostgREST 行解析

    private fun pgRowToMap(obj: JsonObject): Map<String, Any?> = obj.map { (k, v) ->
        k to when (v) {
            is JsonNull -> null
            is JsonPrimitive -> when {
                v.isString -> v.content
                v.content == "true" -> true
                v.content == "false" -> false
                else -> v.content.toLongOrNull() ?: v.content.toDoubleOrNull() ?: v.content
            }
            else -> v.toString()
        }
    }.toMap()

    private fun enc(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    // ------------------------------------------------------------------ 行拼装（上行）

    private fun matchRow(m: MatchEntity, uid: String) = buildJsonObject {
        put("cloud_uid", uid)
        put("game_uid", m.gameUid)
        put("play_at", m.playAt)
        put("kill", m.kill)
        put("death", m.death)
        put("assist", m.assist)
        // 🔴 2026-10-14 云侧精简（R10）：云端只收数字态 result_raw（0=FINISHED/1=WIN/2=LOSE/
        //    3=UNFINISHED，官方 f2 语义兼容）；result 文本、raw_kv 原始体、synced_at 一律不再上云
        //    （列已从 migration 008 删除，PostgREST 收到未知键会 400）。本地 Room 仍全量保留。
        put("result_raw", m.resultRaw ?: 0)
        put("schema_version", m.schemaVersion)
    }

    /**
     * 官方权威量（累计时长 / 官方总局数）不落云库——每次同步都从官方现拉、以本地最新一行为准，
     * 上行过去只会多一条随时可能过期的副本（用户裁决 2026-10-11）。
     */
    private fun levelStatRow(s: LevelStatEntity, uid: String) = buildJsonObject {
        put("cloud_uid", uid)
        put("game_uid", s.gameUid)
        put("captured_at", s.capturedAt)
        put("last_play_at", s.lastPlayAt)
        put("is_favorited", s.isFavorited)
    }

    /**
     * 上行只留「这个云账号同步过」的痕迹：昵称/头像一律不落云库——
     * 展示按 UID 现拉 creator/home_info，占位头像（男/女/官方）已内置，云端存了也没人读。
     */
    private fun accountRow(p: ProfileEntity, uid: String) = buildJsonObject {
        put("cloud_uid", uid)
        put("game_uid", p.gameUid)
        put("fetched_at", p.fetchedAt)
    }

    private fun seasonRow(s: SeasonEntity) = buildJsonObject {
        put("season_key", s.seasonKey)
        put("name", s.name)
        put("version_label", s.versionLabel)
        put("prep_start", s.prepStart)
        put("prep_end", s.prepEnd)
        put("play_start", s.playStart)
        put("play_end", s.playEnd)
        put("show_start", s.showStart)
        put("show_end", s.showEnd)
        put("whole_start", s.wholeStart)
        put("whole_end", s.wholeEnd)
        put("ann_id", s.annId)
        put("source", s.source)
        put("parsed_by", s.parsedBy)
        put("captured_at", s.capturedAt)
    }
}

data class CloudSnapshot(
    val ok: Boolean = true,
    val message: String? = null,
    val matches: List<Map<String, Any?>> = emptyList(),
    val levelStats: List<Map<String, Any?>> = emptyList(),
    val seasons: List<Map<String, Any?>> = emptyList(),
) {
    companion object {
        val DISABLED = CloudSnapshot(ok = false, message = CloudBaseGateway.MESSAGE_DISABLED)
    }
}

// ------------------------------------------------------------------ 公开视图行映射（供单测）

/** PostgREST 视图行 → [PublicGameRow]；play_at / game_uid 缺一即整行丢弃（无主键的行落不了库）。 */
internal fun mapPublicGameRow(m: Map<String, Any?>): PublicGameRow? {
    val playAt = (m["play_at"] as? Number)?.toLong() ?: return null
    val uid = m["game_uid"]?.toString() ?: return null
    return PublicGameRow(
        playAt = playAt,
        gameUid = uid,
        resultRaw = (m["result_raw"] as? Number)?.toInt(),
        nickname = textOf(m["nickname"]),
        avatarType = (m["avatar_type"] as? Number)?.toInt(),
        avatarThumbKey = textOf(m["avatar_thumb_key"]),
    )
}

private fun textOf(value: Any?): String? = when (value) {
    null -> null
    is String -> value
    else -> value.toString()
}
