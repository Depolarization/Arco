package com.gimw.arco.data.gateway

/**
 * levels/game_records 成功响应的解码（纯 JVM，零 android.* 依赖 ⇒ 单测可直接吃真实取证响应）。
 *
 * 🔴 跳层不能少：**顶层 f4 容器 → 容器内 f1 条目**；少了这一跳恒 0 条。
 * 条目内 f1=playAt(秒)、f2=resultRaw（缺省=null，语义层映射成「完成」）、f3=重复 msg=作者自定义 kv
 * （kv 内 f1=键名、f2=当前值；恒有的第三槽 f3="3" 只是常量，不参与任何映射，
 * 但原样留在 [Entry.rawKvFields] 里由调用方序列化进 rawKv —— 未知字段永不丢）。
 *
 * 错误策略：
 * - 无 f4 容器 ⇒ [Result.containerAbsent]=true + 空列表（「从未玩」是合法状态，不是错误）。
 * - 顶层/容器解析失败、容器或条目 wire type 非预期 ⇒ **throw**（禁止吞错返回幻影数据）。
 * - 单条条目畸形（子消息解析失败 / 缺 playAt）⇒ 跳过并计数，经 [onMalformed] 回调可观测；本类不引 Android Log。
 */
object GameRecordsDecoder {

    private const val CONTAINER_FIELD = 4
    private const val ENTRY_FIELD = 1
    private const val ENTRY_PLAY_AT_FIELD = 1
    private const val ENTRY_RESULT_FIELD = 2
    private const val ENTRY_KV_FIELD = 3
    private const val KV_KEY_FIELD = 1
    private const val KV_VALUE_FIELD = 2

    data class DecodedGameRecord(
        val playAt: Long,                      // epoch 秒
        val resultRaw: Int?,                   // null = 记录级 f2 整个缺省
        val kv: List<Pair<String?, String?>>,  // f3 重复：键名 → 当前值
    )

    /** 一条记录 + 每个 kv 子消息的完整原始字段（供调用方做 rawKv JSON）。 */
    data class Entry(
        val record: DecodedGameRecord,
        val rawKvFields: List<List<ProtoCodec.Field>>,
    )

    data class Result(
        val entries: List<Entry>,
        val containerAbsent: Boolean,
        val malformedEntries: Int,
    ) {
        val records: List<DecodedGameRecord> get() = entries.map { it.record }
    }

    /** 原始响应字节入口（单测 / 直连调用方用）。 */
    fun decode(response: ByteArray, onMalformed: (reason: String) -> Unit = {}): Result =
        decode(ProtoCodec.parse(response), onMalformed)

    /** 已解析的顶层字段入口（调用方已 parse 过顶层时免二次解析；解析异常仍由调用方负责包装）。 */
    fun decode(topFields: List<ProtoCodec.Field>, onMalformed: (reason: String) -> Unit): Result {
        val container = topFields.firstOrNull { it.number == CONTAINER_FIELD }
            ?: return Result(entries = emptyList(), containerAbsent = true, malformedEntries = 0)
        if (container.wireType != ProtoCodec.WIRE_LENGTH_DELIMITED) {
            throw ProtoCodec.MalformedProtoException("f$CONTAINER_FIELD 容器 wire type 非预期")
        }
        var malformed = 0
        val entries = ProtoCodec.parse(container.bytesValue)
            .filter { it.number == ENTRY_FIELD }
            .mapNotNull { field ->
                if (field.wireType != ProtoCodec.WIRE_LENGTH_DELIMITED) {
                    malformed++
                    onMalformed("entry wire=${field.wireType}")
                    return@mapNotNull null
                }
                val entryFields = try {
                    ProtoCodec.parse(field.bytesValue)
                } catch (e: ProtoCodec.MalformedProtoException) {
                    malformed++
                    onMalformed("entry len=${field.bytesValue.size} ⇒ ${e.message}")
                    return@mapNotNull null
                }
                val playAt = varintOf(entryFields, ENTRY_PLAY_AT_FIELD)
                if (playAt == null) {
                    malformed++
                    onMalformed("entry len=${field.bytesValue.size} ⇒ play_at_absent")
                    return@mapNotNull null
                }
                val kvMessages = entryFields.filter {
                    it.number == ENTRY_KV_FIELD && it.wireType == ProtoCodec.WIRE_LENGTH_DELIMITED
                }.map { sub ->
                    try {
                        ProtoCodec.parse(sub.bytesValue)
                    } catch (e: ProtoCodec.MalformedProtoException) {
                        onMalformed("kv len=${sub.bytesValue.size} ⇒ ${e.message}")
                        emptyList()
                    }
                }
                Entry(
                    record = DecodedGameRecord(
                        playAt = playAt,
                        resultRaw = varintOf(entryFields, ENTRY_RESULT_FIELD)?.toInt(),
                        kv = kvMessages.map { stringOf(it, KV_KEY_FIELD) to stringOf(it, KV_VALUE_FIELD) },
                    ),
                    rawKvFields = kvMessages,
                )
            }
        return Result(entries = entries, containerAbsent = false, malformedEntries = malformed)
    }

    private fun varintOf(fields: List<ProtoCodec.Field>, number: Int): Long? =
        fields.firstOrNull { it.number == number && it.wireType == ProtoCodec.WIRE_VARINT }?.varintValue

    /** 非可打印（含二进制）一律 null —— 与 OwnRecordsClient 既有口径一致。 */
    private fun stringOf(fields: List<ProtoCodec.Field>, number: Int): String? {
        val bytes = fields.firstOrNull {
            it.number == number && it.wireType == ProtoCodec.WIRE_LENGTH_DELIMITED
        }?.bytesValue ?: return null
        val s = String(bytes, Charsets.UTF_8)
        val printable = s.isNotEmpty() && s.all { ch ->
            !ch.isISOControl() || ch == '\t' || ch == '\n' || ch == '\r'
        } && !s.contains('\uFFFD')
        return if (printable) s else null
    }
}
