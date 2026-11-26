package com.gimw.arco.data.auth

import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 通行证二维码登录会话：createQRLogin → 轮询 queryQRLoginStatus 的状态机。
 *
 * ## 为什么走 **App 版** 而不是网页版（这是「扫码一直显示登录失败」的根因）
 *
 * 本工程最终要的是 UGC 网关的 `ugc_token`，而它的唯一已验证链路是：
 * ```
 * stoken（5 字段 cookie） → binding/api/genAuthKey → ugc_login/v1/client/ugc_token
 * ```
 * `genAuthKey` 只认 **stoken**（官方实测：只发 `stoken` 单字段、或发不含 stoken 的网页 cookie，
 * 都返回 `rc=-100 登录状态失效`）。
 *
 * 而两条扫码链路的产物**根本不同**（本工程实测样本，2026-09-27）：
 *
 * | 链路 | 端点 | 凭据位置 | 是否含 stoken |
 * |---|---|---|---|
 * | 网页版 | `/account/ma-cn-passport/web/` | `Set-Cookie`（10 条） | ❌ **不含**（只有 ltoken_v2 / cookie_token_v2 / account_*） |
 * | **App 版** | `/account/ma-cn-passport/app/` | **响应体 `data.tokens[]`**（`token_type == 1`） | ✅ 含 |
 *
 * 真机取证：`10:41:23.636 I/ArcoQr: 扫码确认：cookie 数=10，含 account_id=true，含 stoken=false`
 * → 界面终态 `登录失败：服务返回错误码 -100`。⇒ 用网页版扫码**永远**换不出 ugc_token。
 *
 * 因此本类改用 App 版：`x-rpc-client_type: 2` + `x-rpc-app_version` + `DS`（见 [DsSigner]）。
 * App 版 `Confirmed` 时响应体形如：
 * ```
 * { retcode:0, data:{ status:"Confirmed",
 *     tokens:[ { token_type:1, token:"v2_..." } ],
 *     user_info:{ aid:"361655932", mid:"06vekffpqc_mhy" } } }
 * ```
 * `tokens[token_type==1].token` 就是 stoken，`user_info.mid` / `user_info.aid` 补齐 5 字段 cookie。
 *
 * ## 红线落实
 * - 轮询间隔下限 [MIN_POLL_INTERVAL_MS] = 2 秒（构造参数更小也会被抬到 2 秒）；
 * - 有最大轮询时长 [DEFAULT_MAX_POLLING_MS]，并以服务端下发的 `expires_in` 更早收口；
 *   到期返回 [QrState.Expired]，绝不无限轮询；
 * - `-3501`（过期）/ `-3505`（取消）是**正常终态**，不得当作错误（见 [queryStatus] 的说明）；
 * - [cancel] 之后最多一个轮询周期内收敛为 [QrState.Cancelled]；
 * - 协程取消（离开页面）抛 [CancellationException]，不谎报成功；
 * - 二维码原文、stoken、cookie 只进内存，**不进日志**；日志只记字段有无与数量。
 */
class QrLoginSession(
    private val http: AuthHttp = AuthHttp(),
    private val deviceIdProvider: DeviceIdStore? = null,
    pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MS,
    private val maxPollingMillis: Long = DEFAULT_MAX_POLLING_MS,
) {

    companion object {
        private const val APP_ID = "bll8iq97cem8"

        /**
         * App 版端点。**不是** `/web/`：网页版不下发 stoken（见类文档）。
         */
        private const val PATH_CREATE_QR = "/account/ma-cn-passport/app/createQRLogin"
        private const val PATH_QUERY_STATUS = "/account/ma-cn-passport/app/queryQRLoginStatus"

        /**
         * 「以已登录账号确认别人的登录码」两段端点（2026-11-01 扫码授权 · 形态 A 实测）：
         * 官方状态机是 **Created →（scanQRLogin）→ Scanned →（confirmQRLogin）→ Confirmed**，
         * 少走 scan 直接 confirm 会被服务端拒为 `-3001 参数不合法`（本轮实测）。
         */
        private const val PATH_SCAN_QR = "/account/ma-cn-passport/app/scanQRLogin"
        private const val PATH_CONFIRM_QR = "/account/ma-cn-passport/app/confirmQRLogin"

        /**
         * App 版请求头里的客户端版本。与 [DsSigner.SALT_APP_CT2] 同属「实测可用样本」的一组取值；
         * 服务端实测不交叉校验版本号与 salt（样本用过 2.115.0 + 2.71.1 salt 也通过），
         * 这里取与 salt 自洽的版本号。
         */
        private const val APP_VERSION = "2.71.1"
        private const val CLIENT_TYPE_APP = "2"
        private const val DEVICE_NAME = "MI 10"

        /** 轮询硬下限：不得低于 2 秒。 */
        const val MIN_POLL_INTERVAL_MS = 2_000L

        const val DEFAULT_POLL_INTERVAL_MS = 3_000L

        /** 最大轮询时长：到点即判过期，不无限轮询。 */
        const val DEFAULT_MAX_POLLING_MS = 240_000L

        /** 服务端未下发 expires_in 时使用的保守窗口（未经实测）。 */
        const val FALLBACK_QR_TTL_MS = 180_000L

        /** 用户主动取消的统一文案，[cancel] 默认值与 [runSession] 入口/轮询共用。 */
        private const val CANCEL_REASON_USER = "用户已取消扫码"

        /** 二维码链路诊断日志 tag（真机 `adb logcat -s ArcoQr` 定位瞬时失败是网络类还是业务类） */
        const val QR_LOG_TAG = "ArcoQr"

        /** 官方成功码。 */
        private const val RET_OK = 0

        /**
         * 官方 queryQRLoginStatus 的**正常终态**错误码（GIGI AuthManager 实测钉死）。
         *
         * 🔴 这两个码必须在这里显式识别，**不能**当作错误抛异常 —— 否则「二维码过期」
         * 会被渲染成「登录失败」，用户看到的失败原因是假的。
         */
        private const val RETCODE_EXPIRED = -3501
        private const val RETCODE_CANCELLED = -3505

        /** `data.tokens[].token_type == 1` 即 stoken（本工程实测样本）。 */
        internal const val TOKEN_TYPE_STOKEN = 1

        /** 从 cookie 串中提取指定 name 的 value（`;` 分隔）。 */
        internal fun extractCookieValue(cookieString: String, name: String): String? {
            for (part in cookieString.split(";")) {
                val trimmed = part.trim()
                val prefix = "$name="
                if (trimmed.startsWith(prefix)) {
                    val v = trimmed.substring(prefix.length)
                    if (v.isNotBlank()) return v
                }
            }
            return null
        }

        /**
         * 从多个 Set-Cookie 响应头中收集 cookie 片段，按「同名后者覆盖」规则合并成单一 Cookie 串。
         *
         * 官方会发多个 Set-Cookie 头（每个一条 `name=value; Path=/; ...`），
         * 只取分号前的 `name=value` 部分，按出现顺序合并；同名 cookie 后者覆盖前者。
         */
        internal fun mergeSetCookies(setCookieHeaders: List<String>): String {
            val merged = LinkedHashMap<String, String>(8)
            for (raw in setCookieHeaders) {
                val nameValue = raw.substringBefore(";").trim()
                val eq = nameValue.indexOf('=')
                if (eq <= 0) continue
                val name = nameValue.substring(0, eq).trim()
                val value = nameValue.substring(eq + 1).trim()
                if (name.isNotBlank() && value.isNotEmpty()) {
                    merged[name] = value
                }
            }
            return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        /**
         * 拼**五字段 stoken cookie**：`stoken / mid / stuid / account_mid_v2 / account_id`。
         *
         * 官方 `genAuthKey` / `getLTokenBySToken` 都要求这 5 个字段齐全
         * （只发 `stoken` 单字段 → `rc=-100`）。`stuid` 与 `account_id` 同值（都是米游社账号 ID），
         * `mid` 与 `account_mid_v2` 同值 —— 官方按**名字**取，缺名即失败，故两个名字都要写。
         */
        internal fun buildStokenCookie(stoken: String, mid: String?, aid: String?): String {
            val sb = StringBuilder("stoken=").append(stoken)
            if (!mid.isNullOrBlank()) {
                sb.append("; mid=").append(mid)
                sb.append("; account_mid_v2=").append(mid)
            }
            if (!aid.isNullOrBlank()) {
                sb.append("; stuid=").append(aid)
                sb.append("; account_id=").append(aid)
            }
            return sb.toString()
        }
    }

    private val pollInterval = pollIntervalMillis.coerceAtLeast(MIN_POLL_INTERVAL_MS)

    private val _state = MutableStateFlow<QrState>(QrState.Idle)
    val state: StateFlow<QrState> = _state.asStateFlow()

    @Volatile
    private var cancelled = false

    @Volatile
    private var ticket: QrTicket? = null

    /**
     * 本次会话**已经拿到**的二维码原文，与当前状态无关；供 UI 兜底出图。
     *
     * 为什么不能沿用原来的语义（终态即返回 null）：码是 createQRLogin 一返回就到手的
     * **既定事实**，后续轮询失败并不意味着这张码没拿到。旧语义会让「首次轮询失败」
     * 把已经拿到的码一起丢掉，用户表现为「点了获取二维码却始终看不到码」。
     */
    fun lastQrContent(): String? = ticket?.qrContent

    /** 请求中止会话：状态在下一次轮询边界收敛为 Cancelled。 */
    fun cancel(reason: String = CANCEL_REASON_USER) {
        cancelled = true
        val current = _state.value
        if (!current.isTerminal) _state.value = QrState.Cancelled(reason)
    }

    /**
     * 完整跑一遍状态机并返回终态；中间态通过 [state] 与 [onState] 暴露。
     * 失败（含协议异常）以 [QrState.Failed] 返回而不抛异常，方便 UI 直接展示。
     */
    suspend fun runSession(onState: (QrState) -> Unit = {}): QrState {
        // 入口先看取消意图：UI 可能先 [cancel] 再 launch（或两者竞态）。无条件清标志会把已经放弃
        // 的会话照样跑起来——白白发一次 createQRLogin 并轮询满 [maxPollingMillis]。
        if (cancelled) return finish(QrState.Cancelled(CANCEL_REASON_USER), onState)
        cancelled = false
        ticket = null
        _state.value = QrState.Idle
        val qr = try {
            create()
        } catch (e: AuthHttp.AuthException) {
            return finish(QrState.Failed(e.code, e.message ?: "二维码申请失败", e.retcode), onState)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return finish(QrState.Failed(AuthErrorCode.NETWORK_FAILED, "二维码申请失败"), onState)
        }

        val startedAt = System.currentTimeMillis()
        val deadline = minOf(qr.expiresAt, startedAt + maxPollingMillis)

        // ★ 二维码必须在 createQRLogin 返回的**这一刻**就交给 UI 出图，不能等第一次
        //   queryQRLoginStatus。此前 WaitingForScan 只在下方轮询循环的 Waiting 分支里 emit，
        //   于是「出图」被绑死在「第一次状态查询必须成功」上，造成两个真实故障：
        //   1) 用户点「获取二维码」后要干等一个完整轮询间隔（DEFAULT_POLL_INTERVAL_MS = 3 秒）
        //      + 一次 RTT 才见到码，期间只看到转圈；
        //   2) 首次查询一旦抛异常、或 status 取值落到 Unknown，立刻走 Failed
        //      ⇒ firstQr 以 null 完成 ⇒ **二维码永远不出现**，只显示「二维码内容缺失」。
        //   码已经到手就该先画出来；轮询只负责发现「是否被扫」，其失败只影响状态提示。
        ArcoLog.i(QR_LOG_TAG, "createQRLogin 成功：ticket 已下发，开始轮询")
        if (!cancelled) {
            emit(QrState.WaitingForScan(qr.qrContent, deadline, null), onState)
        }

        while (true) {
            if (cancelled) {
                return finish(QrState.Cancelled(CANCEL_REASON_USER), onState)
            }
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("扫码会话已被取消")
            }
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) {
                return finish(QrState.Expired("二维码超时未确认，请重新发起"), onState)
            }
            delay(pollInterval.coerceAtMost(remaining))

            val status = try {
                queryStatus(qr)
            } catch (e: AuthHttp.AuthException) {
                // 凭据/协议类错误直接终止；网络类错误在下一次循环重试，直到超过总时长。
                if (e.code == AuthErrorCode.CREDENTIAL_INVALID || e.code == AuthErrorCode.PROTOCOL_CHANGED) {
                    return finish(QrState.Failed(e.code, e.message ?: "扫码状态查询失败", e.retcode), onState)
                }
                if (System.currentTimeMillis() >= deadline) {
                    return finish(QrState.Expired("轮询持续失败，二维码已过期"), onState)
                }
                continue
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }

            when (status.phase) {
                QrPhase.Waiting -> emit(QrState.WaitingForScan(qr.qrContent, deadline, status.rawStatus), onState)
                QrPhase.Scanned -> emit(QrState.ScannedAwaitingConfirm(deadline), onState)
                QrPhase.Confirmed -> {
                    val credentials = status.credentials
                    if (credentials == null) {
                        // 官方 Confirmed 但凭据缺失：如实报协议变更，绝不伪造登录成功。
                        return finish(
                            QrState.Failed(
                                AuthErrorCode.PROTOCOL_CHANGED,
                                "扫码已确认，但响应未包含可用的 stoken 凭据（官方协议：App 版凭据在 data.tokens 中）",
                            ),
                            onState,
                        )
                    }
                    return finish(QrState.Succeeded(credentials), onState)
                }
                QrPhase.Expired -> return finish(QrState.Expired("服务端判定二维码已过期"), onState)
                QrPhase.Cancelled -> return finish(QrState.Cancelled("服务端返回扫码已取消"), onState)
                QrPhase.Unknown -> {
                    return finish(
                        QrState.Failed(AuthErrorCode.PROTOCOL_CHANGED, "扫码状态取值未知：${status.rawStatus ?: "缺失"}"),
                        onState,
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ 端点调用

    /**
     * 一次 createQRLogin（App 版）：拿到二维码内容与会话标识（ticket）。
     *
     * 响应 `data.url` 为二维码原文，`data.ticket` 为后续 queryQRLoginStatus 的会话标识。
     * body 送空对象 `{}`（App 版样本如此；网页版才是完全无 body）。
     */
    private suspend fun create(): QrTicket {
        val root = http.postJson(AuthHttp.HOST_PASSPORT, PATH_CREATE_QR, buildJsonObject { }, rpcHeaders())
        http.requireRetcode(root)
        val data = root.objOf("data")
            ?: throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "二维码响应缺少 data")
        val qrContent = data.stringOf("url")
            ?: throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "二维码响应缺少 url 字段")
        val ticket = data.stringOf("ticket")
            ?: throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "二维码响应缺少 ticket 字段")
        val expiresInSec = data.intOf("expires_in")
        val expiresAt = System.currentTimeMillis() +
            (expiresInSec?.times(1000L)?.takeIf { it > 0 } ?: FALLBACK_QR_TTL_MS)
        val newTicket = QrTicket(qrContent, ticket, expiresAt)
        this.ticket = newTicket
        emit(QrState.WaitingForScan(qrContent, expiresAt), {})
        return newTicket
    }

    /**
     * 一次 queryQRLoginStatus（App 版）：body 只有 `{ "ticket": "<ticket>" }`。
     *
     * Confirmed 时凭据在**响应体 `data.tokens[]`**（`token_type == 1` 即 stoken），
     * 配合 `data.user_info.mid` / `data.user_info.aid` 拼成 5 字段 stoken cookie。
     * 同时仍收集 `Set-Cookie`（防御：官方若改回响应头下发，这里也不会漏）。
     */
    private suspend fun queryStatus(ticket: QrTicket): QrStatus {
        val body = buildJsonObject { put("ticket", ticket.ticket) }
        val response = http.postJsonWithHeaders(AuthHttp.HOST_PASSPORT, PATH_QUERY_STATUS, body, rpcHeaders())

        // 🔴🔴 这里**不能**先调 requireRetcode：官方把「二维码过期(-3501)」「用户已取消(-3505)」
        // 这两个**正常终态**也走非 0 retcode 返回。早期版本先 requireRetcode ⇒ 任何非 0 码都被抛成
        // AuthException(PROTOCOL_CHANGED)，而 runSession 对 PROTOCOL_CHANGED 一律终止为
        // QrState.Failed ⇒ 用户看到的是「登录失败：服务返回错误码 -3501」这种把**正常过期/取消**
        // 谎报成**登录失败**的文案。
        // GIGI 的对应实现（AuthManager.pollQrStatus）同样是直接读 retcode 判终态，不预先 requireRetcode。
        val retcode = response.json.intOf("retcode")
            ?: throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "响应缺少 retcode 字段")
        val data = response.json.objOf("data")
        val rawStatus = data?.stringOf("status")

        if (retcode != RET_OK) {
            val terminalPhase = when (retcode) {
                RETCODE_EXPIRED -> QrPhase.Expired
                RETCODE_CANCELLED -> QrPhase.Cancelled
                else -> null
            }
            if (terminalPhase != null) {
                ArcoLog.i(QR_LOG_TAG, "轮询终态：retcode=$retcode（过期或取消），非登录失败")
                return QrStatus(terminalPhase, rawStatus, null)
            }
            // 其余非 0 码才是真错误：按既有分类抛异常，由 runSession 分流。
            ArcoLog.w(QR_LOG_TAG, "轮询错误：retcode=$retcode")
            throw AuthHttp.AuthException(
                http.classifyRetcode(retcode),
                "服务返回错误码 $retcode",
                retcode,
            )
        }

        if (data == null) {
            throw AuthHttp.AuthException(AuthErrorCode.PROTOCOL_CHANGED, "扫码状态响应缺少 data")
        }
        val phase = mapPhase(rawStatus)
        val credentials = if (phase == QrPhase.Confirmed) {
            // ① App 版主路径：stoken 在响应体 data.tokens[]（token_type == 1）。
            val stoken = data.tokensStoken()
            val userInfo = data.objOf("user_info")
            val mid = userInfo?.stringOf("mid")
            val aid = userInfo?.stringOf("aid")
            // ② 防御路径：Set-Cookie 里的片段（网页版才用它；App 版样本为空）。
            val setCookies = response.headers["Set-Cookie"]
                ?: response.headers["set-cookie"]
                ?: emptyList()
            val setCookieString = if (setCookies.isEmpty()) null else mergeSetCookies(setCookies)

            val accountId = aid
                ?: setCookieString?.let { extractCookieValue(it, "account_id") }
                ?: setCookieString?.let { extractCookieValue(it, "account_id_v2") }
                ?: setCookieString?.let { extractCookieValue(it, "ltuid") }

            ArcoLog.i(
                QR_LOG_TAG,
                "扫码确认：tokens 含 stoken=${stoken != null}，user_info 含 mid=${mid != null}，" +
                    "含 aid=${aid != null}，Set-Cookie 数=${setCookies.size}",
            )

            when {
                !stoken.isNullOrBlank() -> {
                    // 两条 Cookie 用途不同，都要留：
                    // - stokenCookie → genAuthKey 的 Cookie 头（**只能**用它）
                    // - cookieString → 角色发现接口的 Cookie 头（网页版 cookie 里的 ltoken_v2 可用）
                    val stokenCookie = buildStokenCookie(stoken, mid, aid)
                    LoginCredentials(
                        stoken = stoken,
                        loginToken = null,
                        gameUid = null,
                        accountId = accountId,
                        cookieString = setCookieString ?: stokenCookie,
                        stokenCookie = stokenCookie,
                    )
                }
                !setCookieString.isNullOrBlank() -> {
                    // 官方只给了 Set-Cookie（未给 stoken）：如实带回去，由 AuthManager 在换票阶段
                    // 报「凭据不完整、需要重新扫码」，**不在这里谎报成功**。
                    LoginCredentials(
                        stoken = extractCookieValue(setCookieString, "stoken"),
                        loginToken = null,
                        gameUid = null,
                        accountId = accountId,
                        cookieString = setCookieString,
                        stokenCookie = null,
                    )
                }
                else -> null
            }
        } else null
        return QrStatus(phase, rawStatus, credentials)
    }

    private suspend fun rpcHeaders(): Map<String, String> {
        val headers = LinkedHashMap<String, String>(10)
        headers["x-rpc-app_id"] = APP_ID
        headers["x-rpc-app_version"] = APP_VERSION
        headers["x-rpc-client_type"] = CLIENT_TYPE_APP
        headers["x-rpc-device_name"] = DEVICE_NAME
        headers["x-rpc-device_model"] = DEVICE_NAME
        headers["x-rpc-sys_version"] = "13"
        headers["x-rpc-channel"] = "nochannel"
        // DS 是请求签名（不是凭据）。App 版扫码实测可用样本带它；缺它服务端可能拒答。
        headers["DS"] = DsSigner.ds1(DsSigner.SALT_APP_CT2)
        deviceIdProvider?.let {
            headers["x-rpc-device_id"] = it.deviceId()
        }
        return http.credentialHeaders(AuthHttp.HOST_PASSPORT, *headers.toList().toTypedArray())
    }

    /**
     * 形态 A · 确认接力：以**本机已登录账号**确认一个外来登录票据（兄弟应用出的登录码）。
     *
     * 与 [runSession] 是**相反方向**：那条链路里我们是出码方（拿 ticket 换凭据），
     * 这里我们是确认方（用自己的 stoken 把票据绑到当前账号），凭据全程不出本机。
     *
     * 官方三段状态机（2026-11-01 实测）：
     * ```
     * Created --scanQRLogin--> Scanned --confirmQRLogin--> Confirmed
     * ```
     * 直接调 confirm 会得到 `-3001 参数不合法`（票据还没进入 Scanned）⇒ 两段都必须发。
     * body 必须带 `token_types`（与出码方二维码 URL 里的一致，缺它同样 `-3001`）。
     *
     * 🔴 签名：这两段是**带 body 的写调用**，DS 用 [DsSigner.ds2]（签名覆盖 body 原文），
     *    且签名输入必须是**实际发出的那段 JSON**——所以先序列化再签，不能签完再变体。
     * 🔴 票据/凭据不进日志：这里只记 retcode。
     *
     * @param ticket 出码方二维码里的 `tk`
     * @param stokenCookie 当前账号的 5 字段 stoken cookie（确认方身份）
     * @param tokenTypes 出码方二维码里的 `token_types`，缺省 1（= stoken）
     */
    suspend fun confirmLoginTicket(
        ticket: String,
        stokenCookie: String,
        tokenTypes: Int = TOKEN_TYPE_STOKEN,
    ) {
        val body = buildJsonObject {
            put("ticket", ticket)
            put("token_types", buildJsonArray { add(JsonPrimitive(tokenTypes)) })
        }
        // DS2 覆盖 body：签的必须与发的是同一段字节（body.toString() 对同一实例是稳定的）。
        val headers = rpcHeaders().toMutableMap().apply {
            this["Cookie"] = stokenCookie
            this["DS"] = DsSigner.ds2(DsSigner.SALT_APP_CT2, body = body.toString())
        }
        val scanned = http.postJson(AuthHttp.HOST_PASSPORT, PATH_SCAN_QR, body, headers)
        http.requireRetcode(scanned)
        val confirmed = http.postJson(AuthHttp.HOST_PASSPORT, PATH_CONFIRM_QR, body, headers)
        http.requireRetcode(confirmed)
        ArcoLog.i(QR_LOG_TAG, "确认接力：scan+confirm 均 rc=0（票据已绑到当前账号）")
    }

    /**
     * 官方已知 status 取值：Created（等待扫码）/ Scanned（已扫码待确认）/ Confirmed（已确认）。
     * 未知取值不判成功，走 Unknown 分支由上层报协议变更。
     */
    private fun mapPhase(raw: String?): QrPhase {
        val s = raw?.trim()?.lowercase()?.replace("_", "") ?: return QrPhase.Unknown
        return when {
            s.isEmpty() -> QrPhase.Unknown
            // 官方已知取值（GIGI 实测）
            s == "created" -> QrPhase.Waiting
            s == "scanned" -> QrPhase.Scanned
            s == "confirmed" -> QrPhase.Confirmed
            // 以下为宽松匹配（覆盖可能的其他取值 / 历史遗留）
            s.contains("expire") -> QrPhase.Expired
            s.contains("cancel") -> QrPhase.Cancelled
            s.contains("confirm") || s.contains("success") || s == "done" -> QrPhase.Confirmed
            // 未扫码的取值里普遍含 "scan"（unscanned / no scan），必须先于 scanned 判断。
            s.contains("unscan") || s.contains("wait") || s.contains("init") ||
                s.startsWith("no") || s.contains("notscan") -> QrPhase.Waiting
            s.contains("scan") -> QrPhase.Scanned
            else -> QrPhase.Unknown
        }
    }

    private fun emit(state: QrState, onState: (QrState) -> Unit) {
        _state.value = state
        onState(state)
    }

    private fun finish(state: QrState, onState: (QrState) -> Unit): QrState {
        _state.value = state
        onState(state)
        return state
    }
}

/** 从 `data.tokens[]` 里取 `token_type == 1` 的 token（= stoken）。取不到返回 null，绝不猜。 */
private fun JsonObject.tokensStoken(): String? {
    val tokens = this["tokens"] as? JsonArray ?: return null
    for (element in tokens) {
        val obj = element as? JsonObject ?: continue
        val type = obj.intOf("token_type")
        val value = obj.stringOf("token")
        if (type == QrLoginSession.TOKEN_TYPE_STOKEN && !value.isNullOrBlank()) return value
    }
    return null
}

private enum class QrPhase { Waiting, Scanned, Confirmed, Expired, Cancelled, Unknown }

/** createQRLogin 的下发结果（内容只在内存里，UI 出图后不得写日志）。 */
private data class QrTicket(
    val qrContent: String,
    val ticket: String,
    val expiresAt: Long,
)

private data class QrStatus(
    val phase: QrPhase,
    val rawStatus: String?,
    val credentials: LoginCredentials?,
)
