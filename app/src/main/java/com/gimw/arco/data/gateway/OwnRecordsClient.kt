package com.gimw.arco.data.gateway

import android.util.Log
import com.gimw.arco.data.auth.UgcCallCredential
import org.json.JSONArray
import org.json.JSONObject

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
        private const val GR_ITEM_FIELD = 1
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
     * 成功响应：f4 容器 → f1 条目：f1=playAt, f2=resultRaw, f3 重复 msg=自定义 kv。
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
        val bodyFields = parseContainer(bytesOf(fields, GR_BODY_FIELD), PATH_GAME_RECORDS, GR_BODY_FIELD)
        val entries = bodyFields.filter {
            it.number == GR_ITEM_FIELD && it.wireType == ProtoCodec.WIRE_LENGTH_DELIMITED
        }
        val records = ArrayList<GameRecord>()
        for (entry in entries) {
            val sub = safeParseEntry(entry.bytesValue)
            val playAtUnixSec = varintOf(sub, 1)
            val resultRaw = varintOf(sub, 2)?.toInt()
            val kvEntries = ArrayList<RawKvEntry>()
            val rawKvArray = JSONArray()
            for (f3Field in sub.filter { it.number == 3 && it.wireType == ProtoCodec.WIRE_LENGTH_DELIMITED }) {
                val f3Sub = safeParseEntry(f3Field.bytesValue)
                val key = printableStrOf(f3Sub, 1)
                val value = printableStrOf(f3Sub, 2)
                kvEntries.add(RawKvEntry(key = key, value = value))
                rawKvArray.put(fieldsToJson(f3Sub))
            }
            records.add(
                GameRecord(
                    playAtUnixSec = playAtUnixSec,
                    resultRaw = resultRaw,
                    kv = kvEntries,
                    rawKvJson = rawKvArray.toString(),
                ),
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

    // ---------------------------------------------------------------- internal

    private fun parseResponse(response: ByteArray): List<ProtoCodec.Field> = try {
        ProtoCodec.parse(response)
    } catch (e: ProtoCodec.MalformedProtoException) {
        throw GatewayClient.GatewayException("响应解析失败（脱敏）", e)
    }

    private fun parseContainer(bytes: ByteArray?, endpoint: String, fieldNumber: Int): List<ProtoCodec.Field> {
        if (bytes == null) {
            Log.w(TAG, "container_absent endpoint=$endpoint field=$fieldNumber ⇒ 按 0 条处理")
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
        Log.w(TAG, "entry_malformed ⇒ 跳过该条目（len=${bytes.size}，原因=${e.message}）")
        emptyList()
    }

    private fun ensureNoErrorSignal(fields: List<ProtoCodec.Field>) {
        for (f in fields) {
            if (f.wireType != ProtoCodec.WIRE_LENGTH_DELIMITED) continue
            val s = printableStringOf(f.bytesValue) ?: continue
            if (s.startsWith(ERROR_SIGNAL_PREFIX)) {
                Log.w(TAG, "ugc_error_signal=$s")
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

    /**
     * 把一个 Field 列表序列化成 JSON 对象 {"f<n>": <string|number>}。
     * 字符串字段按 UTF-8，varint 按数值；f3="3" 与未知字段都保留。
     */
    private fun fieldsToJson(fields: List<ProtoCodec.Field>): JSONObject {
        val obj = JSONObject()
        for (f in fields) {
            val key = "f${f.number}"
            when (f.wireType) {
                ProtoCodec.WIRE_VARINT -> obj.put(key, f.varintValue)
                ProtoCodec.WIRE_LENGTH_DELIMITED -> {
                    val s = printableStringOf(f.bytesValue)
                    if (s != null) {
                        obj.put(key, s)
                    } else {
                        // 未知二进制字段也不许丢：Base64 原样保留（前缀 b64: 以便识别）
                        obj.put(
                            key,
                            "b64:" + android.util.Base64.encodeToString(
                                f.bytesValue, android.util.Base64.NO_WRAP
                            ),
                        )
                    }
                }
                ProtoCodec.WIRE_FIXED64 -> obj.put(key, f.fixedValue)
                ProtoCodec.WIRE_FIXED32 -> obj.put(key, f.fixedValue)
            }
        }
        return obj
    }
}
