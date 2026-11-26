package com.gimw.arco.data.cloud

import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Supabase PostgREST HTTP 层（T17 阶段 3 换库；原 CloudBase 网关）。**接口 + 实现分离**：单测一律注入 fake，不碰外网。
 *
 * 只做两件事：
 * - `pgInsert` 向 PostgREST 表批量写入（POST，Prefer: ignore-duplicates）
 * - `pgSelect` 从 PostgREST 表分页读取（GET，标准 PostgREST query 语法）
 *
 * 与旧 CloudBase 版的三处差异（派单 §2）：
 * 1. 端点由旧网关的 `/v1/rdb/rest/{t}` 改成 PostgREST 的 `/rest/v1/{t}`；
 * 2. 每个请求额外带 `apikey`（publishable 公开键）；
 * 3. `Authorization` 里的 JWT 由 `arco-auth` Edge Function 签发（云口令派生链整条作废）。
 *
 * 🔴 异常消息一律脱敏——不含 URL、JWT、凭据或响应原文。
 */
interface CloudBaseHttp {
    /** PostgREST 批量写入。返回实际新增行数（从 Content-Range 头解析）。 */
    suspend fun pgInsert(jwt: String, table: String, rows: List<JsonObject>): Int

    /** PostgREST 分页读取。[encodedQuery] 已由调用方 URLEncode。返回行列表。 */
    suspend fun pgSelect(jwt: String, table: String, encodedQuery: String): List<JsonObject>
}

sealed class CloudException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 没有扫码凭据可用（未登录 / cookie_token 派生不出）⇒ 一个请求都不发，属正常状态。 */
    data object Disabled : CloudException("云同步未启用：登录凭据不可用")

    /** Edge Function 拒了扫码凭据（验证失败 / 角色不属于该 UID）⇒ 只有重新扫码才能解。 */
    data class InvalidCredentials(val code: Long?) : CloudException("云登录凭据无效（需重新扫码登录）")

    /** v9 预检判死：客户端直连米哈游确认登录态失效 ⇒ 引导重扫（不发换票请求）。 */
    data object GameLoginDead : CloudException("游戏登录态已失效，请重新扫码恢复天梯与云同步")

    /** v9 服务端 build 闸（`update_required`）⇒ 引导更新（旧版无法自救；本轮闸未开，仅新版会遇到）。 */
    data class UpdateRequired(val build: Int) : CloudException("当前版本过低，请更新后继续使用云端功能")

    /** JWT 不被网关接受（过期或换票竞态）⇒ 上层重取一次票再试。 */
    data object Unauthorized : CloudException("云会话已失效")

    data class ProtocolChanged(val missing: String) : CloudException("云响应格式异常（缺 $missing）")

    /**
     * v9 按「谁承压」分化文案（加固报告 §11 映射表，动作导向、不含错误码语义）：
     * - `status = null`（连接层失败，服务端没答话）⇒ 网络侧：用户能做的事 = 检查网络；
     * - `status != null`（服务端已应答 5xx）⇒ 服务端侧：明示「数据已保留在本机、稍后自动重试」，
     *   与 Transport 短退避自动重试的行为一致。
     */
    data class Transport(val status: Int?) : CloudException(
        if (status == null) "当前网络无法连接云端，请检查网络后重试"
        else "云端暂时不可用，数据已保留在本机，稍后自动重试",
    )
}

class CloudBaseHttpImpl(
    private val baseUrl: String = ArcoConstants.SUPABASE_URL,
    private val client: OkHttpClient = defaultClient(),
) : CloudBaseHttp {

    companion object {
        val ALLOWED_TABLES = setOf(
            "arco_matches", "arco_level_stats", "arco_accounts", "arco_seasons",
            "arco_public_games",
        )

        private const val JSON_MEDIA_TYPE = "application/json; charset=utf-8"
        private val CONTENT_RANGE_REGEX = Regex("\\d+$")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            // v9：DoH 解析（AliDNS → DNSPod → 系统）——绕开 ISP 对 supabase.co 的 DNS 污染；
            // SNI/IP 级阻断用户自动回落系统解析，行为与旧版一致（ArcoDns 内置本机/回环快路径）。
            .dns(ArcoDns)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun pgInsert(jwt: String, table: String, rows: List<JsonObject>): Int {
        check(table in ALLOWED_TABLES) { "table $table not in allowed set" }
        val bodyArray = kotlinx.serialization.json.buildJsonArray { rows.forEach { add(it) } }
        val request = authenticate(Request.Builder().url(restUrl(table, "")), jwt)
            .header("Accept", "application/json")
            .header("Content-Type", JSON_MEDIA_TYPE)
            .header("Prefer", "resolution=ignore-duplicates,return=minimal")
            .post(bodyArray.toString().toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
            .build()
        val response = execute(request)
        if (response.status !in 200..299) throw classify(response.status)
        val contentRange = response.headers["Content-Range"]
        if (contentRange != null) {
            val match = CONTENT_RANGE_REGEX.find(contentRange)
            if (match != null) return match.value.toInt()
        }
        return rows.size
    }

    override suspend fun pgSelect(jwt: String, table: String, encodedQuery: String): List<JsonObject> {
        check(table in ALLOWED_TABLES) { "table $table not in allowed set" }
        val sep = if (encodedQuery.isEmpty()) "" else if (encodedQuery.startsWith("?")) "" else "?"
        val request = authenticate(Request.Builder().url(restUrl(table, "$sep$encodedQuery")), jwt)
            .header("Accept", "application/json")
            .get()
            .build()
        val response = execute(request)
        if (response.status !in 200..299) throw classify(response.status)
        val arr = response.body as? JsonArray ?: throw CloudException.ProtocolChanged("pg_select_body")
        return arr.map { it as JsonObject }
    }

    // ------------------------------------------------------------------ 内部

    private data class Response(val status: Int, val body: JsonElement, val headers: Map<String, String>)

    private fun restUrl(table: String, query: String): String =
        baseUrl + ArcoConstants.SUPABASE_REST_PREFIX + "/" + table + query

    /** Supabase REST 的两枚头：公开键 `apikey` + `Authorization: Bearer <JWT>`。 */
    private fun authenticate(builder: Request.Builder, jwt: String): Request.Builder = builder
        .header("apikey", ArcoConstants.SUPABASE_ANON_KEY)
        .header("Authorization", "Bearer $jwt")

    private suspend fun execute(request: Request): Response = try {
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val headerMap = mutableMapOf<String, String>()
                for (name in response.headers.names()) {
                    headerMap[name] = response.headers[name].orEmpty()
                }
                Response(response.code, parseOrEmpty(response.body?.string().orEmpty()), headerMap.toMap())
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: CloudException) {
        throw e
    } catch (e: Exception) {
        // 异常消息可能含 URL，不外传。
        CloudDiagnostics.record("rest 网络不可达（连接失败）")
        CloudTelemetry.bump("rest_fail", detail = "connect_error")
        throw CloudException.Transport(null)
    }

    private fun parseOrEmpty(text: String): JsonElement =
        runCatching { json.parseToJsonElement(text) }.getOrElse { JsonObject(emptyMap()) }

    private fun classify(status: Int): CloudException {
        CloudDiagnostics.record("rest HTTP $status（${if (status in 500..599) "服务端" else "客户端"}应答）")
        CloudTelemetry.bump("rest_fail", detail = "http_$status")
        return when (status) {
            // RLS 拒绝与票面失效在网关侧同为 4xx；上层按「重取一张票再试一次」处理。
            401, 403 -> CloudException.Unauthorized
            else -> CloudException.Transport(status)
        }
    }
}
