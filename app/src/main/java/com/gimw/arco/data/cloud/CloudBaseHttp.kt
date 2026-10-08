package com.gimw.arco.data.cloud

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
import java.util.concurrent.TimeUnit

/**
 * CloudBase 网关 HTTP 层。**接口 + 实现分离**：单测一律注入 fake，不碰外网。
 *
 * **规格偏离（用户裁决）**：CloudBase 环境无文档库实例（文档命令一律 404），
 * 只有 PostgreSQL + PostgREST。`database()` 已删除，替换为 `pgInsert` / `pgSelect`。
 *
 * 只做三件事：
 * - `signin` 换 access_token（并带回云账号 uid，RLS 判据）
 * - `pgInsert` 向 PostgREST 表批量写入（POST，Prefer: ignore-duplicates）
 * - `pgSelect` 从 PostgREST 表分页读取（GET，标准 PostgREST query 语法）
 *
 * 派生密码只出现在 signin 请求体里，token 只出现在 `Authorization` header 里；
 * 异常消息一律脱敏——不含 URL、token、密码、盐或响应原文。
 */
interface CloudBaseHttp {
    suspend fun signin(username: String, password: String): SigninSession

    /** PostgREST 批量写入。返回实际新增行数（从 Content-Range 头解析）。 */
    suspend fun pgInsert(accessToken: String, table: String, rows: List<JsonObject>): Int

    /** PostgREST 分页读取。[encodedQuery] 已由调用方 URLEncode。返回行列表。 */
    suspend fun pgSelect(accessToken: String, table: String, encodedQuery: String): List<JsonObject>
}

data class SigninSession(val accessToken: String, val uid: String?)

sealed class CloudException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    data object Disabled : CloudException("云同步未启用：派生盐未配置")
    data class InvalidCredentials(val code: Long?) : CloudException("云账号或密码无效")
    data class Unimplemented(val code: Long?) : CloudException("云端未实现该能力")
    data object Unauthorized : CloudException("云会话已失效")
    data class ProtocolChanged(val missing: String) : CloudException("云响应格式异常（缺 $missing）")
    data class Transport(val status: Int?) : CloudException("云请求失败${status?.let { "（HTTP $it）" } ?: ""}")
}

class CloudBaseHttpImpl(
    private val baseUrl: String = GATEWAY_BASE,
    private val client: OkHttpClient = defaultClient(),
) : CloudBaseHttp {

    companion object {
        const val ENV_ID = "mw-mb1-d0g66zqrs01c46114"
        const val GATEWAY_BASE = "https://$ENV_ID.api.tcloudbasegateway.com"

        const val SIGNIN_PATH = "/auth/v1/signin"
        const val PGREST_PATH = "/v1/rdb/rest"

        val ALLOWED_TABLES = setOf(
            "arco_matches", "arco_level_stats", "arco_accounts", "arco_seasons",
            "arco_public_games",
        )

        val TOKEN_PATHS = listOf("data.access_token", "access_token", "data.user.access_token", "user.access_token")

        /** uid 候选路径。🔴 现场已确认 `sub` 为顶层字段（值 2108002008697171969）。 */
        val UID_PATHS = listOf("sub", "data.uid", "user.uid", "data.user.uid", "uid")

        val CODE_PATHS = listOf("code", "data.code", "error.code", "err_code", "retcode")

        const val CODE_INVALID_CREDENTIALS = 4043L
        val CODE_UNIMPLEMENTED = setOf(12L, 501L)

        private const val JSON_MEDIA_TYPE = "application/json; charset=utf-8"
        private val CONTENT_RANGE_REGEX = Regex("\\d+$")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun signin(username: String, password: String): SigninSession {
        val body = buildJsonObject {
            put("username", username)
            put("password", password)
        }
        val (status, element, _) = postJson("$baseUrl$SIGNIN_PATH", body, bearer = null)
        if (status !in 200..299) throw classify(status, element)
        val root = element as? JsonObject ?: throw CloudException.ProtocolChanged("signin.body")
        val token = TOKEN_PATHS.firstNotNullOfOrNull { root.at(it)?.asText() }
            ?: throw CloudException.ProtocolChanged("access_token")
        val uid = UID_PATHS.firstNotNullOfOrNull { root.at(it)?.asText() }
        return SigninSession(token, uid)
    }

    override suspend fun pgInsert(accessToken: String, table: String, rows: List<JsonObject>): Int {
        check(table in ALLOWED_TABLES) { "table $table not in allowed set" }
        val bodyArray = kotlinx.serialization.json.buildJsonArray { rows.forEach { add(it) } }
        val url = "$baseUrl$PGREST_PATH/$table"
        val (status, element, headers) = postJson(
            url, bodyArray, bearer = accessToken,
            extraHeaders = mapOf("Prefer" to "resolution=ignore-duplicates,return=minimal"),
        )
        if (status !in 200..299) throw classify(status, element)
        val contentRange = headers["Content-Range"]
        if (contentRange != null) {
            val match = CONTENT_RANGE_REGEX.find(contentRange)
            if (match != null) return match.value.toInt()
        }
        return rows.size
    }

    override suspend fun pgSelect(accessToken: String, table: String, encodedQuery: String): List<JsonObject> {
        check(table in ALLOWED_TABLES) { "table $table not in allowed set" }
        val sep = if (encodedQuery.isEmpty()) "" else if (encodedQuery.startsWith("?")) "" else "?"
        val url = "$baseUrl$PGREST_PATH/$table$sep$encodedQuery"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        val (status, element) = try {
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    response.code to parseOrEmpty(response.body?.string().orEmpty())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudException) {
            throw e
        } catch (e: Exception) {
            throw CloudException.Transport(null)
        }
        if (status !in 200..299) throw classify(status, element)
        val arr = element as? JsonArray ?: throw CloudException.ProtocolChanged("pg_select_body")
        return arr.map { it as JsonObject }
    }

    // ------------------------------------------------------------------ 内部

    private data class Response(val status: Int, val body: JsonElement, val headers: Map<String, String>)

    private suspend fun postJson(
        url: String,
        body: JsonElement,
        bearer: String?,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Response = try {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .apply { if (bearer != null) header("Authorization", "Bearer $bearer") }
            .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
            .build()
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val headerMap = mutableMapOf<String, String>()
                for (name in response.headers.names()) {
                    headerMap[name] = response.headers[name].orEmpty()
                }
                Response(response.code, parseOrEmpty(response.body?.string().orEmpty()), headerMap)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: CloudException) {
        throw e
    } catch (e: Exception) {
        throw CloudException.Transport(null)
    }

    private fun parseOrEmpty(text: String): JsonElement =
        runCatching { json.parseToJsonElement(text) }.getOrElse { JsonObject(emptyMap()) }

    private fun classify(status: Int, element: JsonElement): CloudException {
        val root = element as? JsonObject
        val code = CODE_PATHS.firstNotNullOfOrNull { root?.at(it)?.asText()?.toLongOrNull() }
        return when {
            code == CODE_INVALID_CREDENTIALS -> CloudException.InvalidCredentials(code)
            code != null && code in CODE_UNIMPLEMENTED -> CloudException.Unimplemented(code)
            status == 401 || status == 403 -> CloudException.Unauthorized
            else -> CloudException.Transport(status)
        }
    }

    private fun JsonElement.at(path: String): JsonElement? {
        var current: JsonElement? = this
        for (seg in path.split('.')) {
            current = (current as? JsonObject)?.get(seg) ?: return null
        }
        return current
    }

    private fun JsonElement?.asText(): String? = when (this) {
        null, JsonNull -> null
        is JsonPrimitive -> content.trim().takeIf { it.isNotEmpty() }
        else -> null
    }
}
