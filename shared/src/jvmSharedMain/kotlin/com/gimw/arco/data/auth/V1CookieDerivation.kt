package com.gimw.arco.data.auth

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * stoken → V1 `cookie_token` 的现行派生协议（米游社 2.118.1 passport SDK）。
 *
 * 旧链路 `api-takumi.mihoyo.com/auth/api/getCookieAccountInfoBySToken?stoken=&uid=`
 * 已实测长期返回 `-464`，不是偶发网络问题。米游社自己用的是**另一套端点与参数家族**：
 * ```
 * POST https://passport-api.mihoyo.com/account/ma-cn-session/app/exchange
 * body = {"dst_token_type":4,"src_token":{"token":"<stoken>","token_type":1},"mid":"<mid>"}
 * DS   = SDK 签名（覆盖 body 原文，见 DsSigner.ds2Passport）
 * ```
 * `dst_token_type=4` 即 `TOKEN_TYPE_COOKIE_TOKEN`；返回的 `data.token.token` 是 V1
 * `cookie_token`，`data.user_info.aid` 是与之配套的 `account_id`。
 *
 * 本文件只放**纯函数**：请求体序列化与响应提取。网络、缓存、错误分档仍由 AuthManager 负责，
 * 这样协议形状可单测，且不把响应里与业务无关的敏感字段（邮箱 / 手机号 / 实名信息）带进任何日志。
 */

/** 请求体 JSON 原文；DS 签名必须与这段字符串逐字符一致。 */
internal fun buildCookieTokenExchangeBody(stoken: String, mid: String): String =
    buildTokenExchangeBody(TOKEN_TYPE_COOKIE_TOKEN, stoken, mid)

internal fun buildLTokenV2ExchangeBody(stoken: String, mid: String): String =
    buildTokenExchangeBody(TOKEN_TYPE_LTOKEN_V2, stoken, mid)

private fun buildTokenExchangeBody(dstTokenType: Int, stoken: String, mid: String): String =
    buildJsonObject {
        put("dst_token_type", dstTokenType)
        put("src_token", buildJsonObject {
            put("token", stoken)
            put("token_type", QrLoginSession.TOKEN_TYPE_STOKEN)
        })
        put("mid", mid)
    }.toString()

/**
 * 从 exchange 响应提取 V1 Cookie：`cookie_token=<v>; account_id=<aid>`。
 *
 * 只取 `data.token.token` 与 `data.user_info.aid`，其余响应字段一概不读、不落日志。
 * `token_type` 若明确不是 4，说明服务端给了别的凭据家族，**不猜、不拼进 Cookie**。
 * 服务端未回 aid 时允许用本地保存的 accountId 兜底（同一个扫码会话里的 aid），
 * 但两者都没有就返回 null，由调用方按"本机输入不足"处理。
 */
internal fun parseCookieTokenExchange(
    root: JsonObject,
    fallbackAccountId: String? = null,
): String? {
    val data = root.objOf("data") ?: return null
    val tokenObj = data.objOf("token") ?: return null
    val tokenType = tokenObj.intOf("token_type")
    if (tokenType != null && tokenType != TOKEN_TYPE_COOKIE_TOKEN) return null
    val cookieToken = tokenObj.firstNonEmpty("token")?.takeIf { it.isNotBlank() } ?: return null
    val accountId = data.objOf("user_info")?.stringOf("aid")?.takeIf { it.isNotBlank() }
        ?: fallbackAccountId?.takeIf { it.isNotBlank() }
        ?: return null
    return "cookie_token=$cookieToken; account_id=$accountId"
}

/** 从 exchange 响应提取 V2 角色发现 Cookie；V2 token 必须配 mid 名。 */
internal fun parseLTokenV2Exchange(
    root: JsonObject,
    fallbackMid: String? = null,
): String? {
    val data = root.objOf("data") ?: return null
    val tokenObj = data.objOf("token") ?: return null
    val tokenType = tokenObj.intOf("token_type")
    if (tokenType != null && tokenType != TOKEN_TYPE_LTOKEN_V2) return null
    val token = tokenObj.firstNonEmpty("token")?.takeIf { it.isNotBlank() } ?: return null
    val mid = data.objOf("user_info")?.stringOf("mid")?.takeIf { it.isNotBlank() }
        ?: fallbackMid?.takeIf { it.isNotBlank() }
        ?: return null
    return "ltoken_v2=$token; ltmid_v2=$mid"
}

internal fun parseLTokenV1Exchange(
    root: JsonObject,
    fallbackAccountId: String? = null,
): String? {
    val data = root.objOf("data") ?: return null
    val token = data.stringOf("ltoken")?.takeIf { it.isNotBlank() } ?: return null
    val accountId = data.stringOf("ltuid")?.takeIf { it.isNotBlank() }
        ?: fallbackAccountId?.takeIf { it.isNotBlank() }
        ?: return null
    return "ltoken=$token; ltuid=$accountId"
}

internal fun buildRenewalStokenCookie(
    stokenCookie: String?,
    stoken: String?,
    cookieString: String?,
    accountId: String?,
): String? {
    fun value(source: String?, vararg names: String): String? {
        if (source.isNullOrBlank()) return null
        return names.firstNotNullOfOrNull { name ->
            QrLoginSession.extractCookieValue(source, name)?.takeIf { it.isNotBlank() }
        }
    }
    val token = stoken?.takeIf { it.isNotBlank() } ?: value(stokenCookie, "stoken") ?: return null
    val aid = accountId?.takeIf { it.isNotBlank() }
        ?: value(stokenCookie, "stuid", "account_id") ?: return null
    val mid = value(stokenCookie, "mid", "account_mid_v2")
        ?: value(cookieString, "mid", "account_mid_v2")
        ?: return null
    return QrLoginSession.buildStokenCookie(token, mid, aid)
}

internal fun isValidRoleDiscoveryCookie(cookie: String?): Boolean {
    if (cookie.isNullOrBlank()) return false
    val v2 = QrLoginSession.extractCookieValue(cookie, "ltoken_v2") != null &&
        QrLoginSession.extractCookieValue(cookie, "ltmid_v2") != null
    val v1 = QrLoginSession.extractCookieValue(cookie, "ltoken") != null &&
        QrLoginSession.extractCookieValue(cookie, "ltuid") != null
    return v1 || v2
}

private const val TOKEN_TYPE_COOKIE_TOKEN = 4
private const val TOKEN_TYPE_LTOKEN_V2 = 2
