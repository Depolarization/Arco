package com.gimw.arco.data.auth

import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.platform.elapsedRealtimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

/**
 * stoken → `binding/api/genAuthKey` → `ugc_login/v1/client/ugc_token` 的换取、缓存与续期。
 *
 * ## 已验证链路（取自本工程权威研究结论 §8.30「authkey 纯服务端自签已打通」，实测 0.39 s）
 *
 * ```
 * ① App 版扫码           → stoken + mid + aid（见 QrLoginSession）
 * ② 5 字段 stoken cookie → GET  api-takumi.mihoyo.com/account/auth/api/getLTokenBySToken
 *                          → ltoken(40)（§8.37 E1；Cookie 必须 5 字段齐全，否则 rc=-100）
 * ③ 角色发现             → GET  api-takumi.mihoyo.com/binding/api/getUserGameRolesByCookie
 *                          ?game_biz=hk4e_cn，Cookie = "ltoken=<v>; ltuid=<aid>"
 *                          → game_uid + region
 * ④ 自签 authkey         → POST api-takumi.mihoyo.com/binding/api/genAuthKey
 *                          Cookie = 5 字段 stoken cookie
 *                          body   = {auth_appid:"ugc_login", game_biz:"hk4e_cn", game_uid, region}
 *                          → authkey(344)
 * ⑤ 换 ugc_token         → GET  ugc.api.mihoyo.com/ugc_login/v1/client/ugc_token
 *                          ?authkey=..&auth_appid=ugc_login&authkey_ver=1&sign_type=2&lang=zh-cn
 *                          → ugc_token(48) + expire(43200) + uid + region
 * ```
 *
 * ## 本类修掉的两处**致命**协议错误（「扫码一直显示登录失败」的真根因）
 *
 * 1. **换票的 Cookie 用错了**。旧实现把 `genAuthKey` 的 Cookie 设成扫码拿到的 cookie 串。
 *    而网页版扫码（`/web/`）的 10 条 Set-Cookie 里**没有 `stoken`**（真机取证
 *    `含 stoken=false`），`genAuthKey` 因此返回 `rc=-100 登录状态失效`。
 *    正确做法：只发 5 字段 stoken cookie（[StoredCredential.stokenCookie]）。
 * 2. **`ugc_token` 的 host 与查询串都错了**。旧实现打 `api-takumi.mihoyo.com/ugc_login/v1/client/ugc_token?authkey=..`；
 *    官方该端点只在 **`ugc-api.mihoyo.com`** 上成立，且必须带
 *    `auth_appid=ugc_login` / `authkey_ver=1` / `sign_type=2` / `lang=zh-cn`
 *    （`auth_appid` 必须与签发 authkey 时一致，否则 `-1000431`）。
 *
 * ## 红线
 * 本类只发只读换取请求，绝不请求评论发布/回复/点赞/收藏等任何改变玩家状态的写端点；
 * stoken / authkey / ugc_token 只进内存与 [CredentialStore] 密文，不进日志、不进异常消息。
 */
class AuthManager(
    context: Any? = null,
    private val deviceIdProvider: DeviceIdStore,
    private val credentialStore: CredentialStore,
    private val http: AuthHttp = AuthHttp(),
) {

    companion object {
        /** 自签 authkey（§8.30 ④）。 */
        private const val PATH_GEN_AUTH_KEY = "/binding/api/genAuthKey"

        /** stoken → ltoken 派生（§8.37 E1）。**必须是 GET**，POST 返回 405。 */
        private const val PATH_GET_LTOKEN = "/account/auth/api/getLTokenBySToken"

        /** 角色发现（§8.37 A 实测：派生 ltoken + ltuid → rc=0，读出角色名）。 */
        private const val PATH_BINDING_ROLES = "/binding/api/getUserGameRolesByCookie"

        /** authkey → ugc_token（§8.30 ⑤，host 是 ugc-api 而**不是** api-takumi）。 */
        private const val PATH_UGC_TOKEN = "/ugc_login/v1/client/ugc_token"

        /**
         * stoken → V1 `cookie_token` 的**现行**端点（米游社 2.118.1 passport SDK）。
         *
         * 旧端点 `getCookieAccountInfoBySToken?stoken=&uid=` 已实测长期返回 `-464`，
         * 协议形态见 [buildCookieTokenExchangeBody]。**POST**，DS 覆盖 body 原文。
         */
        private const val PATH_EXCHANGE = "/account/ma-cn-session/app/exchange"

        /** UGC 业务线的 `game_biz`（§8.30 body 实参）。 */
        private const val GAME_BIZ = "hk4e_cn"

        /**
         * `auth_appid` 必须是 `ugc_login`：官方对签发接口不校验，但 `ugc_login` 换 token 时
         * **只认 `ugc_login` 签发的 authkey**，其余取值一律 `-1000431`（§8.30 实测表）。
         */
        private const val AUTH_APPID_UGC_LOGIN = "ugc_login"

        /** 默认区服（官服）。渠道服（cn_qd01）由角色发现结果覆盖。 */
        private const val DEFAULT_REGION = "cn_gf01"

        /** 米游社网页/App 共用的 app_id（GIGI `AuthManager.QR_APP_ID`，同一取值）。 */
        private const val APP_ID = "bll8iq97cem8"

        private const val APP_VERSION = "2.71.1"
        private const val CLIENT_TYPE_APP = "2"
        private const val CLIENT_TYPE_GAME = "5"

        /** 诊断日志 tag（只记结论与 retcode，绝不记 token / cookie 值）。 */
        private const val TAG = "ArcoAuth"
        private const val DEVICE_NAME = "MI 10"

        /** ugc_token 的 TTL 字段名实测为 `expire`（秒）；兜底值取研究结论的 43200 秒。 */
        private const val UGC_TOKEN_TTL_FALLBACK_SEC = 43_200L
        private const val MIN_TOKEN_TTL_SEC = 60L

        private val AUTHKEY_KEYS = arrayOf("authkey", "auth_key", "auth_key_new")
        private val TOKEN_KEYS = arrayOf("ugc_token", "token", "client_token")
        private val TOKEN_TTL_KEYS = arrayOf("expire", "expires_in", "expire_in", "ttl")
    }

    /** 单飞：并发 ensureFreshToken 只会真正换取一次。 */
    private val refreshMutex = Mutex()

    /**
     * 内存凭据缓存，减少 Keystore 往返；只在本进程存活，退出即清。
     *
     * 🔴 F1 串号根治：缓存命中前必须校验「盘上活跃键」（唯一事实源），跨实例切号后
     * 本实例的陈旧副本会被自动弃用 —— 实现与存在理由见 [ActiveRecordCache]。
     */
    private val recordCache = ActiveRecordCache(
        activeKey = { credentialStore.activeAccountKey() },
        load = { key -> credentialStore.load(key) },
    )

    /**
     * 创作者中心 Cookie 的派生缓存：`stokenCookie → "cookie_token=…; account_id=…"`。
     * 以 `stokenCookie` 作键 ⇒ 重新登录换 cookie 后自动失效；登出时显式清空。
     */
    @Volatile
    private var creatorCookieCache: Pair<String, String>? = null

    /**
     * [creatorCookieCache] 的单飞状态：`stokenCookie → 该键上正在进行的派生`。
     *
     * 只在 [creatorCookieStateMutex] 临界区内读写。临界区**只动状态**，
     * 网络换取一律在锁外完成（2026-10-03 只读审查 P2-1：原先是「读-判-写不持锁」，
     * 并发下每个调用方都各发一次 `app/exchange`）。
     *
     * 🔴 必须比对键：换账号时旧账号的在飞派生**绝不能**被新账号复用，
     * 否则「有在飞就等它」会留下把 A 的 `cookie_token` 当成 B 的用的串号窗口。
     */
    private val creatorCookieStateMutex = Mutex()
    private var creatorCookieInFlight: Pair<String, CompletableDeferred<String?>>? = null

    /**
     * 最近一次鉴权失败状态（[AuthState.ReloginRequired] / [AuthState.TransientFailure] 等）。
     *
     * 🔴 为什么是 StateFlow 而不是裸 `@Volatile var`：会话中途的凭据失效**必须能被 UI 观察到**。
     * 裸字段只有 `currentState()` 主动读时才起作用，而门控只在冷启动读一次 ⇒ 「用着用着掉线」
     * 这条路径上没有任何东西会去看它，官方明确拒绝的结论就烂在内存里。
     * 改成 flow 之后，既有全部赋值点与 `currentState()` 的读法**一行都不用改**（属性 getter/setter
     * 代理），同时多出一条可订阅的通道 —— 不另造第二套状态，避免两处真相。
     *
     * ⚠️ 本字段只是**上一次失败的记录**，不是「当前登录态」的权威判定；权威判定仍是 [currentState]
     * （它会拿盘上凭据与过期时间来覆盖这里）。UI 订阅本字段只用于「出过事」的信号，不据此踢人。
     */
    private val _authFailureSignal = MutableStateFlow<AuthState?>(null)

    /**
     * 鉴权失败的可观察通道（null = 上一次读取没有失败记录）。
     *
     * 与 [currentState] 的区别：本通道**如实透出** `TransientFailure`（网络抖动），
     * 而 [currentState] 在凭据仍在盘上时会把 `TransientFailure` 覆盖成 `Authorized`。
     * ⇒ 订阅方必须自己按状态类型分叉（`ReloginRequired` = 要重新扫码，`TransientFailure` = 稍后重试即可），
     * 不得把本通道的任何非 null 值当成「要重新扫码」（红线：单次网络失败不得踢下线）。
     */
    val authFailureSignal: StateFlow<AuthState?> = _authFailureSignal.asStateFlow()

    private var lastError: AuthState?
        get() = _authFailureSignal.value
        set(value) {
            _authFailureSignal.value = value
        }

    /**
     * 本进程见过的最大单调时钟值，用于检测墙钟回拨。
     *
     * [elapsedRealtimeMillis] 只会单调递增（设备重启/关机后才归零），
     * 而 [System.currentTimeMillis] 可被用户或系统往回拨。
     * 因此：若本次读到的 `elapsedRealtime` **小于**上次记录的值，说明墙钟被往回拨了，
     * 此刻所有依赖 `currentTimeMillis()` 的到期判断都不可信，必须强制重取 token。
     */
    @Volatile
    private var lastElapsedRealtime = 0L

    /**
     * 判断墙钟是否被回拨。
     *
     * 两个条件任一成立即视为回拨：
     * 1. 单调时钟读数比本进程上次见到的**变小**（正常情况下它只增不减）；
     * 2. 当前墙钟**早于**该凭据已落盘的 `updatedAt` —— 凭据是过去写的，
     *    现在读出来的时间却更早，只可能是时钟被调回去了。
     *
     * 设备重启后 `elapsedRealtime` 归零会使条件 1 误判一次，
     * 代价仅仅是**多换取一次 token**（只读的换取请求，不改变任何玩家状态），
     * 远小于「用一个已被作废的 token 反复失败」的后果。这个取舍是刻意的。
     */
    private fun clockWentBackwards(record: StoredCredential): Boolean {
        val elapsed = elapsedRealtimeMillis()
        val wentBack = elapsed < lastElapsedRealtime
        lastElapsedRealtime = maxOf(lastElapsedRealtime, elapsed)
        if (wentBack) return true
        val now = System.currentTimeMillis()
        return record.updatedAt > 0L && now < record.updatedAt
    }

    // ------------------------------------------------------------------ 公开接口

    /**
     * 用扫码拿到的 stoken 走「派生 ltoken → 角色发现 → genAuthKey → ugc_token」，
     * 成功后加密落盘并设为活跃账户。
     *
     * @param stokenCookie 5 字段 stoken cookie（[LoginCredentials.stokenCookie]）。
     *   这是换取链路**唯一**可用的凭据；为空时退回旧行为（拿 cookieString 去换，必然 -100），
     *   由调用方在 UI 上引导重新扫码。
     * @param gameUid 原神**角色** UID。为 null 时经角色发现接口获取；
     *   **绝不拿米游社 account_id 冒充 game_uid**（两者数值不同，混用会 `1016 角色还未绑定通行证账号`）。
     */
    suspend fun login(
        stoken: String?,
        gameUid: String? = null,
        loginToken: String? = null,
        cookieString: String? = null,
        accountId: String? = null,
        region: String = DEFAULT_REGION,
        stokenCookie: String? = null,
    ): LoginResult {
        if (stokenCookie.isNullOrBlank() && cookieString.isNullOrBlank() && stoken.isNullOrBlank()) {
            return LoginResult.Failure(AuthErrorCode.CREDENTIAL_INVALID, "缺少登录凭据，请先扫码登录")
        }
        return try {
            val role = when (val lookup = discoverRole(
                stokenCookie = stokenCookie,
                cookieString = cookieString,
                accountId = accountId,
                preferredRegion = region,
            )) {
                is RoleLookup.Found -> lookup.role
                RoleLookup.Missing -> return LoginResult.Failure(
                    AuthErrorCode.PROTOCOL_CHANGED,
                    "未能从官方角色接口发现同账号的原神角色，无法完成换票",
                )
                RoleLookup.Unreachable -> return LoginResult.Failure(
                    AuthErrorCode.NETWORK_FAILED,
                    "登录失败，请重试",
                )
            }
            val resolvedGameUid = gameUid?.takeIf { it.isNotBlank() } ?: role.gameUid
            if (resolvedGameUid.isNullOrBlank()) {
                return LoginResult.Failure(
                    AuthErrorCode.PROTOCOL_CHANGED,
                    "未能从官方角色接口发现同账号的原神角色，无法完成换票",
                )
            }
            val resolvedRegion = role.region?.takeIf { it.isNotBlank() } ?: region
            val accountKey = try {
                credentialStore.accountKeyFor(resolvedGameUid, accountId, cookieString, loginToken)
            } catch (e: IllegalArgumentException) {
                return LoginResult.Failure(AuthErrorCode.CREDENTIAL_INVALID, "缺少可用的账户标识")
            }
            val exchanged = exchangeUgcToken(
                stokenCookie = stokenCookie,
                gameUid = resolvedGameUid,
                region = resolvedRegion,
            )
            val record = StoredCredential(
                accountKey = accountKey,
                gameUid = resolvedGameUid,
                stoken = stoken,
                loginToken = loginToken,
                cookieString = cookieString,
                accountId = accountId,
                ugcToken = exchanged.token,
                ugcTokenExpireAt = exchanged.expireAtMillis,
                stokenExpireAt = 0L, // 生命周期未实测（已观测 ≥5 天），不假装知道
                updatedAt = System.currentTimeMillis(),
                // 同时记录单调时钟锚点，供以后检测墙钟回拨（见 clockWentBackwards）。
                updatedAtElapsedRealtime = elapsedRealtimeMillis(),
                stokenCookie = stokenCookie,
                // 区服以官方下发为准（ugc_token 响应带回），其次取角色发现结果。
                region = exchanged.region ?: resolvedRegion,
            )
            if (!credentialStore.save(record)) {
                return LoginResult.Failure(AuthErrorCode.CREDENTIAL_INVALID, "凭据加密存储不可用，无法登录")
            }
            credentialStore.setActiveAccount(accountKey)
            recordCache.put(record)
            // 换账号 ⇒ 上一账号的派生 cookie 必须当场作废（键里含 stoken，留着也必然 miss，
            // 但残留一条旧凭据在内存里不干净；2026-10-03 只读审查 P2-2）。
            creatorCookieCache = null
            lastError = null
            // 成功路径也要留痕：原先 login 全程零日志，「换票成功」与「根本没调用」在 logcat 里长得一样。
            // 2026-10-31 用户裁决：UID 非隐私，日志明文；仍不含任何凭据值（token 家族保持长度化）。
            ArcoLog.i(TAG, "login 成功：uid=${record.gameUid ?: "未知"} token 到期=${record.ugcTokenExpireAt}")
            LoginResult.Success(accountKey, record.uidMasked(), record.ugcTokenExpireAt)
        } catch (e: AuthHttp.AuthException) {
            lastError = stateForFailure(e.code, e.message)
            LoginResult.Failure(e.code, e.message ?: "登录失败", e.retcode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = AuthState.TransientFailure("登录失败")
            LoginResult.Failure(AuthErrorCode.NETWORK_FAILED, "登录失败")
        }
    }

    /**
     * 二维码登录闭环：跑 [QrLoginSession] 状态机，确认成功后立刻接换票链路。
     * UI 只需要把 [onState] 接到页面渲染上；中间态不落日志、不显示凭据明文。
     */
    suspend fun loginByQrCode(
        session: QrLoginSession = QrLoginSession(http, deviceIdProvider),
        onState: (QrState) -> Unit = {},
    ): LoginResult {
        return when (val terminal = session.runSession(onState)) {
            is QrState.Succeeded -> {
                val c = terminal.credentials
                // ⚠️ stokenCookie 必须一路传下去：genAuthKey 只认 5 字段 stoken cookie
                // （实测：只发 stoken 单字段、或发不含 stoken 的网页 cookie → rc=-100）。
                login(
                    stoken = c.stoken,
                    gameUid = c.gameUid,
                    loginToken = c.loginToken,
                    cookieString = c.cookieString,
                    accountId = c.accountId,
                    stokenCookie = c.stokenCookie,
                )
            }
            is QrState.Failed -> LoginResult.Failure(terminal.code, terminal.message, terminal.retcode)
            is QrState.Expired -> LoginResult.Failure(AuthErrorCode.EXPIRED, terminal.reason)
            is QrState.Cancelled -> LoginResult.Failure(AuthErrorCode.CANCELLED, terminal.reason)
            else -> LoginResult.Failure(AuthErrorCode.NOT_LOGGED_IN, "扫码未完成")
        }
    }

    /**
     * 形态 A · 确认接力（2026-11-01 扫码授权）：以**当前活跃账号**确认一个外来登录票据。
     *
     * 兄弟应用显示自己的米哈游登录码 → 用户在 Arco 扫码 → 这里以当前账号身份调
     * scanQRLogin + confirmQRLogin 把票据绑到该账号 → 兄弟应用轮询到 Confirmed 后
     * **自己派生、自己保管**凭据。**零凭据传输、不经过 SDK。**
     *
     * 🔴 不静默：调用方必须先让用户看到「将以 {当前账号} 确认」（见 ScanEntryActivity 确认页）。
     * 🔴 未登录（无活跃账号 / 无 stokenCookie）直接返回 [ConfirmResult.NotLoggedIn]，
     *    不去发一个必然失败的请求。
     */
    suspend fun confirmQrLogin(
        ticket: String,
        /** 出码方二维码 URL 里的 `token_types`；1 = stoken（官方登录码的常态取值）。 */
        tokenTypes: Int = 1,
    ): ConfirmResult {
        if (ticket.isBlank()) return ConfirmResult.Failed("票据为空")
        val key = credentialStore.activeAccountKey() ?: return ConfirmResult.NotLoggedIn
        val record = credentialStore.load(key) ?: return ConfirmResult.NotLoggedIn
        val stokenCookie = record.stokenCookie?.takeIf { it.isNotBlank() }
            ?: return ConfirmResult.NotLoggedIn
        return try {
            QrLoginSession(http, deviceIdProvider).confirmLoginTicket(ticket, stokenCookie, tokenTypes)
            ConfirmResult.Success
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: AuthHttp.AuthException) {
            // 已脱敏；把官方码翻成用户能懂的一句话，其余保留原 message。
            val friendly = when (e.retcode) {
                -3001 -> "该登录码不可确认（可能已失效），请让对方重新生成"
                -3501 -> "登录码已过期，请让对方重新生成"
                -3505 -> "该登录码已被取消"
                else -> null
            }
            ConfirmResult.Failed(friendly ?: (e.message ?: "确认失败"))
        } catch (e: Exception) {
            ConfirmResult.Failed("确认失败")
        }
    }

    /** 确认接力的结果（UI 只按这三态分流，不猜错误类型）。 */
    sealed interface ConfirmResult {
        data object Success : ConfirmResult
        data object NotLoggedIn : ConfirmResult
        data class Failed(val message: String) : ConfirmResult
    }

    /** 当前鉴权状态（未登录 / 已授权 / 正在续期 / 需重登 / 临时失败 / 协议变更）。 */
    suspend fun currentState(): AuthState {
        val record = currentRecord()
        if (record == null) {
            return lastError ?: AuthState.SignedOut
        }
        val err = lastError
        if (err is AuthState.ReloginRequired || err is AuthState.ProtocolChanged) return err
        return if (record.ugcTokenUsable()) {
            AuthState.Authorized(
                accountKey = record.accountKey,
                uidMasked = record.uidMasked(),
                tokenExpiresAt = record.ugcTokenExpireAt,
                stokenExpireKnown = record.stokenExpireAt > 0L,
                // 角色 UID 明文：UI 展示与官方端点入参用。见 AuthState.Authorized.gameUid 的 KDoc ——
                // 游戏 UID 不是隐私信息（用户 2026-10-03 裁定），解除的是 UID 打码，不是凭据脱敏。
                gameUid = record.gameUid?.takeIf { it.isNotBlank() },
            )
        } else {
            AuthState.Refreshing(
                record.accountKey,
                record.uidMasked(),
                record.gameUid?.takeIf { it.isNotBlank() },
            )
        }
    }

    /** 退出登录：清除活跃账户密文与 Keystore 密钥，同时清内存缓存。 */
    suspend fun logout(accountKey: String? = null) {
        credentialStore.clear(accountKey)
        recordCache.invalidate()
        creatorCookieCache = null
        lastError = AuthState.SignedOut
    }

    /**
     * 作废缓存的 `ugc_token`：🔴 **只**清 [StoredCredential.ugcToken] 与其
     * [StoredCredential.ugcTokenExpireAt]，账号 / Keystore 密钥 / stoken / stokenCookie /
     * cookieString / region / updatedAt **一律不动**（对照 [logout]：后者连密文带 Keystore 密钥一起删，
     * 绝不能拿来当「清 token」用）。
     *
     * 为什么需要这个方法（R12A4 的根治对象）：
     * [StoredCredential.ugcTokenUsable] 只看 TTL，而「本地 TTL 说有效」与「官方已不认这条 token」
     * **可以同时成立**（R12A3 实测：TTL 剩余 8.54 h、三处页面全错误态）。此时 [ensureFreshToken]
     * 会一直原样返回同一条被拒的 token、永不重签 ⇒ 页面永久卡在错误态，直到 12 h 后 TTL 自然过期
     * 才自愈。把 `usable` 打成 false，下一次 [ensureFreshToken] 就走 stokenCookie → genAuthKey →
     * ugc_token 的**纯服务端重取**（R12A3 已证无需扫码）。
     *
     * 2026-10-25 审计 A4 后生产代码零调用方（网关回调已改走定向版 [invalidateUgcTokenFor]），
     * 仅为兼容保留；新代码勿再使用（作废的必须是「发出该 token 的那条凭据」，不是活跃账号）。
     *
     * 🔴 实现改走 [CredentialStore.clearUgcToken]（R12A10 / M5）：它**读盘上最新记录**再只清 token，
     * 取代旧的「[currentRecord] 取 `cached` → copy → [CredentialStore.save] 写整条」。旧路径的缺陷是
     * **跨实例读-改-写**：本进程有多个 AuthManager 实例（GateViewModel / RecordsViewModel /
     * SyncOrchestrator 平台装配等各持一个，AvatarToolSheet 亦自建），各持独立
     * `cached`，用陈旧内存副本写回整条会把另一实例刚续期的 stoken/region/updatedAt 一起回退。新路径
     * 从盘起读、只对 token 这一个字段做增量 ⇒ 不回退其它字段。
     *
     * 落盘后把 [recordCache] 失效，让下一次 [currentRecord] 从盘重读「已无 token、但登录仍完好」的最新
     * 记录 —— 内存与盘对齐，也不再拿本实例旧副本遮住其它实例的写入。
     *
     * 与 [refreshMutex] 共用同一把锁：否则可能插进一次正在进行的续期中间，把刚拿到的新 token
     * 又抹掉（锁序仍是 GatewayClient.mutex → refreshMutex，与 [ensureFreshToken] 同向，不会成环）。
     *
     * @return 是否真的改变了**盘上**状态；已是失效态 / 读不到记录 → false，调用方据此避免无谓重签。
     */
    suspend fun invalidateUgcToken(): Boolean = refreshMutex.withLock {
        // 只清 token 不会掉登录态：CredentialStore.decodePayload 的「全空即无效」判据里
        // stoken / stokenCookie / cookieString 仍在 ⇒ 这条记录依然有效；且 clearUgcToken 落盘走
        // 非破坏性路径，失败只返回 false，绝不删 Keystore。
        val changed = credentialStore.clearUgcToken()
        recordCache.invalidate()
        if (changed) {
            // 与全类口径一致：只记布尔，零明文凭据。
            ArcoLog.i(TAG, "ugc_token 已作废（读盘最新→只清token→非破坏性落盘）：账号/stoken/Keystore 未动=true")
        } else {
            ArcoLog.d(TAG, "ugc_token 作废：盘上记录本就无有效 token 或读不到，状态未改变")
        }
        changed
    }

    /**
     * FreshToken 的返回形态（仅本类内部；对外用 [UgcCredentialUnavailableException] 传递失败类别，
     * 其携带的失败枚举见文件底部的 [UgcCredentialFailure]）。三种事实：
     * - [UgcCredentialFailure.NoCredential]：真的没有可用凭据（未登录 / 缺 stokenCookie / 缺角色 UID /
     *   缺 region）⇒ 引导登录是对的。
     * - [UgcCredentialFailure.RefreshFailed]：已登录，但向官方换取新 token 失败（网络 / 官方拒绝）⇒
     *   登录态仍在，**不得**引导扫码。
     * - [UgcCredentialFailure.PersistFailed]：换取**成功但落盘失败**（[CredentialStore.save] 返回 false）⇒
     *   与 RefreshFailed **不同**：save 的失败分支按既有语义会 `deleteEntries` 清掉该账户密文与 Keystore 密钥，
     *   故**不能**宣称「登录态仍在」；交给独立的第三档文案（既不谎报存活、也不无条件赶用户扫码）。
     */
    private sealed class FreshToken {
        class Ok(val token: String) : FreshToken()

        /**
         * [explicitRejection] = 官方**明确**给出的非成功结论（retcode≠0 / 凭据类错误码 / HTTP 401·403），
         * 与「网络抖动、超时、被拒重定向」区分开。R16 N4 的强制态**只**认前者：
         * 红线「单次网络失败不得踢下线」（见 `ui/login/AppGate.kt` 的既有注释）。
         */
        class Failed(val reason: UgcCredentialFailure, val explicitRejection: Boolean = false) : FreshToken()
    }

    /**
     * 取一个当前有效的 ugc_token：有效期内直接返回（内存或密文缓存），过期自动重取。
     *
     * 保持对外契约不变（INTERFACES-2 列的公共签名 `suspend fun ensureFreshToken(): String?`）：
     * 成功返回 token，任何失败返回 null。失败**类别**由 [ugcCallCredential] 经
     * [ensureFreshTokenDetailed] 单独取得，本包装只为兼容旧调用方而丢弃它。
     */
    suspend fun ensureFreshToken(): String? =
        (ensureFreshTokenDetailed() as? FreshToken.Ok)?.token

    /**
     * [ensureFreshToken] 的**带原因**版本（R12A10 / M4）：把三种失败事实分开，其余逻辑与旧体**逐行一致**
     * （含 [lastError] 赋值，确保 [currentState] 口径不变）。网络失败时保留原凭据、不误删。
     */
    private suspend fun ensureFreshTokenDetailed(): FreshToken = refreshMutex.withLock {
        val record = currentRecord()
        if (record == null) {
            lastError = AuthState.ReloginRequired(AuthErrorCode.NOT_LOGGED_IN, "尚未登录，请先扫码")
            return FreshToken.Failed(UgcCredentialFailure.NoCredential)
        }
        if (record.ugcTokenUsable() && !clockWentBackwards(record)) {
            lastError = null
            val cachedToken = record.ugcToken
            return if (!cachedToken.isNullOrEmpty()) FreshToken.Ok(cachedToken)
            else FreshToken.Failed(UgcCredentialFailure.NoCredential)
        }
        // 重取是「用户看不见的动作」，而「本地 TTL 说有效」与「官方已不认这条 token」可以同时成立；
        // 不留痕就永远分不清「没重取」/「重取失败」/「重取成功但官方仍拒」。只打布尔/长度/毫秒，零明文。
        val oldToken = record.ugcToken
        ArcoLog.i(
            TAG,
            "重取触发：剩余毫秒=${record.ugcTokenExpireAt - System.currentTimeMillis()} " +
                "旧tokenLen=${oldToken?.length ?: 0} 有stokenCookie=${!record.stokenCookie.isNullOrBlank()} " +
                "有gameUid=${!record.gameUid.isNullOrBlank()}",
        )
        // 走到这里要么已过期，要么检测到墙钟回拨（到期判断不可信）——两种情况都强制重取。
        val credential = buildRenewalStokenCookie(record.stokenCookie, record.stoken, record.cookieString, record.accountId)
        if (credential.isNullOrEmpty()) {
            lastError = AuthState.ReloginRequired(AuthErrorCode.CREDENTIAL_INVALID, "缺少登录凭据，需要重新扫码")
            return FreshToken.Failed(UgcCredentialFailure.NoCredential)
        }
        val fresh = try {
            val gameUid = record.gameUid
            if (gameUid.isNullOrBlank()) {
                lastError = AuthState.ReloginRequired(AuthErrorCode.CREDENTIAL_INVALID, "凭据缺少角色 UID，需要重新扫码")
                return FreshToken.Failed(UgcCredentialFailure.NoCredential)
            }
            exchangeUgcToken(
                stokenCookie = credential,
                gameUid = gameUid,
                region = record.region ?: DEFAULT_REGION,
            )
        } catch (e: AuthHttp.AuthException) {
            ArcoLog.w(TAG, "重取失败：code=${e.code} rc=${e.retcode}")
            lastError = stateForFailure(e.code, e.message)
            // 已登录，只是这次向官方换取被拒 / 网络失败 ⇒ 不是「没登录」，不得引导扫码。
            // NETWORK_FAILED 之外的分类码都是官方**明确**给出的结论（含 -100 这类凭据拒绝），
            // 打成 explicitRejection=true 以区分「换不出来」与「网络抖动」。
            return FreshToken.Failed(
                UgcCredentialFailure.RefreshFailed,
                explicitRejection = e.code != AuthErrorCode.NETWORK_FAILED,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "重取失败：异常=${e.javaClass.simpleName}")
            lastError = AuthState.TransientFailure("token 续期失败")
            return FreshToken.Failed(UgcCredentialFailure.RefreshFailed)
        }
        val updated = record.copy(
            ugcToken = fresh.token,
            ugcTokenExpireAt = fresh.expireAtMillis,
            updatedAt = System.currentTimeMillis(),
            updatedAtElapsedRealtime = elapsedRealtimeMillis(),
            region = fresh.region ?: record.region,
        )
        // 🔴 2026-10-25 审计 A1：换取期间账号可能已被登出/移除。落盘前复检存在性（把秒级网络窗口收敛），
        //    与存储层 saveForRefresh 的原子闸互为冗余 —— 残余 TOCTOU 由后者在进程锁内封死。
        when (credentialStore.loadState(record.accountKey)) {
            is CredentialState.Ok -> {}
            else -> {
                ArcoLog.w(TAG, "续期完成但账号已登出/不可读，丢弃在飞结果（不复活凭据）")
                return FreshToken.Failed(UgcCredentialFailure.NoCredential)
            }
        }
        // 🔴 saveForRefresh（A1/A2 存储层闸）：盘上无此键拒绝复活；盘上比**快照时刻**（record.updatedAt，
        //    续期网络请求发起前取的值）更新的话拒绝陈旧整条 —— 重登刚写入的新 stoken 不被在飞旧续期回退。
        //    复审阻断项修正：基准不得用写盘时刻的 now()，否则该戳恒新于重登写入、判定失效。
        if (!credentialStore.saveForRefresh(updated, record.updatedAt)) {
            ArcoLog.w(TAG, "重取拿到新 token 但落盘被拒（账号已登出或盘上记录更新）")
            // 换取成功、落盘被拒。诚实标注：这不是「登录态一定还在」——交给第三档独立文案，
            // 既不谎报存活、也不无条件赶用户扫码。
            return FreshToken.Failed(UgcCredentialFailure.PersistFailed)
        }
        recordCache.put(updated)
        lastError = null
        // 静默续期是「用户看不见的成功」，不留痕就无法与「压根没续期」区分。
        // 2026-10-31 用户裁决：UID 非隐私，日志明文；token 仍只记长度（凭据红线不变）。
        ArcoLog.i(
            TAG,
            "ugc_token 续期成功：uid=${updated.gameUid ?: "未知"} 新tokenLen=${updated.ugcToken?.length ?: 0} " +
                "与旧值不同=${updated.ugcToken != oldToken}",
        )
        FreshToken.Ok(fresh.token)
    }

    /**
     * 定向作废（2026-10-25 审计 D2/A4）：只清 [accountKey] 这一条的 ugc_token。
     * 与 [invalidateUgcToken]（活跃账户版）相对——网关「token 失效」回调必须作废
     * **发出该 token 的那条凭据**，而不是「此刻活跃的」凭据（后者会误伤切号后的健康账号）。
     */
    suspend fun invalidateUgcTokenFor(accountKey: String): Boolean = refreshMutex.withLock {
        val changed = credentialStore.clearUgcToken(accountKey)
        recordCache.invalidate()
        ArcoLog.i(TAG, "ugc_token 定向作废：changed=$changed")
        changed
    }

    /**
     * 定向续期（2026-10-25 审计 D2/A4）：为 [accountKey] 这条凭据换取新 ugc_token。
     * 全程按该键读盘、**不经活跃账户** —— 切号窗口内为 A 号续期绝不会打到 B 号头上；
     * 交付的 token / uid / region 恒自同一条记录派生（[ugcCallCredential] 的同源保证由此成立）。
     * 有效期内直接返回缓存 token（与 [ensureFreshTokenDetailed] 同口径，含墙钟回拨强制重取）。
     * 仅当目标就是活跃账号时镜像 [ensureFreshTokenDetailed] 的 lastError 可观察性；
     * 定向到非活跃账号的失败不碰全局信号（那是活跃账号的状态位）。
     */
    suspend fun ensureFreshTokenFor(accountKey: String): UgcRenewal = refreshMutex.withLock {
        val record = try {
            credentialStore.load(accountKey)
        } catch (e: IllegalStateException) {
            // 桌面 DPAPI fail-fast 抛出：容器不可读 = 无法续期。按 RefreshFailed 处理（非显式拒绝）。
            return@withLock UgcRenewal.Failed(UgcCredentialFailure.RefreshFailed, explicitRejection = false)
        }
        if (record == null) {
            mirrorAuthFailure(
                accountKey,
                AuthState.ReloginRequired(AuthErrorCode.NOT_LOGGED_IN, "尚未登录，请先扫码"),
            )
            return@withLock UgcRenewal.Failed(UgcCredentialFailure.NoCredential, explicitRejection = false)
        }
        if (record.ugcTokenUsable() && !clockWentBackwards(record)) {
            val cached = record.ugcToken
            if (!cached.isNullOrEmpty()) {
                // 缓存命中同样是「成功」，清活跃目标的失败信号（复审建议5，与 detailed 口径对齐）。
                if (credentialStore.activeAccountKey() == accountKey) lastError = null
                return@withLock UgcRenewal.Ok(cached)
            }
            return@withLock UgcRenewal.Failed(UgcCredentialFailure.NoCredential, explicitRejection = false)
        }
        val credential = buildRenewalStokenCookie(record.stokenCookie, record.stoken, record.cookieString, record.accountId)
        if (credential.isNullOrEmpty() || record.gameUid.isNullOrBlank()) {
            mirrorAuthFailure(
                accountKey,
                AuthState.ReloginRequired(AuthErrorCode.CREDENTIAL_INVALID, "凭据缺少登录信息，需要重新扫码"),
            )
            return@withLock UgcRenewal.Failed(UgcCredentialFailure.NoCredential, explicitRejection = false)
        }
        try {
            val fresh = exchangeUgcToken(credential, record.gameUid, record.region ?: DEFAULT_REGION)
            val updated = record.copy(
                ugcToken = fresh.token,
                ugcTokenExpireAt = fresh.expireAtMillis,
                updatedAt = System.currentTimeMillis(),
                updatedAtElapsedRealtime = elapsedRealtimeMillis(),
                region = fresh.region ?: record.region,
            )
            if (!credentialStore.saveForRefresh(updated, record.updatedAt)) {
                mirrorAuthFailure(accountKey, AuthState.TransientFailure("token 续期落盘被拒"))
                return@withLock UgcRenewal.Failed(UgcCredentialFailure.PersistFailed, explicitRejection = false)
            }
            // 成功即清失败信号（与 ensureFreshTokenDetailed 口径对齐，复审建议5）——仅活跃目标。
            if (credentialStore.activeAccountKey() == accountKey) lastError = null
            UgcRenewal.Ok(fresh.token)
        } catch (e: AuthHttp.AuthException) {
            mirrorAuthFailure(accountKey, stateForFailure(e.code, e.message))
            UgcRenewal.Failed(
                UgcCredentialFailure.RefreshFailed,
                explicitRejection = e.code != AuthErrorCode.NETWORK_FAILED,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mirrorAuthFailure(accountKey, AuthState.TransientFailure("token 续期失败"))
            UgcRenewal.Failed(UgcCredentialFailure.RefreshFailed, explicitRejection = false)
        }
    }

    /** 仅当 [accountKey] 是活跃账号时把失败镜像进全局可观察信号（[authFailureSignal]）；否则不碰。 */
    private suspend fun mirrorAuthFailure(accountKey: String, state: AuthState) {
        if (credentialStore.activeAccountKey() == accountKey) {
            lastError = state
        }
    }

    /**
     * 按 gameUid 反查账户键（同步自愈/定向续期用）；查不到（未登录 / Unreadable）→ null。
     * 线性扫账号列表——本机账号个位数，成本可忽略；不读「活跃账户」，切号安全。
     */
    suspend fun accountKeyForGameUid(gameUid: String): String? {
        for (key in credentialStore.savedAccountKeys()) {
            when (val state = credentialStore.loadState(key)) {
                is CredentialState.Ok -> if (state.credential.gameUid == gameUid) return key
                else -> {}
            }
        }
        return null
    }

    /**
     * 供 GatewayClient 注入：返回调用 UGC 网关所需的**全部**鉴权字段。
     *
     * 为什么不能只给一个 token：官方网关的必需头有 4 个，其中
     * `X-Rpc-Ugc_login_uid` / `X-Rpc-Ugc_login_region` 缺任一即 `-1000433`（§8.2 实测）。
     * 少给 uid/region 会被官方归到「设备不一致」这一极具误导性的错误上。
     *
     * 🔴 失败**如何**告诉调用方（R12A10 / M4）：`credentialProvider` 的可空返回签名已被
     * 各客户端构造点与 `GatewayClient` 冻结（改签名会牵动禁改区 `ui` 目录），所以本访问器用
     * **抛出** [UgcCredentialUnavailableException]（携带 [UgcCredentialFailure]）来表达失败，
     * 由 `GatewayClient` 就地翻译成脱敏标记串 ⇒ UI 据此分档。
     *
     * 🔴 2026-10-25 审计 A4 重构：token 与 uid/region 必须**同源同账号**。旧实现 token 取自
     * 续期时点的活跃账号、uid/region 取自第二次 `currentRecord()`，切号窗口内两段可能错配
     * （A 的 token + B 的 uid 发往网关）。现改为：快照一条记录 → [ensureFreshTokenFor] 定向
     * 为**这条记录的 accountKey** 续期 → uid/region 取同一条记录；`onInvalid` 也定向作废同一条
     * （[invalidateUgcTokenFor]），不再作废「此刻活跃」的无关账号。中途切号时续期目标不变，
     * 交付的凭据依然是快照那条账号自己的 —— 调用方（同步链路）的活跃键护栏照常兜底。
     */
    val ugcCallCredential: suspend () -> UgcCallCredential?
        get() = credential@{
            val record = currentRecord()
                ?: throw UgcCredentialUnavailableException(UgcCredentialFailure.NoCredential)
            val uid = record.gameUid?.takeIf { it.isNotBlank() }
                ?: throw UgcCredentialUnavailableException(UgcCredentialFailure.NoCredential)
            val region = record.region?.takeIf { it.isNotBlank() }
                ?: throw UgcCredentialUnavailableException(UgcCredentialFailure.NoCredential)
            val token = when (val renewal = ensureFreshTokenFor(record.accountKey)) {
                is UgcRenewal.Ok -> renewal.token
                is UgcRenewal.Failed -> throw UgcCredentialUnavailableException(renewal.reason)
            }
            UgcCallCredential(
                token = token,
                uid = uid,
                region = region,
                onInvalid = { invalidateUgcTokenFor(record.accountKey) },
            )
        }

    /**
     * **L1（网页版 UGC 社区）调用所需的 Cookie 头**：`ltoken=<v>; ltuid=<aid>`。
     *
     * 🔴 与 [creatorCallCredential] 的 cookie 是**两套完全不同的凭据，绝不可混用**：
     *
     * - 本访问器 → 主机 `bbs-api.miyoushe.com`，路径前缀 `/community/ugc_community/web/api`
     *   （评论 / 搜索 / 推荐）。该链路认 V1 的 `ltoken` + `ltuid`。
     * - [creatorCallCredential] → 主机 `api-micreator.mihoyo.com`，前缀 `/kolugc_hch`
     *   （创作者中心）。该后台认 V1 的 `cookie_token` + `account_id`。
     *
     * 2026-10-03 真机穷尽实测：创作者中心**拒绝** `ltoken`+`ltuid`（`-100`），
     * 而 L1 评论/搜索链路用的正是这一套。两者混用会得到一个
     * 「明明登录了却报未登录」的诡异现象。
     *
     * ⚠️ 本访问器**不缓存**：每次调用都会走一次 [deriveLToken] 网络换取
     * （与 [creatorCallCredential] 的 [creatorCenterCookie] 相反，后者按 stoken 键缓存并单飞）。
     */
    val l1WebCookie: suspend () -> String?
        get() = {
            currentRecord()?.let {
                l1WebCookieValue(it.stokenCookie, it.accountId)
            }
        }

    /**
     * 供 MicreatorClient 注入：创作者中心（`api-micreator.mihoyo.com/kolugc_hch`）所需的凭据。
     *
     * Cookie 形如 **`cookie_token=<v>; account_id=<aid>`**（V1 的正确配对），由 [creatorCenterCookie]
     * 从 stoken 现场派生 ⇒ **与 ugc_token 共用同一次 App 版扫码登录**，不需要用户再扫一次网页版。
     *
     * 🔴 早期文档写的「`ltoken`+`ltuid`，可行性尚未验证」**已被 2026-10-03 真机穷尽实测推翻**：
     * `ltoken`+`ltuid` / `ltoken_v2`+`ltmid_v2` / 原始 stoken cookie 一律 `-100`，
     * 只有 `cookie_token`+`account_id` 返回 `0`。详见 [creatorCenterCookie] 的实测表。
     *
     * 取不到时返回 null，由调用方如实报错；**绝不猜、绝不退回 ltoken**。
     */
    val creatorCallCredential: suspend () -> CreatorCallCredential?
        get() = credential@{
            val record = currentRecord() ?: return@credential null
            val cookie = creatorCenterCookie(record).value ?: return@credential null
            val uid = record.gameUid?.takeIf { it.isNotBlank() } ?: return@credential null
            val region = record.region?.takeIf { it.isNotBlank() } ?: return@credential null
            CreatorCallCredential(cookie = cookie, gameUid = uid, region = region)
        }

    /**
     * T13：按 accountKey **定向**取创作者中心凭据；读不到就返回 null（不抛、不猜）。
     *
     * 与 [creatorCallCredential] 的唯一差别是「记录从哪儿来」：本方法按 key 直接读盘，
     * **不读活跃账号、不切活跃账号、不碰 recordCache** ⇒ 切号竞态下（用户刚点切换，
     * 而后台同步仍在为另一个 UID 换票）拿到的仍是**目标 UID 自己的**凭据。
     * 🔴「先切活跃账号再取」是事故形态，绝不能那样做。
     *
     * 组装逻辑与 [creatorCallCredential] 逐字一致：`cookie_token` 由 [creatorCenterCookie]
     * 从 record.stokenCookie 现场派生（派生缓存按 stokenCookie 作键 ⇒ 与谁是活跃账号无关，
     * 换登录自动失效），因此按 key 定向派生是安全的。
     */
    suspend fun creatorCallCredentialFor(accountKey: String): CreatorCallCredential? {
        val record = loadCredential(accountKey) ?: return null
        val cookie = creatorCenterCookie(record).value ?: return null
        val uid = record.gameUid?.takeIf { it.isNotBlank() } ?: return null
        val region = record.region?.takeIf { it.isNotBlank() } ?: return null
        return CreatorCallCredential(cookie = cookie, gameUid = uid, region = region)
    }

    suspend fun creatorCenterCookieFor(accountKey: String): DerivedLayerValue {
        val record = loadCredential(accountKey) ?: return DerivedLayerValue(null, DerivationVerdict.Absent)
        return creatorCenterCookie(record)
    }

    /** 供 GatewayClient 注入：与换取 ugc_token 必须使用同一个 device_id。 */
    val deviceId: suspend () -> String
        get() = { deviceIdProvider.deviceId() }

    // ------------------------------------------------------------------ 多账号

    /**
     * 按 accountKey 读取一条凭据（只读，不改活跃账户）。
     *
     * 供账号列表展示掩码 UID 用 —— 少了它，`LoginBackend.listAccounts()` 只能返回空 UID，
     * 界面上会出现「本机明明存着这个账号，却显示官方未返回」的荒谬结果。
     */
    suspend fun loadCredential(accountKey: String): StoredCredential? =
        credentialStore.load(accountKey)

    /**
     * T1：账号列表用的**三态**读取（语义见 [CredentialStore.loadState]）。
     * 与 [loadCredential] 的区别不是「多返回一个字段」，而是**事实不同**：
     * `null` 分不清「没登录」与「有密文但这次读不出来」，后者被当成前者就会催生删密文 / 丢账号。
     */
    suspend fun loadCredentialState(accountKey: String): CredentialState =
        credentialStore.loadState(accountKey)

    /** 已保存的账号键列表（派生哈希），供多账号切换。 */
    suspend fun savedAccountKeys(): List<String> = credentialStore.savedAccountKeys()

    /** 当前活跃账号键；未登录返回 null。 */
    suspend fun activeAccountKey(): String? = credentialStore.activeAccountKey()

    /** 切换到指定账号：设为活跃并清除内存缓存以强制重新加载。 */
    suspend fun switchAccount(accountKey: String) {
        credentialStore.setActiveAccount(accountKey)
        recordCache.invalidate()  // 本实例即时失效；其它实例由 ActiveRecordCache 的活跃键校验兜底
        creatorCookieCache = null
        lastError = null
    }

    /**
     * 删除指定账号：清除密文与 Keystore 密钥。
     *
     * 若删除的是当前账号，切到剩余列表中的第一个；若没有剩余账号，退回未登录。
     * 绝不留「当前账号指向已删除账号」的悬空状态。
     */
    suspend fun removeAccount(accountKey: String) {
        val active = credentialStore.activeAccountKey()
        credentialStore.clear(accountKey)
        if (accountKey == active) {
            // 删除的是当前账号：切到剩余第一个，或清除活跃标记。
            val remaining = credentialStore.savedAccountKeys()
            if (remaining.isNotEmpty()) {
                credentialStore.setActiveAccount(remaining.first())
            }
            // 若 remaining 为空，clear() 已经清除了 active_account 标记。
        }
        recordCache.invalidate()
        creatorCookieCache = null
        lastError = null
    }

    // ------------------------------------------------------------------ 换取实现

    /** 角色发现结果：原神角色 UID + 所在区服。 */
    private data class Role(val gameUid: String, val region: String)

    /** 角色发现的三态结论（2026-10-25 审计 A5）：官方明确「没角色」≠ 这次没连上，不得混同。 */
    private sealed class RoleLookup {
        class Found(val role: Role) : RoleLookup()

        /** 官方给出非成功答复 / 列表为空 / 响应形状异常：按「未发现角色」处理。 */
        object Missing : RoleLookup()

        /** 网络/解析失败：没连上 ≠ 没角色，按网络失败处理（不引导无谓重扫）。 */
        object Unreachable : RoleLookup()
    }

    /**
     * 发现「与凭据同账号」的原神角色。
     *
     * 为什么必须用 `getUserGameRolesByCookie` 而**不是** `getGameRecordCard`：
     * 后者是「展示卡片」口径，实测会**静默丢掉渠道服（cn_qd01）角色**，导致渠道服用户被误判
     * 「未绑定」。绑定接口与米游社 App「我的角色」同源（GIGI V31 实测结论）。
     *
     * 为什么用派生的 `ltoken + ltuid` 而不是直接发 stoken cookie：
     * 该接口的可用凭证组合已被实测钉死为 `ltoken+ltuid`（V1）或 `ltoken_v2+ltmid_v2`（V2），
     * 匿名对照返回 `-100`（有鉴别力）；派生路径 `stoken → getLTokenBySToken` 同样实测 rc=0。
     *
     * 三态返回（A5）：只有 [RoleLookup.Missing] 才允许 login() 报「未发现角色」；
     * [RoleLookup.Unreachable]（网络/解析失败）必须如实按网络失败报 —— 旧实现把两者塌成一个 null，
     * 断网登录会被误导成「该账号没有角色（协议变更）」而反复重扫。
     */
    private suspend fun discoverRole(
        stokenCookie: String?,
        cookieString: String?,
        accountId: String?,
        preferredRegion: String,
    ): RoleLookup {
        val cookie = roleDiscoveryCookie(stokenCookie, cookieString, accountId)
        when {
            cookie.value != null -> {}
            cookie.verdict == DerivationVerdict.Transient -> return RoleLookup.Unreachable
            else -> return RoleLookup.Missing
        }
        val roleCookie = cookie.value
        return try {
            val root = http.getJson(
                AuthHttp.HOST_TAKUMI,
                PATH_BINDING_ROLES,
                query = mapOf("game_biz" to GAME_BIZ),
                headers = takumiHeaders(CLIENT_TYPE_APP, roleCookie, withDs = true),
            )
            val retcode = root.intOf("retcode")
            if (retcode != 0) {
                ArcoLog.w(TAG, "角色发现失败 retcode=$retcode")
                return if (retcode != null) RoleLookup.Missing else RoleLookup.Unreachable
            }
            val list = root.objOf("data")?.get("list") as? JsonArray ?: return RoleLookup.Missing
            val roles = list.mapNotNull { it as? JsonObject }
                .filter { it.stringOf("game_biz") == GAME_BIZ }
                .mapNotNull { obj ->
                    val uid = obj.stringOf("game_uid")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val region = obj.stringOf("region")?.takeIf { it.isNotBlank() } ?: DEFAULT_REGION
                    Role(uid, region)
                }
            // 优先官方默认服，其次任一角色（渠道服账号只绑 cn_qd01 时也能登进去）。
            roles.firstOrNull { it.region == preferredRegion }?.let { RoleLookup.Found(it) }
                ?: roles.firstOrNull()?.let { RoleLookup.Found(it) }
                ?: RoleLookup.Missing
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 网络/解析失败 ≠「没角色」：如实按网络失败上报（A5）。
            RoleLookup.Unreachable
        }
    }

    /**
     * 拼角色发现用的 Cookie。
     *
     * 优先用现行 passport SDK 从 stoken 派生 `ltoken_v2 + ltmid_v2`；旧接口保留为回退，
     * 兼容仍接受 V1 派生链路的老凭据。V2 SToken 会被旧接口以正数 1002 拒绝。
     */
    private suspend fun roleDiscoveryCookie(
        stokenCookie: String?,
        cookieString: String?,
        accountId: String?,
    ): DerivedLayerValue {
        val stoken = stokenCookie?.takeIf { it.isNotBlank() }
            ?.let { QrLoginSession.extractCookieValue(it, "stoken") }
        val mid = stokenCookie?.takeIf { it.isNotBlank() }?.let {
            QrLoginSession.extractCookieValue(it, "mid")
                ?: QrLoginSession.extractCookieValue(it, "account_mid_v2")
        }
        if (stoken != null && mid != null) return deriveLTokenV2(stoken, mid)
        if (!stokenCookie.isNullOrBlank()) {
            return deriveLToken(stokenCookie, accountId)
        }
        return if (isValidRoleDiscoveryCookie(cookieString)) {
            DerivedLayerValue(cookieString, DerivationVerdict.Derived)
        } else {
            DerivedLayerValue(null, DerivationVerdict.Absent)
        }
    }

    private suspend fun l1WebCookieValue(stokenCookie: String?, accountId: String?): String? {
        if (stokenCookie == null) return null
        return deriveLToken(stokenCookie, accountId).value
    }

    /** `stoken + mid → ltoken_v2`，用于兼容只接受 V2 凭据的扫码账号。 */
    private suspend fun deriveLTokenV2(stoken: String, mid: String): DerivedLayerValue = try {
        val body = buildLTokenV2ExchangeBody(stoken, mid)
        val headers = LinkedHashMap<String, String>(8)
        headers["x-rpc-app_id"] = APP_ID
        headers["x-rpc-client_type"] = CLIENT_TYPE_APP
        headers["x-rpc-app_version"] = APP_VERSION
        headers["x-rpc-sdk_version"] = "2.44.0"
        headers["x-rpc-account_version"] = "2.44.0"
        headers["x-rpc-game_biz"] = "bbs_cn"
        headers["DS"] = DsSigner.ds2Passport(body)
        val root = http.postJsonWithRawBody(
            AuthHttp.HOST_PASSPORT_MIHOYO,
            PATH_EXCHANGE,
            body,
            headers,
        )
        val retcode = root.intOf("retcode")
        when {
            retcode != null && retcode != 0 -> {
                ArcoLog.w(TAG, "ltoken_v2 派生失败 retcode=$retcode")
                DerivedLayerValue(null, DerivationVerdict.Rejected)
            }
            retcode == null -> {
                ArcoLog.w(TAG, "ltoken_v2 派生：响应缺少 retcode 字段")
                DerivedLayerValue(null, DerivationVerdict.Transient)
            }
            else -> {
                val value = parseLTokenV2Exchange(root, mid)
                if (value.isNullOrBlank()) {
                    ArcoLog.w(TAG, "ltoken_v2 派生：rc=0 但未取到可用的 V2 Cookie")
                    DerivedLayerValue(null, DerivationVerdict.Transient)
                } else {
                    ArcoLog.i(TAG, "ltoken_v2 派生成功")
                    DerivedLayerValue(value, DerivationVerdict.Derived)
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: AuthHttp.AuthException) {
        ArcoLog.w(TAG, "ltoken_v2 派生失败：code=${e.code} rc=${e.retcode}")
        DerivedLayerValue(
            null,
            if (e.code == AuthErrorCode.NETWORK_FAILED) DerivationVerdict.Transient
            else DerivationVerdict.Rejected,
        )
    } catch (e: Exception) {
        ArcoLog.w(TAG, "ltoken_v2 派生异常 ${e.javaClass.simpleName}")
        DerivedLayerValue(null, DerivationVerdict.Transient)
    }

    /**
     * `stoken → ltoken`（§8.37 E1）。
     * 硬约束：Cookie 必须 5 字段齐全；**必须 GET**（POST → 405）；不需要任何查询参数与 DS 头。
     *
     * R16 N4 起返回 [DerivedLayerValue]：调用方需要区分「官方明确不给」（[DerivationVerdict.Rejected]）
     * 与「只是没连上」（[DerivationVerdict.Transient]）—— 强制态只认前者（红线：单次网络失败不得踢下线）。
     * 旧的 `String?` 调用方一律取 `.value`，取值语义与改动前逐字一致。
     */
    private suspend fun deriveLToken(stokenCookie: String, fallbackAccountId: String? = null): DerivedLayerValue {
        val canonicalCookie = buildRenewalStokenCookie(stokenCookie, null, null, fallbackAccountId)
            ?: return DerivedLayerValue(null, DerivationVerdict.Absent)
        return try {
            val root = http.getJson(
                AuthHttp.HOST_TAKUMI,
                PATH_GET_LTOKEN,
                query = emptyMap(),
                headers = mapOf("Cookie" to canonicalCookie),
            )
            val retcode = root.intOf("retcode")
            when {
                // 官方**明确**回了非 0：这一层就是换不出来。只记 retcode，不含任何凭据。
                retcode != null && retcode != 0 -> {
                    ArcoLog.w(TAG, "ltoken 派生失败 retcode=$retcode")
                    DerivedLayerValue(null, DerivationVerdict.Rejected)
                }
                // 响应里没有 retcode：与协议假设不符，不足以断言官方拒绝 ⇒ 保守按不阻断处理。
                retcode == null -> {
                    ArcoLog.w(TAG, "ltoken 派生：响应缺少 retcode 字段")
                    DerivedLayerValue(null, DerivationVerdict.Transient)
                }
                else -> {
                    val value = parseLTokenV1Exchange(root, fallbackAccountId)
                    // rc=0 却取不到值：只说明**本工程的取值键**没命中（键名未经全量实测），
                    // 不是官方的拒绝结论 ⇒ 同样不阻断。
                    if (value.isNullOrBlank()) {
                        ArcoLog.w(TAG, "ltoken 派生：rc=0 但未取到 token 字段")
                        DerivedLayerValue(null, DerivationVerdict.Transient)
                    } else DerivedLayerValue(value, DerivationVerdict.Derived)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthHttp.AuthException) {
            ArcoLog.w(TAG, "ltoken 派生失败：code=${e.code} rc=${e.retcode}")
            DerivedLayerValue(
                null,
                if (e.code == AuthErrorCode.NETWORK_FAILED) DerivationVerdict.Transient
                else DerivationVerdict.Rejected,
            )
        } catch (e: Exception) {
            DerivedLayerValue(null, DerivationVerdict.Transient)
        }
    }

    /**
     * 创作者中心（`api-micreator.mihoyo.com/kolugc_hch`）的 Cookie 头。
     *
     * 🔴 **真机穷尽实测钉死的结论（2026-10-03）** —— 该后台**只认 `cookie_token` + `account_id`**：
     *
     * | 凭据组合 | retcode |
     * |---|---|
     * | 原始 5 字段 stoken cookie | `-100` |
     * | V1 `ltoken`+`ltuid` | `-100` |
     * | V2 `ltoken_v2`+`ltmid_v2` | `-100` |
     * | V1 `ltoken`+`ltuid`+`ltmid_v2` | `-100` |
     * | **`cookie_token`+`account_id`** | **`0`** ✅ |
     *
     * 🔴 注意**不是** `cookie_token_v2`+`account_id` —— 按 V2 的配对规律，`_v2` 系 token 必须配
     * **mid 名**（`account_mid_v2`），配 `account_id` 是**名字配错**。创作者中心要的恰恰是
     * **V1 的正确配对** `cookie_token`+`account_id`。
     *
     * ✅ `cookie_token` 由 [deriveCookieToken] 走现行 passport SDK 的 `app/exchange`
     * （stoken + mid → V1 cookie_token + account_id）从 stoken 换出
     * ⇒ **与 ugc_token 共用同一次 App 版扫码登录，无需为用户再加一次网页版登录、
     * 也无需用户手工导出 cookie**。
     *
     * 派生结果按 `stokenCookie` 作键缓存：重新登录换 cookie ⇒ 键变 ⇒ 自动失效。
     *
     * 并发（L2 面板一次并发拉多个端点，每个都会要一次凭据）走**单飞**：
     * 同一 `stokenCookie` 上只有第一个调用方真的发换取请求，其余等它的结果；
     * 锁只保护状态读写，网络换取始终在锁外（见 [creatorCookieStateMutex]）。
     */
    private suspend fun creatorCenterCookie(record: StoredCredential): DerivedLayerValue {
        val stokenCookie = record.stokenCookie?.takeIf { it.isNotBlank() }
            ?: return DerivedLayerValue(null, DerivationVerdict.Absent)

        // 快路径：命中同一 stoken 的既有派生结果，@Volatile 读，不进锁。
        creatorCookieCache?.let { (key, value) ->
            if (key == stokenCookie) return DerivedLayerValue(value, DerivationVerdict.Derived)
        }

        val mine = CompletableDeferred<String?>()
        var join: CompletableDeferred<String?>? = null
        creatorCookieStateMutex.withLock {
            val cached = creatorCookieCache
            val inFlight = creatorCookieInFlight
            when {
                cached != null && cached.first == stokenCookie -> {
                    // 锁内二次确认命中：把结果直接交给自己的 Deferred，下面 await 立刻返回，
                    // 绝不能掉进下面的派生分支再打一次网络。
                    mine.complete(cached.second)
                    join = mine
                }
                inFlight != null && inFlight.first == stokenCookie -> join = inFlight.second
                else -> creatorCookieInFlight = stokenCookie to mine
            }
        }
        // 要么命中了缓存，要么已有别的调用方在派生同一份 cookie：等结果，不重复打通行证接口。
        join?.let {
            // 等待方只拿得到**值**，拿不到发起方的失败类别（Deferred 的载荷是 String?）⇒
            // 非空按 Derived；为空保守按 Transient（**不**升级为强制态），
            // 由下一次真实派生给出准确结论。
            val value = it.await()
            return DerivedLayerValue(
                value,
                if (value != null) DerivationVerdict.Derived else DerivationVerdict.Transient,
            )
        }

        var result: String? = null
        var verdict = DerivationVerdict.Transient
        try {
            val stoken = record.stoken?.takeIf { it.isNotBlank() }
                ?: QrLoginSession.extractCookieValue(stokenCookie, "stoken")
            // 现行 exchange 端点要的是 mid（扫码响应 user_info.mid），不是 account_id。
            // 五字段 stoken cookie 里 mid 与 account_mid_v2 同值，两个名字都收，兼容历史批次。
            val mid = QrLoginSession.extractCookieValue(stokenCookie, "mid")
                ?: QrLoginSession.extractCookieValue(stokenCookie, "account_mid_v2")
            val fallbackAccountId = record.accountId?.takeIf { it.isNotBlank() }
                ?: QrLoginSession.extractCookieValue(stokenCookie, "stuid")
            val cookieToken = if (stoken == null || mid == null) {
                // 缺派生入参（历史凭据没存 stoken / mid）：这是「本机没有可用于该层的输入」，
                // 不是「官方不给」⇒ Absent，不阻断。
                DerivedLayerValue(null, DerivationVerdict.Absent)
            } else {
                deriveCookieToken(stoken, mid, fallbackAccountId)
            }
            verdict = cookieToken.verdict
            // parse 出来的已是完整 V1 Cookie（服务端回的 aid 优先于本地旧值），不再自行拼装。
            result = cookieToken.value
            if (result != null) {
                creatorCookieCache = stokenCookie to result
                // 只记「派成没派成」这一布尔事实，不含 cookie_token / account_id 值。
                ArcoLog.i(TAG, "cookie_token 派生成功，创作者中心 Cookie 就绪")
            }
        } finally {
            // 无论成功、失败还是被取消，都必须交出在飞标记并唤醒等待方，
            // 否则等待方会永远挂在这条 Deferred 上。
            creatorCookieStateMutex.withLock {
                if (creatorCookieInFlight?.second === mine) creatorCookieInFlight = null
            }
            mine.complete(result)
        }
        return DerivedLayerValue(result, verdict)
    }

    /**
     * `stoken + mid → V1 cookie_token`（现行 passport SDK 链路，真机实测 rc=0）。
     *
     * ```
     * POST passport-api.mihoyo.com/account/ma-cn-session/app/exchange
     * body = {"dst_token_type":4,"src_token":{"token":"<stoken>","token_type":1},"mid":"<mid>"}
     * DS   = DsSigner.ds2Passport(body.toString())
     * ```
     *
     * 🔴 这是**只读换票**，不改变玩家状态；响应里的 `user_info` 含敏感字段，本方法只取
     * `data.token.token` 与 `data.user_info.aid`（见 [parseCookieTokenExchange]），不记录响应原文。
     * 旧端点 `getCookieAccountInfoBySToken?stoken=&uid=` 已实测恒定 `-464`，不再调用。
     *
     * 返回 [DerivedLayerValue]（理由同 [deriveLToken]）：派生失败的**类别**是 R16 N4 强制态的唯一依据，
     * 不能再塌成一个 `null`。成功时 [DerivedLayerValue.value] 是**完整**的
     * `cookie_token=<v>; account_id=<aid>`，调用方不得再自行拼装。
     */
    private suspend fun deriveCookieToken(
        stoken: String,
        mid: String,
        fallbackAccountId: String?,
    ): DerivedLayerValue = try {
        val body = buildCookieTokenExchangeBody(stoken, mid)
        val headers = LinkedHashMap<String, String>(8)
        headers["x-rpc-app_id"] = APP_ID
        headers["x-rpc-client_type"] = CLIENT_TYPE_APP
        headers["x-rpc-app_version"] = APP_VERSION
        headers["x-rpc-sdk_version"] = "2.44.0"
        headers["x-rpc-account_version"] = "2.44.0"
        headers["x-rpc-game_biz"] = "bbs_cn"
        // 签名覆盖的就是 http.postJson 将发出的那段 body 原文（同一 JsonObject.toString()）。
        headers["DS"] = DsSigner.ds2Passport(body)
        val root = http.postJsonWithRawBody(
            AuthHttp.HOST_PASSPORT_MIHOYO,
            PATH_EXCHANGE,
            body,
            headers,
        )
        val retcode = root.intOf("retcode")
        when {
            retcode != null && retcode != 0 -> {
                ArcoLog.w(TAG, "cookie_token 派生失败 retcode=$retcode")
                DerivedLayerValue(null, DerivationVerdict.Rejected)
            }
            // 与 [deriveLToken] 同一保守口径：响应形态与假设不符 ≠ 官方拒绝，不阻断。
            retcode == null -> {
                ArcoLog.w(TAG, "cookie_token 派生：响应缺少 retcode 字段")
                DerivedLayerValue(null, DerivationVerdict.Transient)
            }
            else -> {
                val value = parseCookieTokenExchange(root, fallbackAccountId)
                if (value.isNullOrBlank()) {
                    ArcoLog.w(TAG, "cookie_token 派生：rc=0 但未取到可用的 V1 Cookie")
                    DerivedLayerValue(null, DerivationVerdict.Transient)
                } else DerivedLayerValue(value, DerivationVerdict.Derived)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: AuthHttp.AuthException) {
        ArcoLog.w(TAG, "cookie_token 派生失败：code=${e.code} rc=${e.retcode}")
        DerivedLayerValue(
            null,
            if (e.code == AuthErrorCode.NETWORK_FAILED) DerivationVerdict.Transient
            else DerivationVerdict.Rejected,
        )
    } catch (e: Exception) {
        ArcoLog.w(TAG, "cookie_token 派生异常 ${e.javaClass.simpleName}")
        DerivedLayerValue(null, DerivationVerdict.Transient)
    }

    private data class Exchanged(
        val token: String,
        val expireAtMillis: Long,
        val region: String?,
    )

    private suspend fun exchangeUgcToken(
        stokenCookie: String?,
        gameUid: String,
        region: String,
    ): Exchanged {
        val cookie = stokenCookie?.takeIf { it.isNotBlank() }
            ?: throw AuthHttp.AuthException(
                AuthErrorCode.CREDENTIAL_INVALID,
                "缺少 5 字段 stoken cookie，无法自签 authkey（需要重新扫码）",
            )
        val authKey = requestAuthKey(cookie, gameUid, region)
        return requestUgcToken(authKey, region)
    }

    /**
     * POST `/binding/api/genAuthKey`（§8.30 ④）。
     *
     * 🔴 三个硬约束（任一写错都换不出来）：
     * 1. `Cookie` **只发 5 字段 stoken cookie**（发网页 cookie 或只发 stoken 单字段 → `rc=-100`）；
     * 2. `auth_appid` 必须是 `ugc_login`；
     * 3. `game_uid` 必须与 stoken **同账号**，否则 `1016 角色还未绑定通行证账号`。
     *
     * body 不写 `auth_mode`：旧实现里那个字段来自推断、未经实测，而官方实测可用样本
     * 只有 `{auth_appid, game_biz, game_uid, region}` 四个字段。
     */
    private suspend fun requestAuthKey(cookie: String, gameUid: String, region: String): String {
        val uidLong = gameUid.trim().toLongOrNull()
            ?: throw AuthHttp.AuthException(AuthErrorCode.CREDENTIAL_INVALID, "角色 UID 不是合法数值，无法换票")
        val body = buildJsonObject {
            put("auth_appid", AUTH_APPID_UGC_LOGIN)
            put("game_biz", GAME_BIZ)
            put("game_uid", uidLong)
            put("region", region)
        }
        val root = http.postJson(
            AuthHttp.HOST_TAKUMI,
            PATH_GEN_AUTH_KEY,
            body,
            takumiHeaders(CLIENT_TYPE_APP, cookie, withDs = true),
        )
        http.requireRetcode(root)
        val data = root.objOf("data")
            ?: throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "genAuthKey 响应缺少 data")
        val authKey = data.firstNonEmpty(*AUTHKEY_KEYS)
            ?: throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "genAuthKey 未返回 authkey")
        if (authKey.isBlank()) {
            throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "authkey 为空")
        }
        return authKey
    }

    /**
     * GET `ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token`（§8.30 ⑤）。
     *
     * 查询串由本函数手工构造并**原样**发出：它同时是 `DS2` 签名的输入，
     * 两者必须逐字符一致（见 [AuthHttp.getJsonRawQuery]）。
     * `authkey` 只走查询串、绝不写日志。
     */
    private suspend fun requestUgcToken(authKey: String, region: String): Exchanged {
        val rawQuery = buildString {
            append("authkey=").append(enc(authKey))
            append("&auth_appid=").append(AUTH_APPID_UGC_LOGIN)
            append("&authkey_ver=1")
            append("&sign_type=2")
            append("&lang=zh-cn")
        }
        val headers = LinkedHashMap<String, String>(8)
        headers["x-rpc-app_id"] = APP_ID
        headers["x-rpc-app_version"] = APP_VERSION
        headers["x-rpc-client_type"] = CLIENT_TYPE_GAME
        headers["x-rpc-device_name"] = DEVICE_NAME
        headers["x-rpc-device_model"] = DEVICE_NAME
        headers["x-rpc-channel"] = "nochannel"
        headers["DS"] = DsSigner.ds2(DsSigner.SALT_CT5, body = "", query = rawQuery)
        val deviceIdValue = deviceIdProvider.deviceId()
        // token 与 device_id 强绑定：只打长度、绝不打值，否则「绑定不符」与「token 过期」在日志里无法区分。
        ArcoLog.i(TAG, "ugc_token 换取带的 device_id 长度=${deviceIdValue.length}")
        headers["x-rpc-device_id"] = deviceIdValue

        val root = http.getJsonRawQuery(AuthHttp.HOST_UGC_API, PATH_UGC_TOKEN, rawQuery, headers)
        http.requireRetcode(root)
        val data = root.objOf("data")
            ?: throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "ugc_token 响应缺少 data")
        val token = data.firstNonEmpty(*TOKEN_KEYS)
            ?: throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "ugc_token 响应缺少 token 字段")
        val ttlSec = data.firstPositiveLong(*TOKEN_TTL_KEYS) ?: UGC_TOKEN_TTL_FALLBACK_SEC
        val safeTtl = ttlSec.coerceAtLeast(MIN_TOKEN_TTL_SEC)
        val expireAt = System.currentTimeMillis() + safeTtl * 1000L
        // 官方在响应里回带 uid / region：region 是唯一可信的区服来源（网关必需头要用它）。
        val regionFromServer = data.stringOf("region")?.takeIf { it.isNotBlank() } ?: region
        return Exchanged(token, expireAt, regionFromServer)
    }

    // ------------------------------------------------------------------ helpers

    private suspend fun currentRecord(): StoredCredential? = recordCache.get()

    private fun stateForFailure(code: AuthErrorCode, message: String?): AuthState = when (code) {
        AuthErrorCode.CREDENTIAL_INVALID -> AuthState.ReloginRequired(code, message ?: "凭据已失效，请重新扫码")
        AuthErrorCode.PROTOCOL_CHANGED -> AuthState.ProtocolChanged(message ?: "官方协议变更")
        AuthErrorCode.NETWORK_FAILED -> AuthState.TransientFailure(message ?: "网络失败")
        else -> AuthState.TransientFailure(message ?: "鉴权失败")
    }

    /**
     * api-takumi 官方主机的请求头。`device_id` 与 ugc_token 换取、ugc_gateway 业务请求
     * 使用同一个值（都取自 [deviceIdProvider]）——官方实测「token 绑 device」，
     * 两处不一致会得到 `-1000433`。
     */
    private suspend fun takumiHeaders(
        clientType: String,
        cookie: String,
        withDs: Boolean,
    ): Map<String, String> {
        val headers = LinkedHashMap<String, String>(8)
        headers["Cookie"] = cookie
        headers["x-rpc-app_id"] = APP_ID
        headers["x-rpc-app_version"] = APP_VERSION
        headers["x-rpc-client_type"] = clientType
        headers["x-rpc-device_id"] = deviceIdProvider.deviceId()
        headers["x-rpc-device_name"] = DEVICE_NAME
        headers["x-rpc-device_model"] = DEVICE_NAME
        headers["x-rpc-channel"] = "nochannel"
        if (withDs) headers["DS"] = DsSigner.ds1(DsSigner.SALT_APP_CT2)
        return headers
    }

    /** 查询串里的值编码；与 [AuthHttp.buildUrl] 对 Map 形式的编码方式保持一致。 */
    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}

/**
 * 调用创作者中心（`api-micreator.mihoyo.com/kolugc_hch`）所需的凭据。
 *
 * [cookie] 是 V1 的 `cookie_token=<v>; account_id=<aid>`（2026-10-03 真机确证的唯一可用配对，
 * 由 [AuthManager.creatorCenterCookie] 现场派生）；`game_biz=hk4e_cn` 由客户端固定拼进 query。
 * [gameUid] 是**游戏角色 UID**（不是米游社 account_id）。
 */
data class CreatorCallCredential(
    val cookie: String,
    val gameUid: String,
    val region: String,
) {
    // 2026-10-31 用户裁决：UID 非隐私，日志面明文；cookie 凭据仍长度化（红线不变）。
    override fun toString(): String =
        "CreatorCallCredential(cookie=${if (cookie.isEmpty()) "未设置" else "已设置(${cookie.length}位)"}, " +
            "gameUid=$gameUid, region=$region)"
}

/**
 * 调用 UGC 网关所需的全部鉴权字段。
 *
 * 官方必需头 4 个（§8.2 实测）：`X-Rpc-device_id` / `X-Rpc-Ugc_hk4e_token` /
 * `X-Rpc-Ugc_login_uid` / `X-Rpc-Ugc_login_region`；缺任一 → `-1000433`。
 */
data class UgcCallCredential(
    val token: String,
    val uid: String,
    val region: String,
    /**
 * 「官方回应里带着 token 失效信号」时由网关调用：作废本条 [token] 所属的缓存凭据，
 * 使下一次取凭据走纯服务端重签（实现见 [AuthManager.invalidateUgcTokenFor] —— 2026-10-25 审计 A4
 * 起按凭据快照的 accountKey **定向**作废，不再作废「此刻活跃」的无关账号）。
     * 返回值 = 是否真的改变了状态；false ⇒ 调用方**不得**重试（重试拿到的还是同一条被拒的 token）。
     * 默认 no-op ⇒ 不经 [AuthManager.ugcCallCredential] 铸造的凭据（伪造/测试）保持原语义。
     */
    val onInvalid: suspend () -> Boolean = { false },
) {
    // 2026-10-31 用户裁决：UID 非隐私，日志面明文；token 凭据仍长度化（红线不变）。
    override fun toString(): String =
        "UgcCallCredential(token=${if (token.isEmpty()) "未设置" else "已设置(${token.length}位)"}, " +
            "uid=$uid, region=$region)"
}

/**
 * 「取 UGC 调用凭据失败」的**三种不同事实**（R12A10 / M4）。
 *
 * 存在的理由：过去 [AuthManager.ensureFreshToken] 把这三者都塌成一个 `null`，`GatewayClient` 再塌成
 * 一句「未登录或凭据缺失」，于是**换取失败**（登录态其实原封不动还在）也被说成「去重新扫码」。
 * UI 侧据此分三档，各配一句**真**话：[NoCredential] 引导登录；[RefreshFailed]「已登录、稍后再试、无需扫码」
 * （这条从不落盘，旧凭据必在）；[PersistFailed] 独立文案（落盘走 save，其失败分支会 deleteEntries 清该账户，
 * 故不谎报「登录态仍在」）。枚举名与任何凭据内容无关，可安全出现在异常 message 里（不含明文）。
 */
enum class UgcCredentialFailure { NoCredential, RefreshFailed, PersistFailed }

/**
 * 定向续期（[AuthManager.ensureFreshTokenFor]）的结论（2026-10-25 审计 D2/A4）。
 *
 * [Failed.explicitRejection] = 官方**明确**给出的非成功结论（retcode≠0 / 凭据类错误码 / HTTP 401·403），
 * 与「网络抖动、超时」区分开 —— 同步自愈路径据此分流：显式拒绝才允许引导重扫，
 * 网络失败必须落回「可重试」，绝不因单次网络失败把健康账号甩回扫码墙（R16 N4 红线）。
 */
sealed class UgcRenewal {
    class Ok(val token: String) : UgcRenewal()
    class Failed(val reason: UgcCredentialFailure, val explicitRejection: Boolean) : UgcRenewal()
}

/**
 * 单层凭据派生的结论（R16 N4）。四档**不可合并**：把 [Transient] 与 [Rejected] 塌成一档，
 * 就等于重新制造「一次网络抖动赶用户去扫码」那个老 bug。
 */
enum class DerivationVerdict {
    /** 拿到了该层凭据。 */
    Derived,

    /** 官方**明确**换不出来（非 0 retcode、凭据类错误码、HTTP 401/403）⇒ 强制态唯一依据。 */
    Rejected,

    /** 失败但归因不到官方拒绝（网络 / 超时 / 响应形态与假设不符 / 落盘失败）⇒ **不阻断**进主界面。 */
    Transient,

    /** 本机没有可用于该层派生的输入（未登录 / 缺 5 字段 stoken cookie / 缺 stoken+account_id）。 */
    Absent,
}

/**
 * 一层的派生返回值：值 + 结论。
 *
 * 取代原先的裸 `String?`：裸 null 把「官方不给」与「没连上」压成同一件事，
 * 上层无法据此分流（这正是 R16 N4 要修的）。成功时 [value] 非空、[verdict] 为
 * [DerivationVerdict.Derived]；[value] 为空时 [verdict] 必为其余三档之一。
 */
data class DerivedLayerValue(val value: String?, val verdict: DerivationVerdict)

/**
 * 由 [AuthManager.ugcCallCredential] 在取凭据失败时抛出，携带 [UgcCredentialFailure]（R12A10 / M4）。
 *
 * 🔴 为什么用抛出而非返回值：`credentialProvider` 的类型 `suspend () -> UgcCallCredential?` 被各客户端
 * 构造点与 `GatewayClient` 冻结，改成带原因的返回会牵动禁改区 `ui` 目录。抛出能在**不改签名**的前提下
 * 把失败类别传到网关；`GatewayClient` 负责把它翻译成三种脱敏标记串（见其 companion），**绝不**把本类
 * 或枚举名原样透出给用户。
 */
class UgcCredentialUnavailableException(
    val failure: UgcCredentialFailure,
) : Exception("UGC 凭据不可用：$failure")
