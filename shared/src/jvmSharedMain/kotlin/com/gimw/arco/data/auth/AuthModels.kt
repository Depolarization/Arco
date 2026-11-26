package com.gimw.arco.data.auth

/**
 * 鉴权链路数据模型。
 *
 * 口径（2026-10-31 用户裁决）：UID / accountId **不是隐私数据**，日志面（toString / ArcoLog）
 * 一律明文；token 家族（stoken / loginToken / ugcToken / cookieString / stokenCookie）仍是凭据，
 * toString 里只允许 `maskSecret` 的「已设置(N位)」长度化形态。真实凭据只存在于
 * [CredentialStore] 的密文里，绝不进日志、异常消息或提交信息。
 */

/** 失败分类，UI 据此决定「引导重登」还是「稍后重试」。 */
enum class AuthErrorCode {
    /** 本地没有可用凭据：正常引导扫码登录。 */
    NOT_LOGGED_IN,

    /** 凭据存在但被官方判定失效（stoken 过期 / 被踢）：必须重新扫码。 */
    CREDENTIAL_INVALID,

    /** 官方返回结构或状态取值与代码假设不符：协议变更，不能当成登录成功。 */
    PROTOCOL_CHANGED,

    /** 网络失败（超时 / DNS / HTTP 5xx / 被拒重定向）：可重试，不需要重登。 */
    NETWORK_FAILED,

    /** 用户主动取消或会话被关闭。 */
    CANCELLED,

    /** 二维码或轮询窗口到期：需要重新发起扫码。 */
    EXPIRED,
}

/** 一次登录尝试的结果。 */
sealed class LoginResult {

    data class Success(
        val accountKey: String,
        val uidMasked: String,
        val ugcTokenExpireAt: Long,
    ) : LoginResult()

    data class Failure(
        val code: AuthErrorCode,
        val message: String,
        val retcode: Int? = null,
    ) : LoginResult()

    val isSuccess: Boolean get() = this is Success
}

/** 鉴权整体状态，[AuthManager.currentState] 的返回值。 */
sealed class AuthState {

    /** 未登录（无凭据或已退出）。 */
    data object SignedOut : AuthState()

    /** 已登录且 ugc_token 在有效期内。 */
    data class Authorized(
        val accountKey: String,
        val uidMasked: String,
        val tokenExpiresAt: Long,
        val stokenExpireKnown: Boolean,
        /**
         * 原神**角色 UID 明文**（如 `261958214`），供 UI 展示与官方端点入参使用。
         *
         * 🔴 为什么要有它（2026-10-03 用户裁定）：
         * 游戏角色 UID **不是隐私信息** —— 它在游戏内公开可见，且是本产品做数据聚合的身份锚点。
         * 此前 UI 一律渲染 [uidMasked]（`26******14`），用户明确要求「给玩家的 uid 打码完全没有必要」。
         *
         * ⚠️ 与「凭据脱敏」是两件事，不得混为一谈：
         * - 本字段是**展示/入参用**的明文字段；
         * - `stoken` / `cookie` / `ugc_token` 等**凭据**仍然绝不明文出现在 UI、日志或异常消息里；
         * - 2026-10-31 用户裁决：UID 非隐私，[StoredCredential.toString] 等**日志面**的
         *   UID/accountId 已明文化；token 家族仍长度化（凭据明文红线不变）。
         */
        val gameUid: String? = null,
    ) : AuthState()

    /** 已登录但 token 过期，正在自动重取。 */
    data class Refreshing(
        val accountKey: String,
        val uidMasked: String,
        /** 见 [Authorized.gameUid]：角色 UID 明文，供展示与入参。 */
        val gameUid: String? = null,
    ) : AuthState()

    /** 凭据失效，需要重新扫码。 */
    data class ReloginRequired(val code: AuthErrorCode, val message: String) : AuthState()

    /** 临时网络失败，保留登录态。 */
    data class TransientFailure(val message: String) : AuthState()

    /** 官方协议与代码假设不一致（未经实测的字段缺失）。 */
    data class ProtocolChanged(val message: String) : AuthState()
}

/** 二维码会话的状态机取值。 */
sealed class QrState {

    /** 会话已构造但尚未发起 createQRLogin（非终态，UI 显示占位）。 */
    data object Idle : QrState()

    /** 二维码已下发，等待用户扫码。[expiresAt] 为墙钟毫秒。 */
    data class WaitingForScan(
        val qrContent: String,
        val expiresAt: Long,
        val note: String? = null,
    ) : QrState()

    /** 已扫码，等待用户在手机上确认。 */
    data class ScannedAwaitingConfirm(val expiresAt: Long) : QrState()

    /** 确认成功并取回凭据（凭据只在内存对象里，UI 不得打印）。 */
    data class Succeeded(val credentials: LoginCredentials) : QrState()

    /** 会话被取消（用户退出页面或主动取消）。 */
    data class Cancelled(val reason: String) : QrState()

    /** 二维码或轮询窗口到期，需要重新发起。 */
    data class Expired(val reason: String) : QrState()

    /** 失败，带分类错误码。 */
    data class Failed(val code: AuthErrorCode, val message: String, val retcode: Int? = null) : QrState()

    val isTerminal: Boolean
        get() = this is Succeeded || this is Cancelled || this is Expired || this is Failed
}

/**
 * 扫码确认后拿到的原始登录凭据。
 *
 * 凭据来源：官方 queryQRLoginStatus 在「已确认」时通过 **Set-Cookie 响应头**下发凭据
 * （ltoken_v2 / cookie_token_v2 / ltuid / account_mid_v2 / account_id 等），
 * 而非 JSON body。[cookieString] 为合并后的完整 Cookie 串，供后续 genAuthKey 使用。
 *
 * [stoken] / [gameUid] 为从 cookie 中提取的单个字段值，供 accountKey 派生与 UI 展示；
 * 三个字段都可能为空（官方未返回时如实报 [AuthErrorCode.PROTOCOL_CHANGED]，不伪造登录成功）。
 */
data class LoginCredentials(
    /** cookie 中名为 `stoken` 的值；官方 `_v2` 系凭据可能**不含**该 cookie，此时为 null。 */
    val stoken: String?,
    val loginToken: String?,
    /**
     * 原神**角色** UID。
     *
     * ⚠️ 扫码响应的 Set-Cookie 里**没有**这个值 —— 那里只有米游社账号 ID（见 [accountId]）。
     * 两者数值不同（本工程实测样本：aid=361655932 / game_uid=261958214），
     * 拿账号 ID 当 game_uid 会换票失败。故此处恒为 null，由 [AuthManager] 经
     * `getGameRecordCard` 发现后再落库。
     */
    val gameUid: String?,
    /**
     * 米游社**账号** ID（cookie `account_id` / `account_id_v2`）。
     * 用于账户分区键与展示，**绝不可**当作 `game_uid` 使用。
     */
    val accountId: String? = null,
    /**
     * 合并后的完整 Cookie 串（`name1=value1; name2=value2; ...`），来自 Set-Cookie 响应头。
     * 供 genAuthKey 等端点作为 Cookie 头发送；同名 cookie 后者覆盖前者。
     * 为 null 表示官方未下发 Set-Cookie（协议变更）。
     */
    val cookieString: String? = null,
    /**
     * **五字段 stoken cookie**：`stoken / mid / stuid / account_mid_v2 / account_id`。
     *
     * 与 [cookieString] 的区别（这是本工程最重要的一条凭据事实）：
     * - 网页版扫码（`/web/queryQRLoginStatus`）只下发 `ltoken_v2 / cookie_token_v2 / account_*`，
     *   **不含 `stoken`** ⇒ 用 [cookieString] 打 `genAuthKey` 必然 `rc=-100 登录状态失效`；
     * - App 版扫码（`/app/queryQRLoginStatus`）的 stoken 在 **响应体 `data.tokens[]`** 里
     *   （`token_type == 1`），`mid` / `stuid` 取 `data.user_info.mid` / `data.user_info.aid`；
     * - `genAuthKey` 只认这一条（官方实测：只发 `stoken` 单字段同样 `rc=-100`，
     *   必须 5 字段齐全）。
     */
    val stokenCookie: String? = null,
) {
    /**
     * 覆盖编译器为 data class 自动生成的 toString —— 默认实现会原样打印 stoken / loginToken / cookieString，
     * 在编译层就违反「凭据明文绝不进日志、异常消息、UI 文案」红线。
     * 口径（2026-10-31 用户裁决）：UID / accountId 非隐私，日志面明文；四个凭据字段仍走
     * [maskSecret] 的长度化形态（凭据明文红线不变）。
     */
    override fun toString(): String =
        "LoginCredentials(stoken=${maskSecret(stoken)}, loginToken=${maskSecret(loginToken)}, " +
            "gameUid=$gameUid, " +
            "accountId=$accountId, cookieString=${maskSecret(cookieString)}, " +
            "stokenCookie=${maskSecret(stokenCookie)})"
}

/** 加密存储的一条凭据记录（本对象在内存中是明文，落盘前必须整体 AES-GCM 加密）。 */
data class StoredCredential(
    /** Keystore 隔离键：由 UID/stoken 派生的哈希，不含明文身份信息。 */
    val accountKey: String,
    val gameUid: String?,
    val stoken: String?,
    val loginToken: String?,
    val ugcToken: String?,
    /** ugc_token 到期墙钟毫秒；0 表示未知。 */
    val ugcTokenExpireAt: Long,
    /** stoken 生命周期未实测，0 表示未知，不做固定 48 小时承诺。 */
    val stokenExpireAt: Long,
    val updatedAt: Long,
    /**
     * 合并后的完整 Cookie 串（来自 Set-Cookie 响应头），供 genAuthKey 等端点作为 Cookie 头发送。
     * 为 null 表示历史凭据（旧版本未保存 cookie 串）或官方未下发。
     * 落盘时由 CredentialStore 保存在 stoken 字段（复用，避免新增字段导致密文不兼容）。
     */
    val cookieString: String? = null,
    /**
     * 米游社**账号** ID（cookie `account_id` / `account_id_v2`）。
     *
     * 与 [gameUid]（原神角色 UID）是两个不同的值，**不得互相顶替**。
     * 用途：账户识别与展示。为 null 表示历史凭据未保存该字段。
     */
    val accountId: String? = null,
    /**
     * 写入 [updatedAt] 那一刻的单调时钟值（`SystemClock.elapsedRealtime()`，毫秒）。
     *
     * 存在的原因：**墙钟可被用户或系统回拨**（飞行模式自动对时、手动改表）。
     * 一旦 `currentTimeMillis()` 跳回过去，`ugcTokenExpireAt - now` 会恒为巨大正数，
     * 使一个已被服务端作废的 token 被判定长期有效，直到官方返回 401/403 才纠正 ——
     * 期间用户只会看到「一切正常」却什么都拿不到。
     *
     * 检测方式（见 [AuthManager.clockWentBackwards]）：`elapsedRealtime` 是单调递增的，
     * 若它比「本进程内上次见到的值」小，或当前墙钟比已落盘的 [updatedAt] 更早，
     * 即判定为回拨。
     *
     * 0 表示**该记录没有锚点**（历史数据或字段缺失），此时不做回拨判定，
     * 但仍按 [ugcTokenExpireAt] 判定过期 —— 刻意不做「无锚点即永久有效」的宽松假设。
     */
    val updatedAtElapsedRealtime: Long = 0L,
    /**
     * 五字段 stoken cookie（`stoken / mid / stuid / account_mid_v2 / account_id`）。
     *
     * `genAuthKey` 的 Cookie 头**只能**用它 —— 官方实测：只发 `stoken` 单字段、
     * 或发网页版 cookie（不含 stoken）都返回 `rc=-100 登录状态失效`。
     * 为 null 表示历史凭据（旧版本未保存）或官方未下发。
     */
    val stokenCookie: String? = null,
    /**
     * 角色所在区服（`cn_gf01` 官服 / `cn_qd01` 渠道服），取自官方角色列表或 ugc_token 响应。
     *
     * 用途：调用 UGC 网关时必须带 `X-Rpc-Ugc_login_region`（缺该头官方返回 `-1000433`）。
     * 为空表示未知 —— 此时网关请求会如实失败，绝不猜一个区服填进去。
     */
    val region: String? = null,
) {
    /**
     * 提前 [SKEW_MS] 视为过期，避免边界上用到刚失效的 token。
     *
     * 🔴 `ugcTokenExpireAt <= 0`（到期时间未知）**判为不可用、必须重取**，
     * 而不是「未知即不过期」。宽松假设会让一条解析不出 TTL 的历史凭据被永久当成有效，
     * 用户既拿不到数据、也等不到「请重新登录」的引导。
     */
    fun ugcTokenUsable(nowMillis: Long = System.currentTimeMillis()): Boolean =
        !ugcToken.isNullOrEmpty() &&
            ugcTokenExpireAt > 0L &&
            (ugcTokenExpireAt - nowMillis > SKEW_MS)

    fun uidMasked(): String = maskUid(gameUid)

    /**
     * 覆盖 data class 自动生成的 toString：默认实现会原样打印 stoken / loginToken / ugcToken，
     * 违反「凭据明文绝不进日志」红线。token / cookie 家族一律只输出「已设置/未设置 + 长度」。
     * 口径（2026-10-31 用户裁决）：UID / accountId / accountKey 非隐私（accountKey 本就是派生哈希），
     * 日志面明文输出；凭据字段仍长度化（凭据明文红线不变）。时间戳保留便于调试。
     */
    override fun toString(): String =
        "StoredCredential(accountKey=$accountKey, gameUid=$gameUid, " +
            "stoken=${maskSecret(stoken)}, loginToken=${maskSecret(loginToken)}, " +
            "ugcToken=${maskSecret(ugcToken)}, ugcTokenExpireAt=$ugcTokenExpireAt, " +
            "stokenExpireAt=$stokenExpireAt, updatedAt=$updatedAt, " +
            "cookieString=${maskSecret(cookieString)}, accountId=$accountId, " +
            "stokenCookie=${maskSecret(stokenCookie)}, region=$region)"

    companion object {
        const val SKEW_MS = 60_000L

        fun maskUid(uid: String?): String = when {
            uid == null -> ""
            uid.length <= 4 -> "*".repeat(uid.length)
            else -> uid.take(2) + "*".repeat(uid.length - 4) + uid.takeLast(2)
        }
    }
}

/** 凭据掩码：保留「是否设置」和长度用于调试，绝不输出任何原字符。 */
private fun maskSecret(value: String?): String =
    if (value.isNullOrEmpty()) "未设置" else "已设置(${value.length}位)"
