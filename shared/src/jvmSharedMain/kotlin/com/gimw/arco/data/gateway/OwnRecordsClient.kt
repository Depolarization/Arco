package com.gimw.arco.data.gateway

import com.gimw.arco.data.auth.UgcCallCredential
import com.gimw.arco.platform.ArcoLog

/**
 * 本人游戏数据只读查询：收藏清单 / 收藏明细、关卡累计时长、逐局流水、E6 创作者主页。
 * 全部经由 [GatewayClient]（官方主机白名单、节流、退避、禁重定向、脱敏），共用同一条网关实例。
 *
 * 🔴 网关失败一律 throw [GatewayClient.GatewayException]，不在本层吞成空页/空列表。
 * 失败分级由同步编排层做。
 */
class OwnRecordsClient(
    credentialProvider: suspend () -> UgcCallCredential?,
    deviceIdProvider: suspend () -> String,
) {

    companion object {
        private const val TAG = "ArcoOwnRecords"

        private const val ERROR_SIGNAL_PREFIX = "UGC_ERROR_"

        private const val PATH_COLLECTION_LIST = "levels/collection/list"
        private const val PATH_PLAY_TIME = "levels/play_time"
        private const val PATH_GAME_RECORDS = "levels/game_records"
        private const val PATH_COLLECTION_TINY_INFO = "levels/collection/tiny_info"
        private const val PATH_CREATOR_HOME_INFO = "creator/home_info"

        /** ① 「我的好友中玩过该关卡」（好友端点调研 §2.1，2026-10-10 实测可用）。 */
        private const val PATH_FRIEND_RATE = "levels/friend_rate"

        // ---- play_time ----
        private const val PLAY_TIME_REQUEST_LEVEL_IDS_FIELD = 1
        private const val PLAY_TIME_REQUEST_LANG_FIELD = 2
        private const val PLAY_TIME_REQUEST_CONTEXT_FIELD = 4
        private const val PLAY_TIME_REQUEST_CONTEXT_CHIP = "Chip"
        private const val PLAY_TIME_REQUEST_LANG = "zh-cn"
        private const val PLAY_TIME_ENTRY_FIELD = 4
        private const val PLAY_TIME_ITEM_FIELD = 1
        private const val PLAY_TIME_ID_FIELD = 1
        private const val PLAY_TIME_NAME_FIELD = 2
        private const val PLAY_TIME_LASTPLAY_FIELD = 4
        private const val PLAY_TIME_SECONDS_FIELD = 5

        // ---- 共享 LevelInfo ----
        private const val LEVELINFO_ID_FIELD = 1
        private const val LEVELINFO_NAME_FIELD = 2
        private const val LEVELINFO_COVER_FIELD = 3
        private const val COVER_URL_FIELD = 2

        // ---- collection/list ----
        private const val CL_BODY_FIELD = 4
        private const val CL_ENTRY_FIELD = 3
        private const val CL_LEVELINFO_FIELD = 1
        private const val CL_COLLECTED_AT_FIELD = 8

        // ---- collection/tiny_info ----
        private const val TI_ENTRY_FIELD = 4
        private const val TI_ITEM_FIELD = 1
        private const val TI_ID_FIELD = 1
        private const val TI_COLLECTED_AT_FIELD = 2

        // ---- game_records（请求形状来自 capture.py:475 实证）----
        private const val GR_LEVEL_ID_FIELD = 1
        private const val GR_MODE_FIELD = 2
        private const val GR_MODE_VALUE = 2L
        private const val GR_LANG_FIELD = 3
        private const val GR_PAGE_REF_FIELD = 5
        private const val GR_BODY_FIELD = 4
    }

    private val gateway = GatewayClient(credentialProvider, deviceIdProvider)

    /**
     * levels/play_time：指定关卡的累计游玩时长 + 最后游玩时刻。
     * 请求形状来自 capture.py:480 实证：f1=packed varint, f2='zh-cn', f4='Chip'。
     * 响应：顶层 f4 容器 → f1 条目；条目 f1=id, f2=name, f3.f2=coverUrl, f4=lastPlay, f5=seconds。
     * 无 f4 容器 = 空列表（从未玩）。
     */
    suspend fun playTime(levelIds: List<Long>): List<PlayTimeEntry> {
        val request = ProtoCodec.Writer()
            .packedVarints(PLAY_TIME_REQUEST_LEVEL_IDS_FIELD, levelIds)
            .string(PLAY_TIME_REQUEST_LANG_FIELD, PLAY_TIME_REQUEST_LANG)
            .string(PLAY_TIME_REQUEST_CONTEXT_FIELD, PLAY_TIME_REQUEST_CONTEXT_CHIP)
            .toByteArray()
        val response = gateway.postProto(PATH_PLAY_TIME, request)
        val top = parseResponse(response)
        ensureNoErrorSignal(top)
        val containerFields = parseContainer(bytesOf(top, PLAY_TIME_ENTRY_FIELD), PATH_PLAY_TIME, PLAY_TIME_ENTRY_FIELD)
        val fetchedAt = System.currentTimeMillis()
        return repeatedMessages(containerFields, PLAY_TIME_ITEM_FIELD).mapNotNull { entry ->
            val levelId = varintOf(entry, PLAY_TIME_ID_FIELD) ?: return@mapNotNull null
            PlayTimeEntry(
                levelId = levelId,
                name = printableStrOf(entry, PLAY_TIME_NAME_FIELD),
                coverUrl = coverUrlOf(entry),
                lastPlayAtUnixSec = varintOf(entry, PLAY_TIME_LASTPLAY_FIELD),
                totalPlaySeconds = varintOf(entry, PLAY_TIME_SECONDS_FIELD),
                fetchedAtMs = fetchedAt,
            )
        }
    }

    /**
     * levels/collection/tiny_info：收藏清单（id + 收藏时刻）。请求空 body。
     * 响应 f4 容器 → f1 条目：f1=id, f2=collectedAt。
     */
    suspend fun collectionTinyInfo(): List<FavoriteEntry> {
        val response = gateway.postProto(PATH_COLLECTION_TINY_INFO, ProtoCodec.Writer().toByteArray())
        val top = parseResponse(response)
        ensureNoErrorSignal(top)
        val containerFields = parseContainer(
            bytesOf(top, TI_ENTRY_FIELD), PATH_COLLECTION_TINY_INFO, TI_ENTRY_FIELD
        )
        return repeatedMessages(containerFields, TI_ITEM_FIELD).mapNotNull { entry ->
            val levelId = varintOf(entry, TI_ID_FIELD) ?: return@mapNotNull null
            FavoriteEntry(
                levelId = levelId,
                collectedAtUnixSec = varintOf(entry, TI_COLLECTED_AT_FIELD),
            )
        }
    }

    /**
     * levels/collection/list：收藏明细（关卡快照 + 收藏时刻）。请求空 body。
     * 响应 f4 容器 → f3 条目数组：条目 f1=LevelInfo(f1=id,f2=name,f3.f2=coverUrl), 外层 f8=collectedAt。
     */
    suspend fun collectionList(): List<CollectedLevel> {
        val response = gateway.postProto(PATH_COLLECTION_LIST, ProtoCodec.Writer().toByteArray())
        val top = parseResponse(response)
        ensureNoErrorSignal(top)
        val bodyFields = parseContainer(bytesOf(top, CL_BODY_FIELD), PATH_COLLECTION_LIST, CL_BODY_FIELD)
        return repeatedMessages(bodyFields, CL_ENTRY_FIELD).mapNotNull { entry ->
            val liBytes = bytesOf(entry, CL_LEVELINFO_FIELD) ?: return@mapNotNull null
            val li = safeParseEntry(liBytes)
            val levelId = varintOf(li, LEVELINFO_ID_FIELD) ?: return@mapNotNull null
            CollectedLevel(
                levelId = levelId,
                name = printableStrOf(li, LEVELINFO_NAME_FIELD),
                coverUrl = coverUrlOf(li),
                collectedAtUnixSec = varintOf(entry, CL_COLLECTED_AT_FIELD),
            )
        }
    }

    /**
     * levels/game_records：指定关卡的逐局流水。
     * 🔴 请求用 capture.py:475 的实证形状（GIMW 旧形状从未经真机扫码验证）：
     *   Writer().varint(1, levelId.toLong()).varint(2, 2L).string(3, "zh-cn").string(5, "1/$levelId")
     * 🔴 网关失败一律 throw GatewayException（不在本层吞成空页）。
     * 结构解析（f4 容器 → f1 条目 → f3 kv）委托给纯 JVM 的 [GameRecordsDecoder]；
     * 本层只保留 Android Log 信号（container_absent / entry_malformed）与 kv 语义映射。
     * hasMore 恒 null；page 固定 1。
     */
    suspend fun gameRecords(levelId: String): GameRecordPage {
        val request = ProtoCodec.Writer()
            .varint(GR_LEVEL_ID_FIELD, levelId.toLong())
            .varint(GR_MODE_FIELD, GR_MODE_VALUE)
            .string(GR_LANG_FIELD, "zh-cn")
            .string(GR_PAGE_REF_FIELD, "1/$levelId")
            .toByteArray()
        val response = gateway.postProto(PATH_GAME_RECORDS, request)
        val fields = parseResponse(response)
        ensureNoErrorSignal(fields)
        val decoded = try {
            GameRecordsDecoder.decode(fields) { reason ->
                ArcoLog.w(TAG, "entry_malformed ⇒ 跳过该条目（$reason）")
            }
        } catch (e: ProtoCodec.MalformedProtoException) {
            throw GatewayClient.GatewayException(
                "响应容器解析失败 endpoint=$PATH_GAME_RECORDS field=$GR_BODY_FIELD（脱敏，不含响应内容）", e
            )
        }
        if (decoded.containerAbsent) {
            ArcoLog.w(TAG, "container_absent endpoint=$PATH_GAME_RECORDS field=$GR_BODY_FIELD ⇒ 按 0 条处理")
        }
        val records = decoded.records.map { record ->
            GameRecord(
                playAtUnixSec = record.playAt,
                resultRaw = record.resultRaw,
                kv = record.kv.map { (key, value) -> KvEntry(key = key, value = value) },
            )
        }
        return GameRecordPage(
            levelId = levelId,
            page = 1,
            records = records,
            hasMore = null,
            note = null,
        )
    }

    /**
     * E6 creator/home_info：创作者主页信息。
     * 请求（probe_avatar8.py:29）：Writer().varint(1, gameUid).string(2, "zh-cn")。
     * 响应（probe_avatar8.py:33-45）：顶层 f4 msg 内：
     *   f3(string)=nickname；f4(msg) 头像块：f1(varint)=avatarType, f4(string)=avatarFullKey,
     *   f5(string)=avatarThumbKey。顶层 f1 若回显则记入 gameUid。
     * 任一字段缺失置 null，不抛（装饰性数据）；网关失败仍 throw。
     */
    suspend fun creatorHomeInfo(gameUid: Long): CreatorHomeInfo {
        val request = ProtoCodec.Writer()
            .varint(1, gameUid)
            .string(2, "zh-cn")
            .toByteArray()
        val response = gateway.postProto(PATH_CREATOR_HOME_INFO, request)
        val top = parseResponse(response)
        ensureNoErrorSignal(top)
        val topGameUid = varintOf(top, 1)
        val f4Bytes = bytesOf(top, 4) ?: return CreatorHomeInfo(
            gameUid = topGameUid,
            nickname = null,
            avatarType = null,
            avatarFullKey = null,
            avatarThumbKey = null,
        )
        val f4Fields = safeParseEntry(f4Bytes)
        val nickname = printableStrOf(f4Fields, 3)
        val avatarBytes = bytesOf(f4Fields, 4)
        var avatarType: Int? = null
        var avatarFullKey: String? = null
        var avatarThumbKey: String? = null
        if (avatarBytes != null) {
            val avatarFields = safeParseEntry(avatarBytes)
            avatarType = varintOf(avatarFields, 1)?.toInt()
            avatarFullKey = printableStrOf(avatarFields, 4)
            avatarThumbKey = printableStrOf(avatarFields, 5)
        }
        return CreatorHomeInfo(
            gameUid = topGameUid,
            nickname = nickname,
            avatarType = avatarType,
            avatarFullKey = avatarFullKey,
            avatarThumbKey = avatarThumbKey,
        )
    }

    /**
     * ① friend_rate：「**我的好友中玩过该关卡**」的 uid 列表（好友端点调研 2026-10-10 首测；
     * 2026-10-29 双账号交叉复测，参数与结构见该文档 §2.0）。
     *
     * 请求（protobuf，POST；2026-10-29 请求矩阵实测）：
     * - `f1 = level_id`（varint）——**唯一真正选择关卡的字段**；只发 f1 与完整三字段结果逐字节一致。
     * - `f2 = "zh-cn"`（string）——可选，省略不影响好友列表。
     * - `f4 = level_id`（varint）——可选且**被服务端忽略**：省略、或填别的关卡 id，列表都只随 f1 变化。
     * - 无翻页参数（f4=1/2、仿 ② 的 f5/f7 全部无效，返回同一组 uid）。
     *
     * 响应（2026-10-29 双账号实测，结构与首测一致）：
     * - 顶层 `f2 = "success"` 状态串 + 顶层 `f4(len)` 好友容器；**无好友时 f4 长度 = 0**（11 字节响应）。
     * - 容器内每条 = `f1(msg){ f1(msg){ f1(varint)=uid }, f2(varint)=标记 }`；标记语义未定，不消费。
     * - 🔴 条目**顺序每次请求都可能不同**（同一关卡连续 3 次拉取：字节 sha 三次不同，uid 集合与
     *   每个 uid 的标记完全一致）⇒ 解析结果必须与顺序无关，不得对响应字节做缓存/哈希比较。
     * - 失败信封：HTTP 200 + `f1=负 retcode` + `f2=中文消息` + `f6="UGC_ERROR_*"`；缺 f1 时实测
     *   `UGC_ERROR_INVALID_PARAM`（由 [ensureNoErrorSignal] 拦截）。
     *
     * 用途：好友关系拓扑上报（ARCO-好友关系拓扑-可行性报告 §4，PII 口径变更 2026-10-28 获批）。
     * 解析失败 / 顶层无 f4 容器 ⇒ 抛 [GatewayClient.GatewayException]（调用方按 best-effort 静默降级，
     * **绝不上报空列表**——云侧 RPC 是覆盖式刷新，空列表会清空该关卡已有行）。
     * [expectedUid] 把官方请求绑定到本轮同步账号，防止切号后拿新账号好友写入旧账号快照。
     */
    suspend fun friendRate(levelId: Long, expectedUid: String): List<Long> {
        val request = ProtoCodec.Writer()
            .varint(1, levelId)
            .string(2, "zh-cn")
            .varint(4, levelId)
            .toByteArray()
        val response = gateway.postProto(PATH_FRIEND_RATE, request, expectedUid)
        // 🔴 与本类其余端点同纪律：网关失败回 HTTP 200 + 顶层 UGC_ERROR_* 可打印串，
        //    不查就会把错误响应解析成空列表 ⇒ 覆盖式上报会把云端好友行静默清空（复审阻断项）。
        val top = parseResponse(response)
        ensureNoErrorSignal(top)
        return parseFriendRate(response) ?: throw GatewayClient.GatewayException(
            "friend_rate 响应缺少顶层 f4 容器（结构不可识别 ⇒ 按失败处理，不上报空列表）"
        )
    }

    // ---------------------------------------------------------------- internal

    private fun parseResponse(response: ByteArray): List<ProtoCodec.Field> = try {
        ProtoCodec.parse(response)
    } catch (e: ProtoCodec.MalformedProtoException) {
        throw GatewayClient.GatewayException("响应解析失败（脱敏）", e)
    }

    private fun parseContainer(bytes: ByteArray?, endpoint: String, fieldNumber: Int): List<ProtoCodec.Field> {
        if (bytes == null) {
            ArcoLog.w(TAG, "container_absent endpoint=$endpoint field=$fieldNumber ⇒ 按 0 条处理")
            return emptyList()
        }
        return try {
            ProtoCodec.parse(bytes)
        } catch (e: ProtoCodec.MalformedProtoException) {
            throw GatewayClient.GatewayException(
                "响应容器解析失败 endpoint=$endpoint field=$fieldNumber（脱敏，不含响应内容）", e
            )
        }
    }

    private fun safeParseEntry(bytes: ByteArray): List<ProtoCodec.Field> = try {
        ProtoCodec.parse(bytes)
    } catch (e: ProtoCodec.MalformedProtoException) {
        ArcoLog.w(TAG, "entry_malformed ⇒ 跳过该条目（len=${bytes.size}，原因=${e.message}）")
        emptyList()
    }

    private fun ensureNoErrorSignal(fields: List<ProtoCodec.Field>) {
        for (f in fields) {
            if (f.wireType != ProtoCodec.WIRE_LENGTH_DELIMITED) continue
            val s = printableStringOf(f.bytesValue) ?: continue
            if (s.startsWith(ERROR_SIGNAL_PREFIX)) {
                ArcoLog.w(TAG, "ugc_error_signal=$s")
                throw GatewayClient.GatewayException(
                    "网关返回错误信号 $s（语义未定；可能为凭据失效或权益不足）"
                )
            }
        }
    }

    private fun printableStringOf(bytes: ByteArray): String? {
        val s = String(bytes, Charsets.UTF_8)
        val printable = s.isNotEmpty() && s.all { ch ->
            !ch.isISOControl() || ch == '\t' || ch == '\n' || ch == '\r'
        } && !s.contains(0xFFFD.toChar())
        return if (printable) s else null
    }

    private fun varintOf(fields: List<ProtoCodec.Field>, number: Int): Long? =
        fields.firstOrNull { it.number == number && it.wireType == ProtoCodec.WIRE_VARINT }?.varintValue

    private fun bytesOf(fields: List<ProtoCodec.Field>, number: Int): ByteArray? =
        fields.firstOrNull { it.number == number && it.wireType == ProtoCodec.WIRE_LENGTH_DELIMITED }?.bytesValue

    private fun printableStrOf(fields: List<ProtoCodec.Field>, number: Int): String? {
        val bytes = bytesOf(fields, number) ?: return null
        val s = String(bytes, Charsets.UTF_8)
        val printable = s.isNotEmpty() && s.all { ch ->
            !ch.isISOControl() || ch == '\t' || ch == '\n' || ch == '\r'
        } && !s.contains('\uFFFD')
        return if (printable) s else null
    }

    private fun repeatedMessages(fields: List<ProtoCodec.Field>, number: Int): List<List<ProtoCodec.Field>> =
        fields.filter { it.number == number && it.wireType == ProtoCodec.WIRE_LENGTH_DELIMITED }
            .map { safeParseEntry(it.bytesValue) }

    private fun coverUrlOf(levelInfoFields: List<ProtoCodec.Field>): String? {
        val cover = bytesOf(levelInfoFields, LEVELINFO_COVER_FIELD) ?: return null
        return printableStrOf(safeParseEntry(cover), COVER_URL_FIELD)
    }

}

/**
 * ① friend_rate 响应解析（纯函数，供单测）。
 *
 * 真实结构（2026-10-10 首测、2026-10-29 账号 261/277 双端交叉复测完全一致）：
 * ```
 * 顶层 f2 = "success"（状态消息，忽略）
 * 顶层 f4(len) = 好友列表容器（无好友时长度 = 0；**缺失 = 结构不可识别**）
 *   容器内每条好友 = f1(msg){ f1(msg){ f1(varint)=uid }, f2(varint)=标记 }   // 标记语义未定，不消费
 * ```
 *
 * 不变式（双账号 × 多关卡 × 连续拉取实证）：
 * - 顶层必有 f4 容器（11 字节空响应 = `f2="success"` + `f4` 长度 0）；
 * - 容器内条目是 f1(len)；uid 是条目内 f1(len) 下的 f1 varint；
 * - 其它字段一律按 wire 类型跳过，未知字段不得中断解析。
 *
 * 易变项（不得当成「格式变化」）：
 * - **条目顺序每次请求随机**：同一关卡连续 3 次拉取字节 sha 三次不同，uid 集合与每个 uid 的标记
 *   完全一致（2026-10-29 261 实证）；
 * - 条目数随好友关系变化（10-10 19 人 → 10-29 18 人，仅少 1 人，标记无变化）；
 * - 每个 uid 的 f2 标记跨请求/跨周稳定，但语义仍未定。
 *
 * 🔴 2026-10-29 更正留痕：此前「响应格式已变更 / f14 SGROUP / 每个好友一条顶层消息 / 形态 B」
 * 的诊断**作废**——那是截断 hex 打印的手工对齐错误 + 临时探针 `fields()` 不推进 wire-2 body 的假象。
 * 不得再按该假象放宽解析（旧的「任意顶层 f1 varint 也算 uid」分支已随之删除）。
 *
 * @return 好友 uid（wire 顺序，调用方不得依赖顺序）；**找不到顶层 f4 容器返回 null**
 *         （结构不可识别 ⇒ 调用方按失败处理，不得当成空列表上报）；容器存在但为空 ⇒ 空列表。
 */
private const val FRIEND_RATE_BODY_FIELD = 4
private const val FRIEND_RATE_MAX_DEPTH = 6

internal fun parseFriendRate(bytes: ByteArray): List<Long>? {
    val body = topLevelFieldRange(bytes, FRIEND_RATE_BODY_FIELD) ?: return null
    val uids = ArrayList<Long>()
    walkFriendStream(bytes, body.first, body.second, 1, uids)
    return uids
}

/**
 * 顶层字段遍历，返回指定编号的 length-delimited 字段 body 区间 `[start, end)`。
 * 结构坏（坏 tag / 非法 wire / 长度越界）或没有该字段 ⇒ null。
 */
private fun topLevelFieldRange(bytes: ByteArray, number: Int): Pair<Int, Int>? {
    var i = 0
    while (i < bytes.size) {
        val tag = readVarintAt(bytes, i, bytes.size) ?: return null
        val field = (tag.first ushr 3).toInt()
        val wire = (tag.first and 0x7L).toInt()
        when (wire) {
            0 -> {
                val v = readVarintAt(bytes, tag.second, bytes.size) ?: return null
                i = v.second
            }
            1 -> i = tag.second + 8
            5 -> i = tag.second + 4
            2 -> {
                val len = readVarintAt(bytes, tag.second, bytes.size) ?: return null
                if (len.first < 0L || len.first > bytes.size - len.second) return null
                val end = len.second + len.first.toInt()
                if (field == number) return len.second to end
                i = end
            }
            else -> return null
        }
    }
    return null
}

private fun walkFriendStream(bytes: ByteArray, start: Int, end: Int, depth: Int, uids: MutableList<Long>) {
    if (depth > FRIEND_RATE_MAX_DEPTH) return
    var i = start
    while (i < end) {
        val tag = readVarintAt(bytes, i, end)
        if (tag == null) {
            i += 1  // 坏 tag（截断）：跳 1 字节重同步
            continue
        }
        val number = (tag.first ushr 3).toInt()
        val wire = (tag.first and 0x7L).toInt()
        if (wire > 5) {
            i += 1  // 非法 wire（消息边界标记）：跳 1 字节重同步
            continue
        }
        when {
            // uid：条目链上的 f1 varint（>0 守卫防把填充字节当 uid）。
            number == 1 && wire == 0 -> {
                val v = readVarintAt(bytes, tag.second, end)
                if (v == null) {
                    i = tag.second + 1
                    continue
                }
                if (v.first > 0) uids.add(v.first)
                i = v.second
            }
            number == 1 && wire == 2 -> {
                // f1(len)：好友条目 + 条目内的 f1 消息 —— 下潜收 uid。
                val len = readVarintAt(bytes, tag.second, end)
                if (len == null || len.first <= 0L || len.first > end - len.second) {
                    i = tag.second + 1
                    continue
                }
                walkFriendStream(bytes, len.second, len.second + len.first.toInt(), depth + 1, uids)
                i = len.second + len.first.toInt()
            }
            wire == 2 -> {
                // 其余 length-delimited 字段：按长度跳过，不得截断遍历。
                val len = readVarintAt(bytes, tag.second, end)
                i = if (len == null || len.first < 0L || len.first > end - len.second) {
                    tag.second + 1
                } else {
                    len.second + len.first.toInt()
                }
            }
            wire == 0 -> {
                val v = readVarintAt(bytes, tag.second, end)
                i = if (v == null) tag.second + 1 else v.second
            }
            wire == 1 -> i = tag.second + 8
            wire == 5 -> i = tag.second + 4
            else -> i = tag.second + 1  // wire 3/4 等：跳过 tag 字节重同步
        }
    }
}

private fun readVarintAt(bytes: ByteArray, i: Int, end: Int): Pair<Long, Int>? {
    var v = 0L
    var shift = 0
    var j = i
    while (j < end) {
        val b = bytes[j].toInt() and 0xFF
        j++
        v = v or ((b and 0x7F).toLong() shl shift)
        if (b and 0x80 == 0) return v to j
        shift += 7
        if (shift > 63) return null
    }
    return null
}
