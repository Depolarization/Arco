package com.gimw.arco.data.heat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * 热度字段的纯解析（无 Context / 无网络 / 无 Room，便于 JVM 单测）。
 *
 * 🔴 信封解析走 kotlinx.serialization（工程已依赖：app/build.gradle.kts:115，
 * 云侧 CloudBaseHttpImpl 同样用它），**不用 org.json**：
 * org.json 在 JVM 单测里是 android.jar 的 not-mocked 桩，`JSONObject(...)` 直接抛 ⇒
 * 解析路径没法被单测覆盖（2026-10-15 实测：HeatParserTest raw* 三条全红）。
 *
 * 🔴 诚实性优先：官方口径里「没有数据」是显式字面量 `--`（2026-10-15 实测），
 * 一律解析成 null；绝不补 0、绝不补空串冒充——否则趋势图会把「未知」画成「热度为 0」。
 */
object HeatParser {

    /** 官方无数据时的字面量占位（`hot_score` / `good_rate` 都用它）。 */
    private const val NO_DATA = "--"

    /** `"2860"` → 2860；`"--"` / null / 空串 / 含非数字字符 → null。 */
    fun parseHotScore(raw: String?): Int? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it != NO_DATA } ?: return null
        if (!text.isPureDigits()) return null
        return text.toIntOrNull()
    }

    /** `"68%"` → 68.0；`"68.5%"` → 68.5；`"--"` / null / 无 `%` 号 / 百分号前非数字 → null。 */
    fun parseGoodRate(raw: String?): Double? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it != NO_DATA } ?: return null
        if (!text.endsWith('%')) return null
        val number = text.dropLast(1).trim()
        if (!number.isPlainDecimal()) return null
        return number.toDoubleOrNull()
    }

    /**
     * `level/full/info`（agg_req_list = `level_detail`）响应里的 `hot_score` 原始字符串。
     *
     * 真实信封（2026-10-15 免登录实测）：
     * `data.resp_map.level_detail.data.level_detail_response.level_info.hot_score`
     */
    fun rawHotFrom(json: String): String? = rawLevelInfoField(json, "hot_score")

    /** 同上路径的 `good_rate`。 */
    fun rawGoodFrom(json: String): String? = rawLevelInfoField(json, "good_rate")

    // ------------------------------------------------------------------ 内部

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun rawLevelInfoField(jsonText: String?, key: String): String? {
        if (jsonText.isNullOrEmpty()) return null
        val root = runCatching { this.json.parseToJsonElement(jsonText) }.getOrNull()
            as? JsonObject ?: return null
        val levelInfo = root.obj("data")?.obj("resp_map")?.obj("level_detail")
            ?.obj("data")?.obj("level_detail_response")?.obj("level_info") ?: return null
        // 缺键 / JSON null / 对象数组 ⇒ null（不拿空串冒充取值成功）。
        val value = levelInfo[key] as? JsonPrimitive ?: return null
        return if (value is JsonNull) null else value.content
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun String.isPureDigits(): Boolean = isNotEmpty() && all { it.isDigit() }

    /** 只接受 `68` / `68.5` 这种无符号、无指数的十进制数（`"68%%"`、`".5%"`、`"1e3%"` 一律拒）。 */
    private fun String.isPlainDecimal(): Boolean {
        if (isEmpty()) return false
        val parts = split('.')
        if (parts.size > 2) return false
        if (parts.any { !it.isPureDigits() }) return false
        return true
    }
}
