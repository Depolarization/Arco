package com.gimw.arco.data.cloud

import kotlinx.serialization.json.JsonObject

/**
 * 上行前字段白名单校验（规格 §4.2.1，强制）——防「凭据被顺手写进云」。
 *
 * 🔴 只放在**云封装层的唯一出口**（本包）：UI 与 repo 层拿不到写云通道，因此绕不过这里。
 * 命中黑名单字段直接抛，**绝不静默上传**。
 *
 * 注意 B11：本文件的黑名单是**功能代码**（规格逐字要求），不是「注释里举例禁止词」；
 * 描述这些字段时，别处请引用 §4.2.1 而不是把字段名再抄一遍。
 */

/** §4.2.1 逐字照抄，改动要走主代理 + 规格版本。 */
private val FORBIDDEN_KEY_PATTERN =
    Regex("(?i).*(stoken|cookie_?token|ltoken|auth_?key|ugc_?token|device_?id|password|ticket).*")

/** 单个 key 是否疑似凭据字段。 */
fun isForbiddenKey(key: String): Boolean = FORBIDDEN_KEY_PATTERN.matches(key)

/** Map 形态的文档（repo/上层手写的 doc）；命中即 [IllegalStateException]。 */
fun assertNoCredential(collection: String, doc: Map<String, Any?>) {
    doc.keys.forEach { k ->
        check(!isForbiddenKey(k)) { "上行被拒：疑似凭据字段 $k（集合=$collection）" }
    }
}

/** [JsonObject] 形态的文档：云封装层内部实际使用的出口。 */
fun assertNoCredential(collection: String, doc: JsonObject) {
    doc.keys.forEach { k ->
        check(!isForbiddenKey(k)) { "上行被拒：疑似凭据字段 $k（集合=$collection）" }
    }
}

/** 整批文档：任何一条命中都拒。 */
fun assertDocsNoCredential(collection: String, docs: List<JsonObject>) {
    docs.forEach { assertNoCredential(collection, it) }
}
