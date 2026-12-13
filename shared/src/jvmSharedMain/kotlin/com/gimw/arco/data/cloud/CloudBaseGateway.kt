package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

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
    /**
     * 🔴 天梯 RPC 走**本类自带**的 OkHttp 调用（`CloudBaseHttp` 只有 insert/select 两条表路，没有 RPC 路），
     * 因此这里自带 baseUrl + client 两条带默认值的构造参数：生产取 Supabase 常量、单测注入 MockWebServer，
     * 既不改既有调用点（全部具名/位置参数都在前两位），也不让单测碰外网。
     */
    private val baseUrl: String = ArcoConstants.SUPABASE_URL,
    private val client: OkHttpClient = CloudBaseHttpImpl.defaultClient(),
) : CloudGateway {

    companion object {
        const val TABLE_MATCHES = "arco_matches"
        const val TABLE_LEVEL_STATS = "arco_level_stats"
        const val TABLE_ACCOUNTS = "arco_accounts"
        const val TABLE_SEASONS = "arco_seasons"
        const val TABLE_PUBLIC_GAMES = "arco_public_games"

        /** 端外天梯四个 RPC（照 TABLE_* 风格集中，URL 拼装处不写字面量）。 */
        const val RPC_SUBMIT_LADDER_SCORE = "arco_submit_ladder_score"
        const val RPC_SUBMIT_FRIEND_REPORTS = "arco_submit_friend_reports"
        const val RPC_SUBMIT_FRIEND_REPORT_DELTA = "arco_submit_friend_report_delta"
        const val RPC_SET_LADDER_VISIBILITY = "arco_set_ladder_visibility"
        const val RPC_LADDER_RANKING = "arco_ladder_ranking"
        const val RPC_GET_LADDER_VISIBILITY = "arco_get_ladder_visibility"
        const val RPC_LADDER_SEASON_STATUS = "arco_ladder_season_status"
        const val MESSAGE_DISABLED = "cloud_disabled"
        const val MESSAGE_NOTHING_TO_UPLOAD = "nothing_to_upload"

        /** 上行分批 & 下行页大小。 */
        const val PAGE_SIZE = 200

        /** R5：level_stats 取最近 N 条（desc 排序 + limit）。 */
        const val LEVEL_STATS_KEEP = 180

        /** 单次下行分页上限：只防「网关忽略 limit ⇒ 死循环」。 */
        const val MAX_PAGES = 1_000

        /** 读榜单页上限：服务端也钳到 [1,100]，客户端先钳一道免得多传无意义的数。 */
        const val LADDER_RANKING_MAX_LIMIT = 100

        private const val TAG = "ArcoCloud"

        private const val JSON_MEDIA_TYPE = "application/json; charset=utf-8"
    }

    private val rpcJson = Json { ignoreUnknownKeys = true; isLenient = true }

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

    /**
     * 🔴 2026-10-31（加固 B2）：**赛季不再上行**。`arco_seasons` 是全体共享的表，写权已收回
     * service_role（服务端 `arco_seasons_client_skip` 触发器会把客户端的 INSERT 静默丢弃）。
     * 赛季由运维在发新赛季时种子；客户端只读（downloadCloudData 的 seasons 分支保留）。
     *
     * 🔴 播种是**开榜的硬前提**，两种失败形状（`arco_submit_ladder_score` 实测语义）：
     *   ① `arco_seasons` 缺该赛季行 ⇒ 上报直接 `RAISE 'ladder: unknown season'` 被拒 ⇒ 该赛季不上榜
     *      （客户端只 `ArcoLog.w`，本地段位页不受影响）；
     *   ② 行在但窗口（`whole_start/whole_end`）没覆盖真实对局时刻 ⇒ 钳位按「窗口内云端局数」统计恒 0
     *      ⇒ 窗口塌成 base ⇒ 云端分**静默**钉在 base，补报也纠正不了。②比①危险，因为没有任何报错。
     *      （待办 T29）
     */
    override suspend fun uploadNew(
        matches: List<MatchEntity>,
        levelStat: LevelStatEntity?,
        profile: ProfileEntity?,
    ): CloudUploadResult {
        val gameUid = matches.firstOrNull()?.gameUid ?: profile?.gameUid ?: levelStat?.gameUid
            ?: return CloudUploadResult(ok = true, uploadedMatches = 0, message = MESSAGE_NOTHING_TO_UPLOAD)

        // 🔴 必须在调用前采样：冷却期的 token() 会**直接重抛旧失败、不发请求**，
        //    这类失败没有真实尝试，不能刷新回执时间（否则切号就出现一条「刚刚」的幽灵失败）。
        val replayedFromCooldown = tokens.isCoolingDown(gameUid)

        return try {
            call(gameUid) { session ->
                var uploaded = 0
                matches.map { matchRow(it, session.uid) }.chunked(PAGE_SIZE).forEach { batch ->
                    uploaded += insertRows(session.jwt, TABLE_MATCHES, batch)
                }
                levelStat?.let { insertRows(session.jwt, TABLE_LEVEL_STATS, listOf(levelStatRow(it, session.uid))) }
                profile?.let { insertRows(session.jwt, TABLE_ACCOUNTS, listOf(accountRow(it, session.uid))) }
                CloudUploadResult(ok = true, uploadedMatches = uploaded)
            }
        } catch (e: CloudException.Disabled) {
            CloudUploadResult(ok = false, message = MESSAGE_DISABLED, code = null)
        } catch (e: IllegalStateException) {
            CloudUploadResult(ok = false, message = e.message, code = null)
        } catch (e: CloudException) {
            CloudUploadResult(
                ok = false,
                message = e.message,
                code = (e as? CloudException.InvalidCredentials)?.code,
                replayed = replayedFromCooldown,
            )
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
                    // 🔴 次序必须带 game_uid 兜底：LIMIT/OFFSET 在 play_at 同秒簇上无稳定顺序 ⇒
                    //    翻页边界可能重复/漏行（同秒同玩正是本视图的核心场景）。
                    "play_at=gte.${enc(fromSec.toString())}&play_at=lte.${enc(toSec.toString())}" +
                        "&order=play_at.asc,game_uid.asc&limit=$PAGE_SIZE&offset=$offset"
                }
                PublicGamesResult(ok = true, rows = rows.mapNotNull(::mapPublicGameRow))
            }
        } catch (e: CloudException.Disabled) {
            PublicGamesResult.DISABLED
        } catch (e: CloudException) {
            PublicGamesResult(ok = false, message = e.message)
        }
    }

    /**
     * 2026-11-14（P0-4，用户批准「完善 peer 信息查询」）：玩家信息对话框打开时的**定向自愈拉取**。
     *
     * 与 [fetchPublicGames]（全窗口所有人）不同，本方法带 `game_uid=eq.` 服务端过滤——
     * PostgREST 直接下推到 `arco_matches` 的归属列，当前体量（数千行）为毫秒级点查，
     * 返回行 0~数条 ⇒ 「打开对话框看谁就查谁」的按需成本 ≈ 0（免费版 API 请求无限）。
     */
    override suspend fun fetchPeerGames(gameUid: String, peerUid: String, fromSec: Long?, limit: Int): PublicGamesResult {
        return try {
            call(gameUid) { session ->
                // 🔴 单请求不翻页：limit 已被调用方钳在 PAGE_SIZE 内 ⇒ 一页即全量，
                //    走 pagedSelect 反而可能在恰好 PAGE_SIZE 行时多发一次空翻页。
                val query = buildString {
                    append("game_uid=eq.").append(enc(peerUid))
                    if (fromSec != null) {
                        // 增量：水位之后的新行（升序；同秒簇次序带 game_uid 兜底，与 fetchPublicGames 同口径）。
                        append("&play_at=gte.").append(enc(fromSec.toString()))
                        append("&order=play_at.asc,game_uid.asc")
                    } else {
                        // 首拉：该玩家最新 limit 局（降序 ⇒ 「最近战绩」必在结果里；次序兜底同理）。
                        append("&order=play_at.desc,game_uid.desc")
                    }
                    append("&limit=").append(limit.coerceIn(1, PAGE_SIZE))
                }
                val rows = http.pgSelect(session.jwt, TABLE_PUBLIC_GAMES, query)
                // 🔴 必须经 [pgRowToMap]（JsonPrimitive → Long/…）再喂 [mapPublicGameRow]：
                //    JsonObject 虽是 Map 子类可直接传，但裸 JsonElement 的 `as? Number` 恒 null ⇒ 行被静默丢弃
                //    （pagedSelect 路径自带这层转换，单请求路径没有——2026-11-14 单测抓到）。
                PublicGamesResult(ok = true, rows = rows.map { pgRowToMap(it) }.mapNotNull(::mapPublicGameRow))
            }
        } catch (e: CloudException.Disabled) {
            PublicGamesResult.DISABLED
        } catch (e: CloudException) {
            PublicGamesResult(ok = false, message = e.message)
        }
    }

    // ------------------------------------------------------------------ 端外天梯（方案 A：客户端自算上报）

    /**
     * 上报本人分数。云侧是幂等 upsert ⇒ 401 换票后重放一次（[call]）也不会写出重复行。
     */
    override suspend fun submitLadderScore(gameUid: String, seasonKey: String, score: Long): Boolean =
        postRpcVoid(
            gameUid,
            RPC_SUBMIT_LADDER_SCORE,
            buildJsonObject {
                put("p_season", seasonKey)
                put("p_score", score)
            },
            "submit ladder score",
        )

    /**
     * 好友数据静默上报（2026-10-28 PII 口径变更获批）。云侧 RPC 覆盖式刷新（先删后插，幂等）⇒
     * 401 换票重放一次也不会产生重复行；空列表 = 清空本报告者该关卡的行（合法语义）。
     */
    override suspend fun submitFriendReports(
        gameUid: String,
        friendUids: List<String>,
    ): Boolean =
        postRpcVoid(
            gameUid,
            RPC_SUBMIT_FRIEND_REPORTS,
            buildJsonObject {
                // 🔴 2026-11-01 用户裁决：不再上报 p_level_id（云端该列是冗余列，已删）。
                //    云侧 RPC 仍保留该形参并给默认值，老客户端继续传也不会报错，只是被忽略。
                put("p_friend_uids", JsonArray(friendUids.map { JsonPrimitive(it) }))
            },
            "submit friend reports",
        )

    /** 差分 RPC 只增删指定行；401 换票重放靠主键 upsert/delete 保持幂等。同样不再传 p_level_id。 */
    override suspend fun submitFriendReportDelta(
        gameUid: String,
        added: List<String>,
        removed: List<String>,
    ): Boolean =
        postRpcVoid(
            gameUid,
            RPC_SUBMIT_FRIEND_REPORT_DELTA,
            buildJsonObject {
                put("p_added", JsonArray(added.map { JsonPrimitive(it) }))
                put("p_removed", JsonArray(removed.map { JsonPrimitive(it) }))
            },
            "submit friend report delta",
        )

    /**
     * 上榜开关（§2.5 可见性专线）：同样幂等（整表置一个 0/1）。
     *
     * 🔴 传 **`Int` 0/1**，不传 Boolean：云侧列已迁 `smallint`，RPC 主版签名 `p_visible smallint`，
     *    `boolean` 兼容重载已按用户裁决删除（客户端在内测，无历史包）。传布尔会被 PostgREST
     *    判「找不到候选函数」（42883/PGRST202）。
     */
    override suspend fun setLadderVisibility(gameUid: String, visible: Int): Boolean =
        postRpcVoid(
            gameUid,
            RPC_SET_LADDER_VISIBILITY,
            buildJsonObject { put("p_visible", visible) },
            "set ladder visibility",
        )

    override suspend fun fetchLadderVisibility(gameUid: String): Pair<String, Boolean>? = try {
        val el = call(gameUid) { token ->
            executeRpc(RPC_GET_LADDER_VISIBILITY, JsonObject(emptyMap()), token.jwt, anonOnly = false)
        }
        val arr = el as? kotlinx.serialization.json.JsonArray
        val row = arr?.firstOrNull() as? kotlinx.serialization.json.JsonObject
        val season = (row?.get("season_key") as? kotlinx.serialization.json.JsonPrimitive)?.content
        val visible = (row?.get("visible") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
        if (season == null || visible == null) null else season to (visible == 1)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ArcoLog.w(TAG, "fetchLadderVisibility failed", e)
        null
    }

    /**
     * 读榜：🔴 **不带用户票**，只带 anon（apikey）头——榜单是公开的（RLS `select=true`），
     * 未登录也得能看。null 参数直接不出现在 body 里（PostgREST 对 RPC 缺参数按默认值填）。
     *
     * 🔴 T2 起失败**抛出**（不再吞成空榜）：网络/状态码 ⇒ [CloudException.Transport]，
     *    响应体非数组（协议变了）⇒ [CloudException.ProtocolChanged]。
     */
    override suspend fun fetchLadderRanking(
        seasonKey: String,
        limit: Int,
        beforeScore: Long?,
        beforeUid: String?,
        includeUid: String?,
    ): List<LadderRow> {
        val body = buildJsonObject {
            put("p_season", seasonKey)
            put("p_limit", limit.coerceIn(1, LADDER_RANKING_MAX_LIMIT))
            beforeScore?.let { put("p_before_score", it) }
            beforeUid?.let { put("p_before_uid", it) }
            includeUid?.let { put("p_include_uid", it) }
        }
        val element = try {
            executeRpc(RPC_LADDER_RANKING, body, jwt = null, anonOnly = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 🔴 T2：失败**必须抛出**——吞成空榜会让「云挂了」在 UI 上伪装成「本赛季暂无排名数据」。
            //    上层 LadderViewModel.fetch 的 catch 分支正是按「网关会抛」设计的。
            ArcoLog.w(TAG, "ladder ranking fetch failed", e)
            throw CloudException.Transport(null)
        }
        return when (element) {
            is JsonArray -> element.mapNotNull { (it as? JsonObject)?.let(::mapLadderRow) }
            // 空榜时 PostgREST 回 `[]`；回非数组 = 协议变了，绝不能当成「没人上榜」。
            else -> throw CloudException.ProtocolChanged("ladder_ranking")
        }
    }

    /**
     * 赛季上榜状态探针（云侧 `arco_ladder_season_status`，只读、anon 可调）。
     *
     * 🔴 失败语义与 [fetchLadderRanking] **相反**：这里是「本地无赛季时的兜底问路」，
     *    兜底功能不许把主链路带崩 ⇒ 任何失败（网络 / 解析 / 无行）一律返回 null，调用方按 null 保守处理。
     */
    override suspend fun fetchLadderSeasonStatus(seasonKey: String?): LadderSeasonStatus? = try {
        val body = buildJsonObject { seasonKey?.let { put("p_season", it) } }
        val element = executeRpc(RPC_LADDER_SEASON_STATUS, body, jwt = null, anonOnly = true)
        // 🔴 2026-10-22（T11-c）：返回 null 的含义收窄为「RPC 成功但没有行」。
        //    网络/HTTP/协议失败一律**抛出**，让调用方能区分「云服务连不上」与「服务端没有这个赛季」——
        //    否则两种情况都退化成空态，又变成「故障伪装成没数据」（T2 的老毛病）。
        val array = element as? JsonArray ?: throw CloudException.ProtocolChanged("ladder_season_status")
        (array.firstOrNull() as? JsonObject)?.let(::mapLadderSeasonStatus)
    } catch (e: CancellationException) {
        throw e
    } catch (e: CloudException) {
        throw e
    } catch (e: Exception) {
        ArcoLog.w(TAG, "ladder season status failed", e)
        throw CloudException.Transport(null)
    }

    /**
     * void 写路的统一壳：**200|204 都算成功**（🔴 2026-10-18 热度 workflow 踩过「只认 200」的坑）。
     * 其余一律吞成 `false` + `ArcoLog.w`——调用方是 best-effort 挂点，异常绝不能冒到同步主链路。
     */
    private suspend fun postRpcVoid(
        gameUid: String,
        rpc: String,
        body: JsonObject,
        what: String,
    ): Boolean = try {
        call(gameUid) { token -> executeRpc(rpc, body, jwt = token.jwt, anonOnly = false) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: CloudException.Disabled) {
        // 没票 = 未登录 / 凭据不可得，正常状态不必 warn（与 uploadNew 的 Disabled 同级处理）。
        ArcoLog.i(TAG, "ladder $what skipped: cloud channel disabled")
        false
    } catch (e: Exception) {
        ArcoLog.w(TAG, "$what failed", e)
        false
    }

    /**
     * `POST {baseUrl}/rest/v1/rpc/{rpc}`。
     *
     * 头与 [CloudBaseHttpImpl.authenticate] 同款：`apikey` + `Accept` + `Content-Type`；
     * [anonOnly]=true（读榜）时**不**带 `Authorization`。
     *
     * 🔴 异常消息脱敏（同 CloudBaseHttpImpl）：不外传 URL / JWT / 响应原文。
     */
    private suspend fun executeRpc(
        rpc: String,
        body: JsonObject,
        jwt: String?,
        anonOnly: Boolean,
    ): JsonElement = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(baseUrl + ArcoConstants.SUPABASE_REST_PREFIX + "/rpc/" + rpc)
            .header("apikey", ArcoConstants.SUPABASE_ANON_KEY)
            .header("Accept", "application/json")
            .header("Content-Type", JSON_MEDIA_TYPE)
        if (!anonOnly && jwt != null) {
            builder.header("Authorization", "Bearer $jwt")
        }
        val request = builder.post(body.toString().toRequestBody(JSON_MEDIA_TYPE.toMediaType())).build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                // 🔴 void RPC 成功 = 204（也有 200）——两者都必须收，否则报成功会被误判成失败。
                if (response.code != 200 && response.code != 204) throw classifyRpcStatus(response.code)
                if (text.isBlank()) JsonObject(emptyMap())
                else runCatching { rpcJson.parseToJsonElement(text) }.getOrElse { JsonObject(emptyMap()) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudException) {
            throw e
        } catch (e: Exception) {
            throw CloudException.Transport(null)
        }
    }

    /** 写路 401/403 归一为 [CloudException.Unauthorized]（换票重放只认这一个信号）。 */
    private fun classifyRpcStatus(status: Int): CloudException = when (status) {
        401, 403 -> CloudException.Unauthorized
        else -> CloudException.Transport(status)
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
        //    3=UNFINISHED，官方 f2 语义兼容）；result 文本、原始 kv、synced_at 一律不上云
        //    （列已从 migration 008 删除，PostgREST 收到未知键会 400）。本地也不再持久化原始 kv。
        put("result_raw", m.resultRaw ?: 0)
        put("schema_version", m.schemaVersion)
    }

    /**
     * 官方权威量（累计时长 / 官方总局数）不落云库——每次同步都从官方现拉、以本地最新一行为准，
     * 上行过去只会多一条随时可能过期的副本（用户裁决 2026-10-11）。
     *
     * 🔴 2026-12-13（`level_stats` 瘦身）：**不再上行 `is_favorited`**。
     *    「该关卡是否被收藏」只用于本地展示，云端没有任何 reader 依赖它；
     *    但它是一个会被 PostgREST 校验的列名——所以**删列是分两步的**：
     *      ① 本版先停止上行（旧版仍在发，列必须保留）；
     *      ② 等 `ARCO_MIN_BUILD=69` + 轮换 JWT 签名密钥生效、旧版云写入被硬拒绝之后，
     *         才 `ALTER TABLE ... DROP COLUMN is_favorited`。
     *    顺序反了会让线上 vc68 云备份直接 400（`CloudBaseGateway.kt` 里未知键 400 的老坑）。
     */
    private fun levelStatRow(s: LevelStatEntity, uid: String) = buildJsonObject {
        put("cloud_uid", uid)
        put("game_uid", s.gameUid)
        put("captured_at", s.capturedAt)
        put("last_play_at", s.lastPlayAt)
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

/**
 * 天梯 RPC 行 → [LadderRow]；`game_uid` / `score` 缺一或类型不对即整行丢弃
 * （主键 / 分数是这一行仅有的意义，残行进不了 UI）。
 *
 * `updated_at` 允许缺失或为 JSON null（服务端 timestamptz 理论上必有，容错不猜值）。
 */
internal fun mapLadderRow(obj: JsonObject): LadderRow? {
    val uid = (obj["game_uid"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: (obj["game_uid"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        ?: return null
    val score = (obj["score"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return null
    val updatedAt = (obj["updated_at"] as? JsonPrimitive)
        ?.takeIf { it.isString || it.content != "null" }
        ?.content
    // v3 新增三列。缺失（旧服务端 / 未上报资料的玩家）一律落空值，由展示层退化，不编造。
    val nickname = (obj["nickname"] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.takeIf { it.isNotBlank() }
        ?: ""
    val avatarType = (obj["avatar_type"] as? JsonPrimitive)?.content?.toIntOrNull()
    val avatarThumbKey = (obj["avatar_thumb_key"] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.takeIf { it.isNotBlank() }
    return LadderRow(
        gameUid = uid,
        score = score,
        updatedAtIso = updatedAt,
        nickname = nickname,
        avatarType = avatarType,
        avatarThumbKey = avatarThumbKey,
    )
}

/**
 * 赛季状态 RPC 行 → [LadderSeasonStatus]；🔴 键是**蛇形**（PostgREST 原样返回 SQL 列名）。
 *
 * `season_found` 缺失或不是布尔 ⇒ 整行判为不可信、返回 null（调用方按「探针失败」保守处理）。
 * 其余字段一律容错：服务端本就允许 `season_name` / `current_season_key` 为 null。
 */
internal fun mapLadderSeasonStatus(obj: JsonObject): LadderSeasonStatus? {
    val found = (obj["season_found"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: return null
    return LadderSeasonStatus(
        requestedKey = jsonTextOrNull(obj["requested_key"]),
        seasonFound = found,
        seasonName = jsonTextOrNull(obj["season_name"]),
        seasonIsOngoing = (obj["season_is_ongoing"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
        visiblePlayers = (obj["visible_players"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L,
        currentSeasonKey = jsonTextOrNull(obj["current_season_key"]),
        currentSeasonName = jsonTextOrNull(obj["current_season_name"]),
    )
}

/** JSON 文本列：`null` / JSON null / 空白一律收成 null；非字符串（数字）取字面量。 */
private fun jsonTextOrNull(element: JsonElement?): String? {
    val primitive = element as? JsonPrimitive ?: return null
    if (!primitive.isString && primitive.content == "null") return null
    return primitive.content.takeIf { it.isNotBlank() }
}
