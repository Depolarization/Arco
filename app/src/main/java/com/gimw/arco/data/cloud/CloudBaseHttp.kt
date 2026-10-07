package com.gimw.arco.data.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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
 * CloudBase 网关 HTTP 层（规格 §12.5）。**接口 + 实现分离**：单测一律注入 fake，🔴 不碰外网。
 *
 * 只做两件事：`signin` 换 access_token（并带回云账号 uid，安全规则判据）与 `database` 发命令批次。
 * 派生密码只出现在 signin 请求体里，token 只出现在 `Authorization` header 里；
 * 🔴 异常消息一律脱敏——不含 URL、token、密码、盐或响应原文。
 */
interface CloudBaseHttp {
    /** 用户名 + 密码登录（§4.2 D-03：凭据由 gameUid 确定性派生，UI 上不得出现输入框）。 */
    suspend fun signin(username: String, password: String): SigninSession

    /** 一次性提交若干数据库命令，返回原始 JSON（语义由上层解析，本层不猜）。 */
    suspend fun database(accessToken: String, commands: List<JsonObject>): JsonElement
}

/** signin 产物。[uid] 为 null 表示没能从响应里认出 uid 字段（候选路径见 [CloudBaseHttpImpl.UID_PATHS]）。 */
data class SigninSession(val accessToken: String, val uid: String?)

/**
 * 云链路异常族（sealed ⇒ 上层必须穷举，不会漏一类而崩）。
 * [CloudException.Disabled] 是**正常状态**而非故障：没配盐 ⇒ 云不可用，App 功能完整（§12.5.4）。
 */
sealed class CloudException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 盐未配置 ⇒ 云整体不可用。 */
    data object Disabled : CloudException("云同步未启用：派生盐未配置")

    /** 用户名/密码不对（错误码 4043）。 */
    data class InvalidCredentials(val code: Long?) : CloudException("云账号或密码无效")

    /** 服务端未实现该能力（错误码 12 / 501，例：不能静默注册）。 */
    data class Unimplemented(val code: Long?) : CloudException("云端未实现该能力")

    /** 会话失效（HTTP 401/403）。 */
    data object Unauthorized : CloudException("云会话已失效")

    /**
     * 响应里认不出必需字段。[missing] 只允许是**我们自己写的字段名标签**，
     * 绝不放响应原文（原文可能夹带 token）。
     */
    data class ProtocolChanged(val missing: String) : CloudException("云响应格式异常（缺 $missing）")

    /** 传输层失败（网络/超时/HTTP 非 2xx）。 */
    data class Transport(val status: Int?) : CloudException("云请求失败${status?.let { "（HTTP $it）" } ?: ""}")
}

/**
 * [CloudBaseHttp] 的生产实现。
 *
 * 🔴 现场 4 验证仍 blocked（缺盐 + 不能静默注册，§12.5.3）⇒ 下面的响应字段候选名是**按常见形状做的容错猜测**，
 * 全部集中成常量：现场一旦确认，只改常量、不改逻辑。在此之前不得声称「云已联通」。
 */
class CloudBaseHttpImpl(
    private val baseUrl: String = GATEWAY_BASE,
    private val client: OkHttpClient = defaultClient(),
) : CloudBaseHttp {

    companion object {
        /** 环境 ID 原样使用，不改写（§12.5.1）。 */
        const val ENV_ID = "mw-mb1-d0g66zqrs01c46114"
        const val GATEWAY_BASE = "https://$ENV_ID.api.tcloudbasegateway.com"

        const val SIGNIN_PATH = "/auth/v1/signin"
        const val COMMANDS_PATH = "/v1/database/instances/(default)/databases/(default)/commands"

        /** access_token 候选路径（点号分层），未现场确认。 */
        val TOKEN_PATHS = listOf("data.access_token", "access_token", "data.user.access_token", "user.access_token")

        /** 云账号 uid 候选路径，未现场确认。 */
        val UID_PATHS = listOf("data.uid", "user.uid", "data.user.uid", "uid")

        /** 业务错误码候选路径，未现场确认。 */
        val CODE_PATHS = listOf("code", "data.code", "error.code", "err_code", "retcode")

        const val CODE_INVALID_CREDENTIALS = 4043L
        val CODE_UNIMPLEMENTED = setOf(12L, 501L)

        private const val JSON_MEDIA_TYPE = "application/json; charset=utf-8"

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
        val (status, element) = post("$baseUrl$SIGNIN_PATH", body, bearer = null)
        if (status !in 200..299) throw classify(status, element)
        val root = element as? JsonObject ?: throw CloudException.ProtocolChanged("signin.body")
        val token = TOKEN_PATHS.firstNotNullOfOrNull { root.at(it)?.asText() }
            ?: throw CloudException.ProtocolChanged("access_token")
        // uid 允许缺失：写库必须带 cloudUid（安全规则 `doc.cloudUid == auth.uid` 的判据），
        // 「没有 uid 就不写、也不谎报成功」由 CloudBaseGateway 决定，本层不猜。
        val uid = UID_PATHS.firstNotNullOfOrNull { root.at(it)?.asText() }
        return SigninSession(token, uid)
    }

    override suspend fun database(accessToken: String, commands: List<JsonObject>): JsonElement {
        val (status, element) = post("$baseUrl$COMMANDS_PATH", CloudCommands.body(commands), bearer = accessToken)
        if (status !in 200..299) throw classify(status, element)
        return element
    }

    // ------------------------------------------------------------------ 内部

    private suspend fun post(url: String, body: JsonObject, bearer: String?): Pair<Int, JsonElement> =
        try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .apply { if (bearer != null) header("Authorization", "Bearer $bearer") }
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
                .build()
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

    private fun parseOrEmpty(text: String): JsonElement =
        runCatching { json.parseToJsonElement(text) }.getOrElse { JsonObject(emptyMap()) }

    /** 只保留错误码类别，绝不把响应原文放进异常（原文可能夹带 token）。 */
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

    /** 点号路径取值：任一层不是对象就返回 null（不抛）。 */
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
