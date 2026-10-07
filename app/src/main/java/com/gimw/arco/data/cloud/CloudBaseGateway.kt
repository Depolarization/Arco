package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * CloudBase 网关（规格 §4.2 / §4.2.1 / §5.6 / §12.5）——`CloudGateway` 的真实现。
 *
 * 三条硬约束：
 * 1. 🔴 **没配盐 ⇒ 一个请求都不发**：[CloudException.Disabled] 是正常状态，上行返回 `ok=false` +
 *    固定标识 [MESSAGE_DISABLED]，App 功能完整（§12.5.4 禁止让云成为运行依赖）。
 * 2. 🔴 **写库前唯一出口过白名单**（§4.2.1）：所有文档都只从 [write] 出去，上层绕不过来。
 * 3. 🔴 **每条文档注入 `cloudUid`**：安全规则 `doc.cloudUid == auth.uid` 的判据（§4.2.1）。
 *    认不出 uid ⇒ **拒绝写入**并回 [MESSAGE_NO_CLOUD_UID]，绝不写「归属不明」的文档。
 *
 * token 在本实例内按 gameUid 缓存。refresh token 本期不做——它属于 §12.5.3 现场验证项，
 * 没验证前写「过期自动续」等于写一段跑不通的代码。
 */
class CloudBaseGateway(
    private val http: CloudBaseHttp,
    private val salt: SaltProvider = BuildConfigSaltProvider(),
) : CloudGateway {

    companion object {
        // 集合名（§4.2）。🔴 规格 §12.8 要求魔数收敛进 ArcoConstants，但本任务禁改 domain/**，
        // 故暂列于此 —— 已在线下项里登记，等主代理合并。
        const val COLLECTION_MATCHES = "arco_matches"
        const val COLLECTION_LEVEL_STATS = "arco_level_stats"
        const val COLLECTION_ACCOUNTS = "arco_accounts"
        const val COLLECTION_SEASONS = "arco_seasons"

        /** 云未启用（盐缺失）的固定标识：上层按「未绑定云账号」显示，不当故障。 */
        const val MESSAGE_DISABLED = "cloud_disabled"

        /** 认不出云 uid 的固定标识：宁可不上行，也不写没有归属的文档。 */
        const val MESSAGE_NO_CLOUD_UID = "cloud_uid_unresolved"

        /** 没有可上行内容（不发请求，也不算失败）。 */
        const val MESSAGE_NOTHING_TO_UPLOAD = "nothing_to_upload"

        private const val FIELD_CLOUD_UID = "cloudUid"
        private const val FIELD_GAME_UID = "gameUid"
        private const val FIELD_PLAY_AT = "playAt"

        /** 单次下行分页上限：只防「网关忽略 limit ⇒ 死循环」，不是数据量假设（全量历史优先于体积，§4.2.1）。 */
        const val MAX_PAGES = 1_000

        /**
         * 响应里「文档数组」的候选容器键。🔴 真实形状是 §12.5.3 现场验证项；
         * 认不出容器时 [docsOf] 会把外层对象当文档返回，由上层解析成「字段缺失=null」而不是猜值。
         */
        val DOC_KEYS = listOf("data", "documents", "results", "result", "commands")
    }

    /** (gameUid → 会话)。换账号就重登，避免把 A 账号的 token 用到 B 账号分区上。 */
    private var cached: Pair<String, SigninSession>? = null

    /**
     * 静默登录（§5.6 R2）。🔴 盐不可用时**先于任何 http 调用**抛出，保证 disabled 路径零请求。
     *
     * @throws CloudException.Disabled 盐未配置
     */
    private suspend fun ensureSession(gameUid: String): SigninSession {
        cached?.takeIf { it.first == gameUid }?.let { return it.second }
        if (!salt.available()) throw CloudException.Disabled
        val fresh = http.signin(cloudUsername(gameUid), cloudPassword(salt.salt(), gameUid))
        cached = gameUid to fresh
        return fresh
    }

    /**
     * 上行：`matches` 分批 insert（≤[CloudCommands.MAX_BATCH]），关卡统计与账号元信息各一条。
     * 云不可用/失败都返回 `ok=false`，🔴 不抛（§5.6 铁律 3：云失败不阻塞本地功能）。
     */
    override suspend fun uploadNew(
        matches: List<MatchEntity>,
        levelStat: LevelStatEntity?,
        profile: ProfileEntity?,
    ): CloudUploadResult {
        val gameUid = matches.firstOrNull()?.gameUid ?: profile?.gameUid ?: levelStat?.gameUid
            ?: return CloudUploadResult(ok = true, uploadedMatches = 0, message = MESSAGE_NOTHING_TO_UPLOAD)

        val session = try {
            ensureSession(gameUid)
        } catch (e: CloudException.Disabled) {
            return CloudUploadResult(ok = false, message = MESSAGE_DISABLED)
        } catch (e: CloudException) {
            return CloudUploadResult(ok = false, message = e.message)
        }
        val uid = session.uid
            ?: return CloudUploadResult(ok = false, message = MESSAGE_NO_CLOUD_UID)

        return try {
            var uploaded = 0
            matches.map { matchDoc(it, uid) }.chunked(CloudCommands.MAX_BATCH).forEach { batch ->
                write(session.accessToken, COLLECTION_MATCHES, batch)
                uploaded += batch.size
            }
            levelStat?.let { write(session.accessToken, COLLECTION_LEVEL_STATS, listOf(levelStatDoc(it, uid))) }
            profile?.let { write(session.accessToken, COLLECTION_ACCOUNTS, listOf(accountDoc(it, uid))) }
            CloudUploadResult(ok = true, uploadedMatches = uploaded)
        } catch (e: IllegalStateException) {
            // 白名单拦下（§4.2.1）：🔴 绝不静默上传，也绝不假装成功。
            CloudUploadResult(ok = false, message = e.message)
        } catch (e: CloudException) {
            CloudUploadResult(ok = false, message = e.message)
        }
    }

    /**
     * 下行（§5.6 R3–R5）：只把云端数据取回来，🔴 不做任何本地合并（合并与「只追加不覆盖」是 T5c 的活）。
     *
     * 未启用/失败 ⇒ 返回带 message 的空快照而不抛出（铁律 3：下行失败不阻塞）。
     */
    override suspend fun downloadCloudData(gameUid: String): CloudSnapshot {
        val session = try {
            ensureSession(gameUid)
        } catch (e: CloudException.Disabled) {
            return CloudSnapshot.DISABLED
        } catch (e: CloudException) {
            return CloudSnapshot(ok = false, message = e.message)
        }
        val uid = session.uid
            ?: return CloudSnapshot(ok = false, message = MESSAGE_NO_CLOUD_UID)

        val partition = buildJsonObject {
            put(FIELD_CLOUD_UID, uid)
            put(FIELD_GAME_UID, gameUid)
        }
        val byPlayAtAsc = buildJsonObject { put(FIELD_PLAY_AT, CloudCommands.SORT_ASC) }
        return try {
            CloudSnapshot(
                ok = true,
                matches = pagedFind(session.accessToken, COLLECTION_MATCHES, partition, byPlayAtAsc, ::matchFrom),
                levelStats = pagedFind(session.accessToken, COLLECTION_LEVEL_STATS, partition, byPlayAtAsc, ::levelStatFrom),
                seasons = pagedFind(session.accessToken, COLLECTION_SEASONS, partition, null, ::seasonFrom),
            )
        } catch (e: CloudException) {
            CloudSnapshot(ok = false, message = e.message)
        }
    }

    // ------------------------------------------------------------------ 写：唯一出口

    /** 🔴 写库唯一出口：先过白名单（§4.2.1），再发 insert 命令。 */
    internal suspend fun write(accessToken: String, collection: String, docs: List<JsonObject>) {
        assertDocsNoCredential(collection, docs)
        http.database(accessToken, listOf(CloudCommands.insert(collection, docs)))
    }

    // ------------------------------------------------------------------ 读：分页

    private suspend fun pagedFind(
        accessToken: String,
        collection: String,
        filter: JsonObject,
        sort: JsonObject?,
        parse: (JsonObject) -> Map<String, Any?>,
    ): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        var offset = 0
        repeat(MAX_PAGES) {
            val docs = docsOf(
                http.database(
                    accessToken,
                    listOf(
                        CloudCommands.find(
                            collection = collection,
                            filter = filter,
                            sort = sort,
                            limit = CloudCommands.PAGE_SIZE,
                            offset = offset,
                        )
                    )
                )
            )
            if (docs.isEmpty()) return out
            out += docs.map(parse)
            if (docs.size < CloudCommands.PAGE_SIZE) return out
            offset += CloudCommands.PAGE_SIZE
        }
        return out
    }

    /**
     * 从命令响应里取出文档数组：认容器键，认不出就把对象本身当文档。
     *
     * 🔴 命中容器键时**一律采用它的结果**（包括空数组）：空页必须返回空列表，
     * 否则 `{"data":[]}` 会被当成「一条文档」喂给解析器，下行就变成「云端有一堆 null 记录」。
     */
    private fun docsOf(element: JsonElement): List<JsonObject> {
        if (element is JsonArray) return element.flatMap { docsOf(it) }
        if (element !is JsonObject) return emptyList()
        for (key in DOC_KEYS) {
            val child = element[key] ?: continue
            // 数组容器：命中就采用其结果（含空数组 ⇒ 空列表，分页到此为止）。
            if (child is JsonArray) return docsOf(child)
            // 对象容器：只有真取出文档才下钻，否则继续找下一个键。
            val docs = docsOf(child)
            if (docs.isNotEmpty()) return docs
        }
        return listOf(element)
    }

    // ------------------------------------------------------------------ 文档拼装（上行）

    private fun matchDoc(m: MatchEntity, uid: String) = with(CloudCommands) {
        buildJsonObject {
            put(FIELD_CLOUD_UID, uid)
            put(FIELD_GAME_UID, m.gameUid)
            put("levelId", m.levelId)
            longField(FIELD_PLAY_AT, m.playAt)
            put("kill", m.kill)
            put("death", m.death)
            put("assist", m.assist)
            put("result", m.result)
            put("resultRaw", m.resultRaw)
            put("rawKv", m.rawKv)
            put("schemaVersion", m.schemaVersion)
            longField("syncedAt", m.syncedAt)
        }
    }

    private fun levelStatDoc(s: LevelStatEntity, uid: String) = with(CloudCommands) {
        buildJsonObject {
            put(FIELD_CLOUD_UID, uid)
            put(FIELD_GAME_UID, s.gameUid)
            put("levelId", s.levelId)
            longField("capturedAt", s.capturedAt)
            longField("totalPlaySeconds", s.totalPlaySeconds)
            longField("lastPlayAt", s.lastPlayAt)
            longField("officialTotalMatches", s.officialTotalMatches)
            put("isFavorited", s.isFavorited)
        }
    }

    /**
     * `arco_accounts`（§4.2）：只写**非凭据**元信息。
     * 规格列了 `region`，但 `ProfileEntity` 没有这一列 ⇒ 本地表结构不在本任务权限内，
     * 这里**不编造**该字段（缺失即不写），登记为线下项等主代理裁决。
     * `createdAt`/`updatedAt` 同样不编造：本地只有 `fetchedAt`，真实创建时间要云端生成。
     */
    private fun accountDoc(p: ProfileEntity, uid: String) = with(CloudCommands) {
        buildJsonObject {
            put(FIELD_CLOUD_UID, uid)
            put(FIELD_GAME_UID, p.gameUid)
            put("nickname", p.nickname)
            put("avatarType", p.avatarType)
            put("avatarFullKey", p.avatarFullKey)
            put("avatarThumbKey", p.avatarThumbKey)
            longField("fetchedAt", p.fetchedAt)
        }
    }

    // ------------------------------------------------------------------ 文档解析（下行）
    // 🔴 缺字段一律 null，不猜值（§4.3 规则 4 的同一口径）。合并策略留给 T5c。

    private fun matchFrom(doc: JsonObject): Map<String, Any?> = mapOf(
        FIELD_GAME_UID to CloudCommands.readString(doc[FIELD_GAME_UID]),
        "levelId" to CloudCommands.readString(doc["levelId"]),
        FIELD_PLAY_AT to CloudCommands.readLong(doc[FIELD_PLAY_AT]),
        "kill" to CloudCommands.readInt(doc["kill"]),
        "death" to CloudCommands.readInt(doc["death"]),
        "assist" to CloudCommands.readInt(doc["assist"]),
        "result" to CloudCommands.readString(doc["result"]),
        "resultRaw" to CloudCommands.readInt(doc["resultRaw"]),
        "rawKv" to CloudCommands.readString(doc["rawKv"]),
        "schemaVersion" to CloudCommands.readInt(doc["schemaVersion"]),
    )

    private fun levelStatFrom(doc: JsonObject): Map<String, Any?> = mapOf(
        FIELD_GAME_UID to CloudCommands.readString(doc[FIELD_GAME_UID]),
        "levelId" to CloudCommands.readString(doc["levelId"]),
        "capturedAt" to CloudCommands.readLong(doc["capturedAt"]),
        "totalPlaySeconds" to CloudCommands.readLong(doc["totalPlaySeconds"]),
        "lastPlayAt" to CloudCommands.readLong(doc["lastPlayAt"]),
        "officialTotalMatches" to CloudCommands.readLong(doc["officialTotalMatches"]),
        "isFavorited" to doc["isFavorited"]?.let { CloudCommands.readString(it)?.toBooleanStrictOrNull() },
    )

    private fun seasonFrom(doc: JsonObject): Map<String, Any?> = mapOf(
        "seasonKey" to CloudCommands.readString(doc["seasonKey"]),
        "name" to CloudCommands.readString(doc["name"]),
        "versionLabel" to CloudCommands.readString(doc["versionLabel"]),
        "prepStart" to CloudCommands.readLong(doc["prepStart"]),
        "prepEnd" to CloudCommands.readLong(doc["prepEnd"]),
        "playStart" to CloudCommands.readLong(doc["playStart"]),
        "playEnd" to CloudCommands.readLong(doc["playEnd"]),
        "showStart" to CloudCommands.readLong(doc["showStart"]),
        "showEnd" to CloudCommands.readLong(doc["showEnd"]),
        "wholeStart" to CloudCommands.readLong(doc["wholeStart"]),
        "wholeEnd" to CloudCommands.readLong(doc["wholeEnd"]),
        "annId" to CloudCommands.readLong(doc["annId"]),
        "source" to CloudCommands.readString(doc["source"]),
        "parsedBy" to CloudCommands.readInt(doc["parsedBy"]),
        "capturedAt" to CloudCommands.readLong(doc["capturedAt"]),
    )
}

/**
 * 下行快照：只回答「云端有什么」，🔴 不含任何合并决策（§5.6 三条铁律由 T5c 落地）。
 * [message] == [CloudBaseGateway.MESSAGE_DISABLED] 时上层按「未绑定云账号」显示。
 */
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
