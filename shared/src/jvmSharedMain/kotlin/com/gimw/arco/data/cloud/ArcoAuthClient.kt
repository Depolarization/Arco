package com.gimw.arco.data.cloud

import com.gimw.arco.data.auth.DerivationVerdict
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.platform.ArcoRuntime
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

/**
 * `arco-auth` Edge Function 客户端（T17 阶段 3 / P1 换库）。
 *
 * 新鉴权链：扫码得来的 `cookie_token` + `account_id`（+ `gameUid`）→
 * `POST {SUPABASE_URL}/functions/v1/arco-auth` → 服务端验角色归属 → ES256 自签 JWT
 * （`sub = u<gameUid>`）→ 本客户端拿它当 `Authorization: Bearer` 打 PostgREST。
 *
 * 🔴 盐派生链（旧 CloudBase「用户名+密码」）已整体作废：本工程不再有任何云密码概念。
 * 🔴 凭据纪律沿用旧云封装层：cookieToken / JWT 绝不出现在日志、异常消息或 toString 里。
 *
 * 请求体含可选 `version`/`platform`（服务端用于匿名使用统计；缺失不影响鉴权）。
 */

/**
 * 换 JWT 所需的扫码凭据三元组。
 *
 * [gameUid] 同时决定 JWT 的 `sub`（= [cloudUsername]），因此它**必须**是凭据所属的那个 UID：
 * 拿 A 的 cookie 去换 B 的 JWT 在服务端就被拒（角色归属校验），客户端这层再挡一次。
 */
data class ScanCredential(
    val cookieToken: String,
    val accountId: String,
    val gameUid: String,
) {
    /** 与 Edge Function 的入参校验同口径，不满足就别发请求（省一次 400 往返）。 */
    fun isValid(): Boolean =
        cookieToken.length in COOKIE_TOKEN_MIN..COOKIE_TOKEN_MAX &&
            accountId.matches(ACCOUNT_ID_PATTERN) &&
            gameUid.matches(ArcoConstants.GAME_UID_PATTERN)

    // 2026-10-31 用户裁决：UID / accountId 非隐私，日志面明文；cookieToken 凭据仍长度化（红线不变）。
    override fun toString(): String =
        "ScanCredential(cookieToken=${if (cookieToken.isEmpty()) "未设置" else "已设置(${cookieToken.length}位)"}, " +
            "accountId=$accountId, gameUid=$gameUid)"

    companion object {
        private const val COOKIE_TOKEN_MIN = 8
        private const val COOKIE_TOKEN_MAX = 256
        private val ACCOUNT_ID_PATTERN = Regex("\\d{6,20}")
        // gameUid 的形状闸已上收到 ArcoConstants.GAME_UID_PATTERN（三处同源，见该处注释）。

        /**
         * 从创作者中心 Cookie 头 `cookie_token=…; account_id=…` 解析三元组。
         *
         * 这一对是 2026-10-03 真机穷尽实测出的**唯一**可用组合（见 AuthManager.creatorCenterCookie）；
         * 缺任一字段返回 null，由调用方按「云通道不可用」处理，**绝不猜、绝不退回 ltoken**。
         */
        fun fromCreatorCookie(cookie: String?, gameUid: String): ScanCredential? {
            if (cookie.isNullOrBlank() || gameUid.isBlank()) return null
            val pairs = cookie.split(';').mapNotNull { segment ->
                val eq = segment.indexOf('=')
                if (eq <= 0) return@mapNotNull null
                segment.substring(0, eq).trim().lowercase() to segment.substring(eq + 1).trim()
            }.toMap()
            val cookieToken = pairs["cookie_token"]?.takeIf { it.isNotBlank() } ?: return null
            val accountId = pairs["account_id"]?.takeIf { it.isNotBlank() } ?: return null
            return ScanCredential(cookieToken, accountId, gameUid)
        }
    }
}

/** 一次成功的换票结果。[uid] 即 JWT `sub`，也是写库时注入的 `cloud_uid`。 */
data class CloudToken(
    val jwt: String,
    val uid: String,
    val expiresAtSec: Long,
) {
    /**
     * `sub` 形如 `u<gameUid>`。2026-10-31 用户裁决：UID 非隐私，日志面明文；
     * jwt 凭据仍长度化（凭据明文红线不变）。
     */
    override fun toString(): String =
        "CloudToken(jwt=已设置(${jwt.length}位), uid=$uid, expiresAtSec=$expiresAtSec)"
}

/** JWT 供给口：网关只认这个抽象，因此单测能塞假票、不碰外网。 */
interface CloudTokens {
    /** 取一张可用 JWT（内部按 `expiresAt` 复用）；取不到抛 [CloudException]。 */
    suspend fun token(gameUid: String): CloudToken

    /** 主动作废（401 后强制重取一次用）。 */
    fun invalidate(gameUid: String)

    /**
     * 此刻调用 [token] 是否会**直接重放**冷却中的旧失败（一个请求都不发）。
     *
     * 网关用它在失败结果上标注 `replayed`：那是一次「没有真实尝试」的失败，
     * 调用方不得把它当成新失败刷新时间戳/弹 Snackbar。默认 false = 无冷却概念。
     */
    fun isCoolingDown(gameUid: String): Boolean = false
}

/** Edge Function 调用抽象。🔴 单测一律注入 fake，不碰外网。 */
interface ArcoAuthHttp {
    /**
     * [evidence]（v10）：预检响应摘要；非 null 时随票上报，服务端未绑定凭据据此零上游签发 attested 票。
     * null = 预检网络失败（不拦换票）——服务端对未绑定凭据回 verify_unavailable，与「上游不可达」同分类。
     */
    suspend fun fetchJwt(credential: ScanCredential, evidence: AttestEvidence? = null): CloudToken
}

/** 云端身份主体：`u<gameUid>`，与 JWT `sub`、RLS `cloud_uid` 同一口径（§4.2）。 */
fun cloudUsername(gameUid: String): String = ArcoConstants.CLOUD_USERNAME_PREFIX + gameUid

class ArcoAuthClient(
    private val baseUrl: String = ArcoConstants.SUPABASE_URL,
    private val client: OkHttpClient = CloudBaseHttpImpl.defaultClient(),
    private val version: String? = null,
    private val build: Int? = null,
) : ArcoAuthHttp {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun fetchJwt(credential: ScanCredential, evidence: AttestEvidence?): CloudToken {
        if (!credential.isValid()) throw CloudException.InvalidCredentials(null)
        val body = buildJsonObject {
            put("cookieToken", credential.cookieToken)
            put("accountId", credential.accountId)
            put("gameUid", credential.gameUid)
            put("version", version ?: ArcoRuntime.platform.versionName)   // 形如 "1.0.0"；服务端白名单化 [A-Za-z0-9._-]，超长截断
            put("platform", PLATFORM_NAME)             // "android"（桌面端移植时改 "windows"）
            // v9：build=versionCode——服务端 build 闸（ARCO_MIN_BUILD，未设置=关）的判据；
            // 旧版无此字段 ⇒ 将来开闸后天然被拒（503 update_required）。
            put("build", build ?: ArcoRuntime.platform.versionCode)
            // v10：预检证据摘要（retcode + roles[{game_uid, game_biz?}]）——服务端未绑定凭据据此
            // 零上游签发 attested 票（PG 天梯咽喉闸拒绝其提交榜分）。预检网络失败时缺省 = 不发送。
            evidence?.let { ev ->
                put("evidence", buildJsonObject {
                    put("retcode", ev.retcode)
                    put("roles", JsonArray(ev.roles.map { role ->
                        buildJsonObject {
                            put("game_uid", role.gameUid)
                            role.gameBiz?.let { put("game_biz", it) }
                        }
                    }))
                })
            }
        }
        val request = Request.Builder()
            .url(baseUrl + ArcoConstants.ARCO_AUTH_FN)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("apikey", ArcoConstants.SUPABASE_ANON_KEY)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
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
            // 异常消息可能含 URL/响应原文，一律不外传。
            throw CloudException.Transport(null)
        }

        val root = element as? JsonObject
        if (status !in 200..299) {
            // 分类以**短码为准**，状态码只兜底：v6 服务端把上游故障（超时/不可用/坏载荷）一律回 503，
            // 但「上游没答话」本质是通道问题，将来若被中间层改写成 4xx，也绝不能报成凭据失效——
            // 那会引导用户重扫码，而真正该做的是重试。响应原文绝不进消息。
            val errorCode = root?.stringOf("error")
            if (errorCode == ERROR_UPDATE_REQUIRED) {
                // v9 build 闸（服务端 503）：唯一出路是更新版本，绝不报成凭据/瞬时类。
                throw CloudException.UpdateRequired(status)
            }
            throw if (
                status in 500..599 ||
                (errorCode != null && errorCode in UPSTREAM_FAULT_CODES) ||
                errorCode == ERROR_CONFIG_MISSING ||
                errorCode == ERROR_INTERNAL
            ) {
                CloudException.Transport(status)
            } else {
                CloudException.InvalidCredentials(status.toLong())
            }
        }
        val token = root?.stringOf("token") ?: throw CloudException.ProtocolChanged("jwt_token")
        val expiresAt = root["expiresAt"]?.asLong() ?: throw CloudException.ProtocolChanged("jwt_expires_at")
        return CloudToken(token, cloudUsername(credential.gameUid), expiresAt)
    }

    private fun parseOrEmpty(text: String): JsonElement =
        runCatching { json.parseToJsonElement(text) }.getOrElse { JsonObject(emptyMap()) }

    private fun JsonObject.stringOf(key: String): String? = when (val element = this[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> element.content.trim().takeIf { it.isNotEmpty() }
        else -> null
    }

    private fun JsonElement?.asLong(): Long? = when (this) {
        null, JsonNull -> null
        is JsonPrimitive -> content.trim().toLongOrNull()
        else -> null
    }

    companion object {
        /** 统计用平台标识；Windows 版移植后取 "windows"（服务端只做白名单截断，不做枚举校验）。 */
        const val PLATFORM_NAME = "android"

        private const val JSON_MEDIA_TYPE = "application/json; charset=utf-8"

        /** Edge Function 的服务端故障码：换票失败但**不是**用户凭据的问题。 */
        private const val ERROR_CONFIG_MISSING = "server_config_missing"
        private const val ERROR_INTERNAL = "internal_error"

        /** v9 build 闸短码：旧版客户端被拒（服务端 503 承载，旧版会误报成 Transport——无法自救是既定语义）。 */
        private const val ERROR_UPDATE_REQUIRED = "update_required"

        /**
         * v6 服务端的**上游米哈游故障**短码（线上现状一律配 503）：换票失败发生在服务端与
         * 上游之间，用户凭据很可能仍然有效 ⇒ 归 [CloudException.Transport]，不看状态码。
         * 🔴 老短码 `mihoyo_verify_failed` 刻意**不在**此列：它沿用「4xx ⇒ 凭据问题」的既有口径。
         */
        private val UPSTREAM_FAULT_CODES = setOf(
            "mihoyo_upstream_timeout",
            "mihoyo_upstream_unavailable",
            "mihoyo_upstream_bad_payload",
        )
    }
}

/**
 * 用 App 内既有的 [AuthManager] 造凭据源（云封装层不反向掌控登录态，只接一个 lambda）。
 *
 * T13：按**目标 gameUid 定向**取——遍历已存账号，用盘上记录的 gameUid 命中，再按同一条
 * accountKey 派生创作者凭据（[AuthManager.creatorCallCredentialFor] 只读盘，不切活跃账号）。
 *
 * 🔴 不再走 [AuthManager.creatorCallCredential]（活跃账号路径）：切号竞态下活跃账号可能已经
 * 换成 B，而这条请求是给 A 换票的 ⇒ 拿 B 的 cookie 去开 A 的票，服务端 RLS 只能拒，
 * 用户看到的却是「云登录凭据无效 / 请重新扫码」——而两个号的登录态其实都完好。
 *
 * 本机没有这个号、或凭据派生不出来 ⇒ 返回 null，保持既有「null ⇒ [CloudException.Disabled]」语义。
 */
fun credentialSourceFromAuth(auth: AuthManager): suspend (String) -> ScanCredential? = { gameUid ->
    if (gameUid.isBlank()) {
        null
    } else {
        auth.savedAccountKeys()
            .firstOrNull { key ->
                auth.loadCredential(key)?.gameUid?.takeIf { it.isNotBlank() } == gameUid
            }
            ?.let { key ->
                val derived = auth.creatorCenterCookieFor(key)
                when (derived.verdict) {
                    DerivationVerdict.Absent -> null
                    DerivationVerdict.Rejected -> throw CloudException.GameLoginDead
                    DerivationVerdict.Transient -> throw CloudException.Transport(null)
                    DerivationVerdict.Derived -> ScanCredential.fromCreatorCookie(derived.value, gameUid)
                }
            }
    }
}
