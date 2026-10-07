package com.gimw.arco.data.cloud

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * CloudBase 数据库**命令**拼装（纯函数、零网络、可 JVM 单测）。
 *
 * 形状按文档数据库命令端点 `POST /v1/database/instances/(default)/databases/(default)/commands`
 * 的 MongoDB 风格：`{ "find":"<coll>", "filter":…, "sort":…, "limit":… }` / `{ "insert":…, "documents":[…] }`
 * / `{ "update":…, "updates":[{ "q":…, "u":…, "upsert":true }] }`。
 *
 * 🔴 命令字段的确切接受形状属于规格 §12.5.3「必须现场验证」的范围（本轮缺 SALT，**未验证**）。
 * 因此字段名/外壳全部只在本文件出现一次：现场若要求改名，只改这里，不动网关逻辑。
 */
object CloudCommands {

    /** 升序（§5.6 R3：下行按 `playAt` 升序分页）。 */
    const val SORT_ASC = 1

    /** 单批上限（§4.2.1 上行策略：批量 ≤200 条/批）。 */
    const val MAX_BATCH = 200

    /** 下行分页大小（与上限解耦：分页只影响往返次数，不影响批量写入的 200 约束）。 */
    const val PAGE_SIZE = 100

    /** find：按 filter 取文档，可排序 + 限量 + 偏移（分页）。 */
    fun find(
        collection: String,
        filter: JsonObject,
        sort: JsonObject? = null,
        limit: Int? = null,
        offset: Int? = null,
    ): JsonObject = buildJsonObject {
        put("find", collection)
        put("filter", filter)
        if (sort != null) put("sort", sort)
        if (limit != null) put("limit", limit)
        if (offset != null) put("offset", offset)
    }

    /** insert：整批写入（分批由调用方按 [MAX_BATCH] 负责）。 */
    fun insert(collection: String, docs: List<JsonObject>): JsonObject = buildJsonObject {
        put("insert", collection)
        put("documents", buildJsonArray { docs.forEach { add(it) } })
    }

    /**
     * upsert：按 [filter] 幂等更新或插入（§4.2 各集合都有唯一索引 ⇒ 写入必须幂等）。
     * [replace] 为 true 时整文档替换（不套 `$set`）。
     */
    fun upsert(
        collection: String,
        filter: JsonObject,
        update: JsonObject,
        replace: Boolean = false,
    ): JsonObject = buildJsonObject {
        put("update", collection)
        put("updates", buildJsonArray {
            add(buildJsonObject {
                put("q", filter)
                put(
                    "u",
                    if (replace) update
                    else buildJsonObject { put("\$set", update) }
                )
                put("upsert", true)
            })
        })
    }

    /** 请求体外壳：`{"commands":[…]}`。 */
    fun body(commands: List<JsonObject>): JsonObject = buildJsonObject {
        put("commands", buildJsonArray { commands.forEach { add(it) } })
    }

    // ---------------------------------------------------------------- 字段拼装（唯一出口）

    /**
     * int64 字段：写 EJSON `{"$numberLong":"<v>"}`，把「这是 int64」这个类型信息显式带上
     * （裸数字在文档库里可能被当 double；epoch 秒虽在 2^53 内不会失真，但类型会丢）。
     *
     * 🔴 网关是否接受 `$numberLong` **未经现场验证**（§12.5.3）。所有 int64 都走本函数 ⇒
     * 现场若被拒，把这一行换成 `put(key, value)`（普通 JSON 数字）即可，影响面只有这一处；
     * 读侧 [readLong] 两种形态都能解，换过去不需要再改解析。
     */
    fun JsonObjectBuilder.longField(key: String, value: Long?) {
        put(key, if (value == null) JsonNull else buildJsonObject { put("\$numberLong", value.toString()) })
    }

    /** 可空字符串字段（kotlinx 的 put 已正确处理引号与 JsonNull）。 */
    fun JsonObjectBuilder.stringField(key: String, value: String?) {
        put(key, value)
    }

    /** 可空 int 字段（普通 JSON 数字）。 */
    fun JsonObjectBuilder.intField(key: String, value: Int?) {
        put(key, value)
    }

    /**
     * 读回文档里的 int64：容错三种形态——普通数字、数字字符串、EJSON `{"$numberLong":"…"}`。
     *
     * 之所以要容错：响应字段的确切编码是 §12.5.3 的现场验证项，未验证前不能钉死一种。
     * 解不出（含缺字段/非数字）返回 null，由调用方按「未知」处理——🔴 不猜值。
     */
    fun readLong(element: JsonElement?): Long? = when (element) {
        null, JsonNull -> null
        is JsonPrimitive -> element.content.trim().toLongOrNull()
        is JsonObject -> readLong(element["\$numberLong"])
            ?: readLong(element["\$numberInt"])
            ?: readLong(element["\$numberDouble"])
        else -> null
    }

    /** 读回文档里的字符串：数字也按字符串收（昵称/UID 这类字段网关可能不带引号）。 */
    fun readString(element: JsonElement?): String? = when (element) {
        null, JsonNull -> null
        is JsonPrimitive -> element.content
        else -> null
    }

    /** 读回文档里的 int。 */
    fun readInt(element: JsonElement?): Int? = readLong(element)?.toInt()
}
