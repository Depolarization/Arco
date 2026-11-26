// 头像下载工具 · 大世界（赛事域）数据层（2026-10-25 实测链路，交接文档 §4.1）。
//
// 链路（全部线上实测，勿凭直觉改）：
//   creatorCallCredential（V1 `cookie_token` + `account_id`，AuthManager 已有缓存+单飞）
//     → POST api-takumi.mihoyo.com/common/badge/v1/login/account → Set-Cookie: e_hk4e_token
//     → GET  hk4e-api.mihoyo.com/event/geniusinvokationtcg/other_home_page
//            ?code=<generateCode(目标UID)>&badge_uid=<自己UID>&badge_region=cn_gf01&game_biz=hk4e_cn&lang=zh-cn
//     → data.page_info.nickname / data.page_info.avatar_url（大世界 profilePicture 的 Circle 镜像）
//     → 下载 avatar_url 图片字节（act-webstatic 镜像懒加载 ⇒ 带一次重试）
//
// 覆盖率实测口径：官服 9/9 有档案；渠道服 -500001；个别 uid page_info=null（查无此玩家）。
// 单通道不兜底（用户裁决）：官方查不到就如实报，不引入 Enka。
package com.gimw.arco.data.avatar

import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.CreatorCallCredential
import com.gimw.arco.data.auth.QrLoginSession
import com.gimw.arco.data.auth.intOf
import com.gimw.arco.data.auth.objOf
import com.gimw.arco.data.auth.stringOf
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException

/**
 * 大世界头像查询结果。UI 据此分流文案：
 * [Success] → 预览+保存；[NotLoggedIn] → 提示登录；[ChannelServer] / [PlayerNotFound] →
 * 「未找到该玩家的大世界头像」（同一句文案，语义都是官方查无）；[Failed] → 同句文案 + 可重试。
 */
sealed class WorldAvatarOutcome {
    /**
     * 查询成功。[nickname] 可空（官方未下发时）；[avatarUrl] 是 act-webstatic 镜像地址；
     * [imageBytes] 为头像原图字节——[parseOtherHomePage] 产出的 Success 里恒为空数组
     * （纯函数不碰网络），由 [WorldAvatarClient.fetchAvatar] 下载后 `copy` 填入。
     */
    data class Success(
        val nickname: String?,
        val avatarUrl: String,
        val imageBytes: ByteArray = ByteArray(0),
    ) : WorldAvatarOutcome()

    /** 未登录 / 凭据不可用（UI 提示先登录）。 */
    object NotLoggedIn : WorldAvatarOutcome()

    /** 渠道服（retcode=-500001），赛事域不支持，不重试。 */
    object ChannelServer : WorldAvatarOutcome()

    /** 查无此玩家（retcode=0 但 page_info 为空），不自动建档。 */
    object PlayerNotFound : WorldAvatarOutcome()

    /** 其余失败。[retcode] 为 JSON 层错误码（null = 网络层失败），供 ehk 重换判定。 */
    class Failed(val retcode: Int? = null, val reason: String? = null) : WorldAvatarOutcome()
}

/**
 * `other_home_page` 响应 → 结果，纯函数（供单测，勿在此发起网络）。
 * 判定口径全部来自 2026-10-25 实测（交接文档 §4.1 / §6.4）。
 */
fun parseOtherHomePage(root: JsonObject): WorldAvatarOutcome {
    val retcode = root.intOf("retcode")
        ?: return WorldAvatarOutcome.Failed(reason = "响应缺少 retcode")
    if (retcode == WORLD_RETCODE_CHANNEL_SERVER) return WorldAvatarOutcome.ChannelServer
    if (retcode != 0) return WorldAvatarOutcome.Failed(retcode = retcode)
    val data = root.objOf("data")
        ?: return WorldAvatarOutcome.Failed(reason = "响应缺少 data")
    val pageInfo = data.objOf("page_info") ?: return WorldAvatarOutcome.PlayerNotFound
    val nickname = pageInfo.stringOf("nickname")?.takeIf { it.isNotBlank() }
    val avatarUrl = pageInfo.stringOf("avatar_url")?.takeIf { it.isNotBlank() }
    // page_info 在但头像字段缺失：同样出不了图，与「查无此玩家」同归（UI 文案同句）。
    if (avatarUrl == null) return WorldAvatarOutcome.PlayerNotFound
    return WorldAvatarOutcome.Success(nickname = nickname, avatarUrl = avatarUrl)
}

// ehk 失效类 retcode：清缓存重换一次再试（实测口径，含 HTTP 码形态的 401/403）。
internal val WORLD_RELOGIN_RETCODES = setOf(-100, -101, -200, -300, 401, 403)

/** 渠道服不支持赛事域（实测 -500001）。 */
internal const val WORLD_RETCODE_CHANNEL_SERVER = -500001

/** 镜像懒加载重试间隔（实测 ~0.8s 足够 404→200）。 */
internal const val WORLD_IMAGE_RETRY_DELAY_MS = 800L

/**
 * 下载头像原图字节（两条通道共用：大世界 act-webstatic 镜像 / 千星 cngf01 CDN）。
 *
 * 🔴 必须带 1 次重试（间隔 ~0.8s）：实测镜像懒加载/CDN 传播延迟，本机头像先 404 后 200
 * （交接文档 §4.1）。两次都失败才抛异常，由调用方映射成「未找到」。
 */
suspend fun downloadAvatarImageBytes(http: AuthHttp, url: String): ByteArray {
    val (host, path) = parseHttpsHostPath(url) ?: throw IOException("图片地址不合法")
    return try {
        http.getBytes(host, path)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        delay(WORLD_IMAGE_RETRY_DELAY_MS)
        http.getBytes(host, path)
    }
}

/** `https://host/path` → (host, path)；非 https、无 path、含控制字符/反斜杠/# 一律拒绝。 */
internal fun parseHttpsHostPath(url: String): Pair<String, String>? {
    if (!url.startsWith("https://")) return null
    val rest = url.removePrefix("https://")
    val slash = rest.indexOf('/')
    if (slash <= 0) return null
    val host = rest.substring(0, slash)
    val path = rest.substring(slash)
    if (host.isBlank() || path.length <= 1) return null
    if (path.any { it <= ' ' || it == '\\' || it == '#' }) return null
    return host to path
}

/**
 * 大世界头像客户端：badge login + `e_hk4e_token` 缓存 + `other_home_page` 查询 + 图片下载。
 *
 * 构造范式照 `GateViewModel`（多实例共存是既有设计）：
 * `WorldAvatarClient(credential = { authManager.creatorCallCredential() }, http = AuthHttp())`。
 *
 * `e_hk4e_token` 有效期未实测 ⇒ 按**凭据 cookie 串**作键缓存在实例内（不落盘）；
 * `other_home_page` 返回 retcode ∈ [-100,-101,-200,-300,401,403] 时清缓存、重换一次再重试；
 * `-500001`（渠道服）不重试。
 */
class WorldAvatarClient(
    private val credential: suspend () -> CreatorCallCredential?,
    private val http: AuthHttp = AuthHttp(),
) {

    companion object {
        private const val TAG = "ArcoAvatar"

        /** badge login（赛事域换 e_hk4e_token）。host 是 api-takumi（既有白名单主机）。 */
        private const val PATH_BADGE_LOGIN = "/common/badge/v1/login/account"

        /** 任意玩家资料页（赛事域）。 */
        private const val PATH_OTHER_HOME_PAGE = "/event/geniusinvokationtcg/other_home_page"

        private const val GAME_BIZ = "hk4e_cn"
    }

    /** ehk 缓存：(凭据 cookie 串, e_hk4e_token)。换账号 / 失效即清。 */
    private var ehkCache: Pair<String, String>? = null

    /**
     * 查询任意玩家的大世界头像并下载原图字节。
     * 除 [WorldAvatarOutcome.NotLoggedIn] 外的失败都如实返回，绝不兜底第三方源（用户裁决）。
     */
    suspend fun fetchAvatar(targetUid: Long): WorldAvatarOutcome {
        val cred = credential() ?: return WorldAvatarOutcome.NotLoggedIn
        val aid = QrLoginSession.extractCookieValue(cred.cookie, "account_id")
        val cookieToken = QrLoginSession.extractCookieValue(cred.cookie, "cookie_token")
        if (aid.isNullOrBlank() || cookieToken.isNullOrBlank()) {
            // 只记缺失事实，不记值（凭据脱敏纪律）。
            ArcoLog.w(TAG, "creator cookie 缺 account_id/cookie_token，无法走赛事域")
            return WorldAvatarOutcome.Failed(reason = "凭据缺字段")
        }

        var outcome = queryHomePage(cred, aid, cookieToken, targetUid)
        val retcode = (outcome as? WorldAvatarOutcome.Failed)?.retcode
        if (retcode != null && retcode in WORLD_RELOGIN_RETCODES) {
            ArcoLog.i(TAG, "other_home_page rc=$retcode，清 ehk 缓存重换一次")
            ehkCache = null
            outcome = queryHomePage(cred, aid, cookieToken, targetUid)
        }
        if (outcome !is WorldAvatarOutcome.Success) return outcome

        val bytes = try {
            downloadAvatarImageBytes(http, outcome.avatarUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "大世界头像图片下载失败（含一次重试）：${e.javaClass.simpleName}")
            return WorldAvatarOutcome.Failed(reason = "头像图片下载失败")
        }
        return outcome.copy(imageBytes = bytes)
    }

    /** 取 ehk（缓存 → badge login）并发起一次 other_home_page 查询。 */
    private suspend fun queryHomePage(
        cred: CreatorCallCredential,
        aid: String,
        cookieToken: String,
        targetUid: Long,
    ): WorldAvatarOutcome {
        val ehk = obtainEhkToken(cred, aid, cookieToken)
            ?: return WorldAvatarOutcome.Failed(reason = "badge login 失败")
        return try {
            val root = http.getJson(
                AuthHttp.HOST_HK4E_EVENT,
                PATH_OTHER_HOME_PAGE,
                query = mapOf(
                    "code" to generateCode(targetUid),
                    "badge_uid" to cred.gameUid,
                    "badge_region" to cred.region,
                    "game_biz" to GAME_BIZ,
                    "lang" to "zh-cn",
                ),
                headers = mapOf(
                    "Cookie" to "account_id=$aid; cookie_token=$cookieToken; e_hk4e_token=$ehk",
                ),
            )
            parseOtherHomePage(root)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WorldAvatarOutcome.Failed(reason = "赛事域请求失败")
        }
    }

    /**
     * badge login：`POST /common/badge/v1/login/account`，body 的 `uid` 是**字符串**（实测实参）。
     * 成功后从 Set-Cookie 提取 `e_hk4e_token`（64 字符）并按凭据 cookie 串缓存。
     */
    private suspend fun obtainEhkToken(
        cred: CreatorCallCredential,
        aid: String,
        cookieToken: String,
    ): String? {
        ehkCache?.let { (key, value) -> if (key == cred.cookie) return value }
        return try {
            val body = buildJsonObject {
                put("region", cred.region)
                put("uid", cred.gameUid)
                put("game_biz", GAME_BIZ)
            }
            val response = http.postJsonWithHeaders(
                AuthHttp.HOST_TAKUMI,
                PATH_BADGE_LOGIN,
                body = body,
                headers = mapOf("Cookie" to "account_id=$aid; cookie_token=$cookieToken"),
            )
            http.requireRetcode(response.json)
            val ehk = extractSetCookieValue(response.headers, "e_hk4e_token")
                ?.takeIf { it.isNotBlank() }
            if (ehk == null) {
                ArcoLog.w(TAG, "badge login rc=0 但未取到 e_hk4e_token")
                null
            } else {
                ehkCache = cred.cookie to ehk
                // 只记长度，绝不记 token 值（凭据脱敏纪律）。
                ArcoLog.i(TAG, "badge login 成功，e_hk4e_token 长度=${ehk.length}")
                ehk
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "badge login 失败：${e.javaClass.simpleName}")
            null
        }
    }

    /** 从多个 Set-Cookie 响应头里找 `name=value`（取分号前的值；头名大小写不敏感）。 */
    private fun extractSetCookieValue(headers: Map<String, List<String>>, name: String): String? {
        for ((key, values) in headers) {
            if (!key.equals("set-cookie", ignoreCase = true)) continue
            for (raw in values) {
                val prefix = "$name="
                val trimmed = raw.trim()
                if (!trimmed.startsWith(prefix)) continue
                val value = trimmed.substring(prefix.length).substringBefore(';')
                if (value.isNotBlank()) return value
            }
        }
        return null
    }
}
