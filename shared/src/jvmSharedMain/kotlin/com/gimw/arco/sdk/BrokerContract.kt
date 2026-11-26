package com.gimw.arco.sdk

/**
 * 登录 SDK 的**线协议契约**（P1 · Android 中枢）。设计出处：
 * `docs/ARCO-登录SDK-可行性调研与设计报告-2026-10-31.md` §5.2 / §6.2 / §6.3 / §7.3 / §8。
 *
 * 🔴 本文件**零 android 依赖**，且刻意用「`Map<String,String>` 编解码」而不是 `Bundle`：
 * 这样协议的每一条不变量都能在 JVM 单测里跑（`:shared:desktopTest`），
 * 不需要 Robolectric，也不需要在真机上才能证伪。androidMain 只做 Bundle ↔ Map 的薄翻译。
 *
 * 🔴 两条不可让的设计立场（沿用报告结论，勿在实现里偷偷放宽）：
 * 1. **共享登录态，不共享根凭据**：stoken / stokenCookie / cookieString / loginToken
 *    永远不出现在本文件任何一个键名里（[ALLOWED_BUNDLE_KEYS] 是白名单，不是黑名单 ⇒
 *    新增字段时忘了登记 = 测试直接红，防的就是「顺手把 stoken 也带上」）。
 * 2. **凭据流单向拉取**：消费方从中枢取票；中枢绝不主动把票推给消费方。
 *    拉起（Intent）只是授权流程的触发面，载体只允许一次性 code。
 *
 * ⚠️ Windows 通道（P2）本轮**冻结**：这里没有桌面传输实现，也不会加。
 */
object BrokerContract {

    /** 协议版本。中枢与消费方**必须**先比这一位；不匹配一律拒，不做「尽力解析」。 */
    const val PROTOCOL_VERSION = "1"

    /** 中枢 ContentProvider 的 authority（正式包）。消费方按字面量寻址，与自身包名无关。 */
    const val AUTHORITY_OFFICIAL = "com.gimw.arco.broker"

    /** signature 保护级权限：只有与 Arco 同一把 release keystore 签名的应用才拿得到。 */
    const val PERMISSION = "com.gimw.arco.permission.BROKER_ACCESS"

    /** 授权页组件名（消费方用**显式 Intent + setPackage** 拉起，防隐式劫持）。 */
    const val BROKER_PACKAGE = "com.gimw.arco"
    const val CONSENT_ACTIVITY = "com.gimw.arco.ui.broker.BrokerConsentActivity"

    // ---- ContentProvider.call() 的方法名 ----
    const val METHOD_PING = "ping"
    const val METHOD_LIST_ACCOUNTS = "listAccounts"
    const val METHOD_AUTHORIZE = "authorize"
    const val METHOD_EXCHANGE = "exchange"
    const val METHOD_ACQUIRE = "acquire"
    const val METHOD_REVOKE = "revoke"

    val METHODS = setOf(
        METHOD_PING, METHOD_LIST_ACCOUNTS, METHOD_AUTHORIZE, METHOD_EXCHANGE, METHOD_ACQUIRE, METHOD_REVOKE,
    )

    // ---- 请求侧键 ----
    const val KEY_VERSION = "v"
    const val KEY_NONCE = "nonce"
    const val KEY_SCOPES = "scopes"
    const val KEY_UID = "uid"
    const val KEY_CODE = "code"
    const val KEY_CODE_TTL_MS = "code_ttl_ms"

    // ---- 响应侧通用键 ----
    const val KEY_OK = "ok"
    const val KEY_ERR = "err"
    const val KEY_MSG = "msg"
    const val KEY_REQUEST_ID = "request_id"
    const val KEY_NEEDS_CONSENT = "needs_consent"
    const val KEY_ACCOUNTS = "accounts"

    /** `listAccounts` 的名单是否读全（`1`/`0`）；`0` = 盘上有读不出来的账号，**不等于**「没账号」。 */
    const val KEY_ACCOUNTS_COMPLETE = "accounts_complete"
    const val KEY_BROKER_VERSION = "broker_version"

    // ---- 凭据包键（🔴 白名单的唯一来源，别处不得再写一遍字面量） ----
    const val KEY_SCOPE = "scope"
    const val KEY_TOKEN_KIND = "token_kind"
    const val KEY_TOKEN = "token"
    const val KEY_REGION = "region"
    const val KEY_DEVICE_ID = "device_id"
    const val KEY_ACCOUNT_ID = "account_id"
    const val KEY_EXPIRES_AT_MS = "expires_at_ms"
    const val KEY_ISSUED_AT_MS = "issued_at_ms"
    const val KEY_GRANT_ID = "grant_id"

    /**
     * 🔴 允许出现在**成功凭据包**里的键全集。测试用它钉死「根凭据永不出中枢」：
     * 任何新字段没登记进这里，`BrokerProtocolTest` 就会红。
     * `stoken` / `stokenCookie` / `cookieString` / `loginToken` 不在此列，也不得加入此列。
     */
    val ALLOWED_BUNDLE_KEYS = setOf(
        KEY_VERSION, KEY_OK, KEY_SCOPE, KEY_TOKEN_KIND, KEY_TOKEN, KEY_UID, KEY_REGION,
        KEY_DEVICE_ID, KEY_ACCOUNT_ID, KEY_EXPIRES_AT_MS, KEY_ISSUED_AT_MS, KEY_GRANT_ID,
    )

    /** code 存活上限：报告 §6.3 写死 ≤5min。 */
    const val CODE_TTL_MS = 5 * 60_000L

    /** 待授权请求的存活上限：与 code 同量级，超期中枢直接丢弃（内存不留陈迹）。 */
    const val PENDING_TTL_MS = 5 * 60_000L

    /** 单个消费方包最多同时持有的未消费 code 数（防同厂兄弟把中枢内存灌满）。 */
    const val MAX_CODES_PER_CALLER = 8

    /** 全中枢未消费 code 总数上限。 */
    const val MAX_CODES_TOTAL = 64

    /** 单个消费方包最多同时持有的待授权请求数。 */
    const val MAX_PENDING_PER_CALLER = 4

    /**
     * 四元组里 **token 的提前失效余量**：中枢发出的票，到期时刻减去这段之后的取票请求
     * 一律按「已过期」重签，避免消费方拿着一张刚踩线的票去撞官方。
     * 与 [com.gimw.arco.data.auth.StoredCredential.SKEW_MS] 同口径（60s）。
     */
    const val TOKEN_SKEW_MS = 60_000L

    /**
     * `profile` 票的建议 TTL（15 分钟）。
     *
     * 为什么一个「没有票据」的 scope 也需要到期时刻：消费方侧的缓存可用性判定只有一条
     * （[CredentialBundle.isUsableAt] 要求 `expiresAtMs > 0`）。留 0 就等于强迫每次显示昵称/头像
     * 都跨进程问中枢一次；给一个短 TTL 既压掉往返，又保证「中枢换了账号」最迟 15 分钟后被看到。
     */
    const val PROFILE_TTL_MS = 15 * 60_000L
}

/**
 * 授权范围。**一个 scope 就是一种发放物**，四者互不隐含（给了 ugc 不等于给 profile）。
 *
 * 报告 §5.2 的发放表；`creator` 属 P3，本版本**声明但不发放**（[BrokerCore] 会如实拒），
 * 目的是把「协议里有、实现里没有」写成代码事实，而不是文档里一句「以后再说」。
 */
enum class Scope(val wire: String) {
    /** `{ugc_token, gameUid, region, device_id}` —— 四元组，消费方直连官方 UGC 网关。 */
    UGC("ugc"),

    /** arco-auth 自签 ES256 JWT（`sub = u<gameUid>`）—— 消费方访问自家云。 */
    CLOUD("cloud"),

    /** 只读身份 `{gameUid, accountId, region}`，**无票据**。 */
    PROFILE("profile"),

    /** 创作者中心 cookie 对。P3，本版本拒发。 */
    CREATOR("creator"),
    ;

    companion object {
        fun fromWire(w: String): Scope? = entries.firstOrNull { it.wire == w }

        /** 解析 `"ugc,cloud"`；含未知项 ⇒ null（🔴 绝不忽略未知项：忽略=静默降权）。 */
        fun parseList(raw: String?): List<Scope>? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return null
            val parts = text.split(',')
            if (parts.size > entries.size) return null
            val out = ArrayList<Scope>(parts.size)
            for (p in parts) {
                val s = fromWire(p.trim()) ?: return null
                if (out.contains(s)) return null
                out += s
            }
            return out
        }
    }
}

/** 票的种类：消费方据此决定往哪个头里塞。**没有「不知道是什么票」这种状态**。 */
enum class TokenKind(val wire: String) {
    UGC_TOKEN("ugc_hk4e_token"),
    ARCO_JWT("arco_jwt"),
    NONE("none"),
    ;

    companion object {
        fun fromWire(w: String): TokenKind? = entries.firstOrNull { it.wire == w }
    }
}

/**
 * SDK 对消费方呈现的错误分档（报告 §7.3）。
 *
 * 🔴 前三档**逐字沿用** [com.gimw.arco.data.auth.UgcCredentialFailure] 的语义，
 * 不另发明一套口径：`NoCredential` 才引导登录，`RefreshFailed` **绝不**引导重扫
 * （那是 2026-10 那次「一次网络抖动把健康账号甩回扫码墙」事故的教训，见 AuthManager R16 N4 注释）。
 *
 * ⚠️ 这里**没有**「需要用户点同意」这一档：待授权不是失败，而是 `ok=1` 的正常应答
 * （[BrokerContract.KEY_NEEDS_CONSENT] + [BrokerContract.KEY_REQUEST_ID]）。把它做成错误码，
 * 消费方就会写成 `when(err)` 的一条分支去「处理错误」，而正确的动作是拉起授权页 —— 协议形态
 * 决定调用方的心智，别让一次正常流程看起来像事故。
 */
enum class BrokerError(val wire: String) {
    NoCredential("no_credential"),
    RefreshFailed("refresh_failed"),
    PersistFailed("persist_failed"),

    /** grant 已被撤销或从未存在 ⇒ 清本地票据，重新走 authorize()。 */
    Revoked("revoked"),

    /** 调用方身份不过（签名不同 / 权限没拿到 / 请求被别的包转手）。 */
    UnauthorizedCaller("unauthorized_caller"),

    /** 请求本身不合法：版本不匹配、缺 nonce、scope 未知、uid 非法。 */
    BadRequest("bad_request"),

    /** 该 scope 本版本不发（creator = P3）。 */
    UnsupportedScope("unsupported_scope"),

    /** 中枢侧一次性 code 已用掉/过期/ nonce 不符。 */
    BadCode("bad_code"),
    ;

    companion object {
        fun fromWire(w: String): BrokerError? = entries.firstOrNull { it.wire == w }
    }
}

/**
 * 中枢签发的一份凭据包。**必须原子看待**：ugc 的 4 个字段缺任何一个，消费方拿去打官方
 * 只会得到 `-1000433`（官方「设备不一致」的误导性报错）。
 *
 * 因此 [isValid] 按 **scope** 校验字段组合，而不是「非空字段数够了就行」。
 */
data class CredentialBundle(
    val scope: Scope,
    val gameUid: String,
    val tokenKind: TokenKind,
    val token: String?,
    val region: String?,
    val deviceId: String?,
    val accountId: String?,
    /** 到期墙钟毫秒；0 = 未知（🔴 未知一律按已过期处理，见 [expiresInMs]）。 */
    val expiresAtMs: Long,
    val issuedAtMs: Long,
    val grantId: String,
) {
    /**
     * 🔴 覆盖 data class toString：默认实现会把 token/deviceId 原样打印进 logcat。
     * 口径（2026-10-31 用户裁决）：UID/accountId 非隐私 ⇒ 明文；**token 家族仍长度化**
     * （「凭据明文绝不进日志」红线不随 UID 放开）。
     */
    override fun toString(): String =
        "CredentialBundle(scope=${scope.wire}, uid=$gameUid, kind=${tokenKind.wire}, " +
            "token=${if (token.isNullOrEmpty()) "未设置" else "已设置(${token.length}位)"}, " +
            "region=$region, deviceId=${if (deviceId.isNullOrEmpty()) "未设置" else "已设置(${deviceId.length}位)"}, " +
            "accountId=$accountId, expiresInMs=${expiresInMs(System.currentTimeMillis())}, " +
            "grant=$grantId)"

    fun expiresInMs(nowMs: Long): Long = expiresAtMs - nowMs

    /** 到期时刻减去 [BrokerContract.TOKEN_SKEW_MS] 之后即视为不可用（含「到期时刻未知」）。 */
    fun isUsableAt(nowMs: Long): Boolean =
        expiresAtMs > 0L && expiresAtMs - nowMs > BrokerContract.TOKEN_SKEW_MS

    /** 按 scope 的字段组合是否自洽。false ⇒ 中枢不得发放，消费方不得采信。 */
    fun isValid(): Boolean = when (scope) {
        Scope.UGC -> gameUid.isNotBlank() && !token.isNullOrEmpty() &&
            tokenKind == TokenKind.UGC_TOKEN && !region.isNullOrBlank() && !deviceId.isNullOrBlank()

        Scope.CLOUD -> gameUid.isNotBlank() && !token.isNullOrEmpty() &&
            tokenKind == TokenKind.ARCO_JWT && region == null && deviceId == null

        Scope.PROFILE -> gameUid.isNotBlank() && token == null && tokenKind == TokenKind.NONE

        Scope.CREATOR -> false
    }

    fun toBundleMap(): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        m[BrokerContract.KEY_VERSION] = BrokerContract.PROTOCOL_VERSION
        m[BrokerContract.KEY_OK] = "1"
        m[BrokerContract.KEY_SCOPE] = scope.wire
        m[BrokerContract.KEY_UID] = gameUid
        m[BrokerContract.KEY_TOKEN_KIND] = tokenKind.wire
        token?.let { m[BrokerContract.KEY_TOKEN] = it }
        region?.let { m[BrokerContract.KEY_REGION] = it }
        deviceId?.let { m[BrokerContract.KEY_DEVICE_ID] = it }
        accountId?.let { m[BrokerContract.KEY_ACCOUNT_ID] = it }
        m[BrokerContract.KEY_EXPIRES_AT_MS] = expiresAtMs.toString()
        m[BrokerContract.KEY_ISSUED_AT_MS] = issuedAtMs.toString()
        m[BrokerContract.KEY_GRANT_ID] = grantId
        return m
    }

    companion object {
        /**
         * 从响应 Map 还原。**任何**字段缺失/非法 ⇒ null（不猜默认值：
         * 把「缺 region」当「region=空串」发往官方，得到的是一条归因错误的 `-1000433`）。
         */
        fun fromMap(map: Map<String, String>): CredentialBundle? {
            if (map[BrokerContract.KEY_OK] != "1") return null
            val scope = Scope.fromWire(map[BrokerContract.KEY_SCOPE] ?: return null) ?: return null
            val kind = TokenKind.fromWire(map[BrokerContract.KEY_TOKEN_KIND] ?: return null) ?: return null
            val bundle = CredentialBundle(
                scope = scope,
                gameUid = map[BrokerContract.KEY_UID] ?: return null,
                tokenKind = kind,
                token = map[BrokerContract.KEY_TOKEN],
                region = map[BrokerContract.KEY_REGION],
                deviceId = map[BrokerContract.KEY_DEVICE_ID],
                accountId = map[BrokerContract.KEY_ACCOUNT_ID],
                expiresAtMs = map[BrokerContract.KEY_EXPIRES_AT_MS]?.toLongOrNull() ?: return null,
                issuedAtMs = map[BrokerContract.KEY_ISSUED_AT_MS]?.toLongOrNull() ?: return null,
                grantId = map[BrokerContract.KEY_GRANT_ID] ?: return null,
            )
            return bundle.takeIf { it.isValid() }
        }
    }
}

/**
 * 账号行（`listAccounts` 的返回元素）。🔴 2026-10-31 用户裁决：UID 非隐私 ⇒ 线上明文
 * （原「只有掩码、不构成账号枚举面」的设计随裁决作废；调用方本就被 signature 权限收口为同厂应用）。
 */
data class SharedAccount(val uid: String, val hasGrant: Boolean, val scopes: List<Scope>) {
    fun toWire(): String = uid + ";" + (if (hasGrant) "1" else "0") + ";" +
        scopes.joinToString("+") { it.wire }

    companion object {
        fun parseWire(raw: String): SharedAccount? {
            val parts = raw.split(';')
            if (parts.size != 3) return null
            val scopes = if (parts[2].isEmpty()) emptyList()
            else parts[2].split('+').map { Scope.fromWire(it) ?: return null }
            return SharedAccount(parts[0], parts[1] == "1", scopes)
        }
    }
}

/**
 * 一次待授权请求（消费方 authorize 时落在中枢内存里，等用户在授权页上处置）。
 *
 * [nonceHash] 而非 nonce 原文：中枢**不需要**知道 nonce（nonce 只由消费方在兑换时提供），
 * 存哈希是为了让「授权页被第三方直接 am start 拉起」也拿不到可兑换的东西。
 */
data class PendingConsent(
    val requestId: String,
    val callerPackage: String,
    val scopes: List<Scope>,
    val preferredUid: String?,
    val nonceHash: String,
    val createdAtMs: Long,
    /** 扫码授权(2026-11-01):用户在授权页同意后回填的账号;null = 尚未处置。 */
    val approvedUid: String? = null,
)

/**
 * 一条持久授权：`{消费方包名, gameUid, scopes}` 可撤销。
 * [labelSnapshot] = 授权时中枢自己解析的应用名（不信任消费方自报）；null = 旧格式行（显示回退包名）。
 * 🔴 纯中枢本地展示字段，不进任何线协议。
 */
data class Grant(
    val id: String,
    val callerPackage: String,
    val gameUid: String,
    val scopes: List<Scope>,
    val issuedAtMs: Long,
    val lastUsedAtMs: Long,
    val labelSnapshot: String? = null,
) {
    fun allows(scope: Scope): Boolean = scopes.contains(scope)

    companion object {
        fun key(callerPackage: String, gameUid: String) = "$callerPackage|$gameUid"
    }
}

/** 中枢记录「一次性 code 已经发出去了」的事实；兑换时按 code 的哈希查回它。 */
data class IssuedCode(
    val codeHash: String,
    val callerPackage: String,
    val gameUid: String,
    val scopes: List<Scope>,
    val nonceHash: String,
    val expiresAtMs: Long,
    val used: Boolean,
)
