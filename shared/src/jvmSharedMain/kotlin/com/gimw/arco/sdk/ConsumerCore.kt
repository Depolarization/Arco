package com.gimw.arco.sdk

import java.security.SecureRandom

/**
 * 消费方 SDK 的**平台无关内核**（报告 §6.2 的 `ArcoLoginSdk`）。
 *
 * 它不认识 ContentProvider、不认识 Bundle、也不起 socket —— 只依赖两个抽象：
 * [BrokerTransport]（与中枢的一次调用往返）与 [ConsentLauncher]（把用户送到中枢的授权页）。
 * ⇒ 状态机的每一条边都能在 JVM 单测里跑：中枢缺席、用户拒绝、code 兑换失败、
 * 缓存票到期、撤销后清票据。真正接 Android 的那层只做类型翻译。
 *
 * 🔴 消费方侧的凭据缓存**不进本内核**（那是宿主 App 的存储决定），本层只经
 * [ConsumerCache] 接口读写，好让「取到票→缓存命中→零次中枢调用」这种可观测行为被钉住。
 */
class ConsumerCore(
    private val transport: BrokerTransport,
    private val consent: ConsentLauncher,
    private val cache: ConsumerCache,
    private val random: SecureRandom = SecureRandom(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {

    /** 中枢此刻是否可达且协议匹配。消费方 UI 用它决定「登录入口」是否显示「需启动 Arco」。 */
    suspend fun ping(): Boolean =
        transport.call(BrokerContract.METHOD_PING, requestOf())?.get(BrokerContract.KEY_OK) == "1"

    /**
     * 账号列表（明文 UID，2026-10-31 裁决；无票据）。中枢缺席 ⇒ null，与「空列表」区分开（[BrokerError] 的口径同理）。
     *
     * 🔴 [AccountList.complete] = false 时宿主**不得**把它渲染成「Arco 未登录」：
     * 那只是中枢这一次没能把盘上的账号读全。判据缺失（老中枢没回这个键）按不完整处理。
     */
    suspend fun listAccounts(): AccountList? {
        val response = transport.call(BrokerContract.METHOD_LIST_ACCOUNTS, requestOf()) ?: return null
        if (response[BrokerContract.KEY_OK] != "1") return null
        val raw = response[BrokerContract.KEY_ACCOUNTS].orEmpty()
        val accounts = if (raw.isEmpty()) emptyList() else raw.split('|').mapNotNull { SharedAccount.parseWire(it) }
        return AccountList(accounts, complete = response[BrokerContract.KEY_ACCOUNTS_COMPLETE] == "1")
    }

    /**
     * 首次授权（或补授新 scope）。**可能**触发用户交互。
     *
     * 返回的 [AuthorizeOutcome.Granted] 只带 uid 与 scope，**不带票据** —— 票据一律走 [acquire]，
     * 与中枢侧「发放面只有一处」是同一条纪律的两端。
     */
    suspend fun authorize(uid: String?, scopes: List<Scope>): AuthorizeOutcome {
        if (scopes.isEmpty()) return AuthorizeOutcome.Failed(BrokerError.BadRequest)
        val unsupported = scopes.filter { it == Scope.CREATOR }
        if (unsupported.isNotEmpty()) return AuthorizeOutcome.Failed(BrokerError.UnsupportedScope)
        val nonce = nonce()
        val request = requestOf(
            BrokerContract.KEY_NONCE to nonce,
            BrokerContract.KEY_SCOPES to scopes.joinToString(",") { it.wire },
        ).apply { uid?.let { put(BrokerContract.KEY_UID, it) } }

        val first = transport.call(BrokerContract.METHOD_AUTHORIZE, request)
            ?: return AuthorizeOutcome.Unavailable
        if (first[BrokerContract.KEY_OK] != "1") {
            return AuthorizeOutcome.Failed(parseError(first) ?: BrokerError.BadRequest)
        }
        if (first[BrokerContract.KEY_NEEDS_CONSENT] == "1") {
            val requestId = first[BrokerContract.KEY_REQUEST_ID]
                ?: return AuthorizeOutcome.Failed(BrokerError.BadRequest)
            // 中枢可能已经把账号定下来了（本机只有一个账号）⇒ 带着它去授权页，用户只需确认、不必选。
            val resolved = first[BrokerContract.KEY_UID]?.takeIf { it.isNotEmpty() } ?: uid
            val code = consent.launch(requestId, nonce, scopes, resolved)
                ?: return AuthorizeOutcome.Denied
            return exchangeAndReport(code, nonce)
        }
        val code = first[BrokerContract.KEY_CODE]
            ?: return AuthorizeOutcome.Failed(BrokerError.BadCode)
        return exchangeAndReport(code, nonce)
    }

    private suspend fun exchangeAndReport(code: String, nonce: String): AuthorizeOutcome {
        val request = requestOf(
            BrokerContract.KEY_CODE to code,
            BrokerContract.KEY_NONCE to nonce,
        )
        val response = transport.call(BrokerContract.METHOD_EXCHANGE, request)
            ?: return AuthorizeOutcome.Unavailable
        if (response[BrokerContract.KEY_OK] != "1") {
            return AuthorizeOutcome.Failed(parseError(response) ?: BrokerError.BadCode)
        }
        val grantedUid = response[BrokerContract.KEY_UID] ?: return AuthorizeOutcome.Failed(BrokerError.BadRequest)
        val grantedScopes = Scope.parseList(response[BrokerContract.KEY_SCOPES])
            ?: return AuthorizeOutcome.Failed(BrokerError.BadRequest)
        return AuthorizeOutcome.Granted(grantedUid, grantedScopes)
    }

    /**
     * 静默取票：先查缓存（可用即返回，**一次中枢调用都不发**），否则向中枢要一张新票。
     *
     * 🔴 `Revoked` / `NoCredential` 一律先清本地缓存再上抛：留着过期票据，宿主会
     * 反复拿一张已被撤销的票去撞墙，用户看到的是「撤销没生效」。
     */
    suspend fun acquire(uid: String, scope: Scope): AcquireResult {
        cache.load(uid, scope)?.takeIf { it.isUsableAt(nowMs()) }?.let { return AcquireResult.Cached(it) }
        val request = requestOf(
            BrokerContract.KEY_UID to uid,
            BrokerContract.KEY_SCOPES to scope.wire,
        )
        val response = transport.call(BrokerContract.METHOD_ACQUIRE, request)
            ?: return AcquireResult.Failed(BrokerError.NoCredential)
        if (response[BrokerContract.KEY_OK] != "1") {
            val error = parseError(response) ?: BrokerError.RefreshFailed
            if (error == BrokerError.Revoked || error == BrokerError.NoCredential) cache.clear(uid)
            return AcquireResult.Failed(error)
        }
        val bundle = CredentialBundle.fromMap(response)
            ?: return AcquireResult.Failed(BrokerError.BadRequest)
        if (!bundle.isValid()) return AcquireResult.Failed(BrokerError.BadRequest)
        cache.save(bundle)
        return AcquireResult.Issued(bundle)
    }

    /** 消费方主动解绑：清自己这一侧的全部票据，并通知中枢撤 grant。 */
    suspend fun revoke(uid: String?) {
        val request = requestOf().apply { uid?.let { put(BrokerContract.KEY_UID, it) } }
        transport.call(BrokerContract.METHOD_REVOKE, request)
        if (uid == null) cache.clearAll() else cache.clear(uid)
    }

    private fun requestOf(vararg pairs: Pair<String, String>) =
        LinkedHashMap<String, String>().apply {
            put(BrokerContract.KEY_VERSION, BrokerContract.PROTOCOL_VERSION)
            putAll(pairs)
        }

    private fun parseError(response: Map<String, String>): BrokerError? =
        BrokerError.fromWire(response[BrokerContract.KEY_ERR].orEmpty())

    private fun nonce(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

/** 与中枢的一次调用往返。返回 null = **中枢缺席**（没装、进程起不来、authority 不存在）。 */
fun interface BrokerTransport {
    suspend fun call(method: String, request: Map<String, String>): Map<String, String>?
}

/** 把用户送到中枢授权页；返回一次性 code，用户拒绝/关闭 ⇒ null。 */
fun interface ConsentLauncher {
    suspend fun launch(
        requestId: String,
        nonce: String,
        scopes: List<Scope>,
        preferredUid: String?,
    ): String?
}

/** 消费方侧的票据缓存。宿主自己决定加密方式（Android Keystore / DPAPI），本层不假设。 */
interface ConsumerCache {
    suspend fun load(uid: String, scope: Scope): CredentialBundle?
    suspend fun save(bundle: CredentialBundle)
    suspend fun clear(uid: String)
    suspend fun clearAll()
}

/**
 * 中枢账号名单。
 *
 * [complete] = false ⇒ 名单**不可信**（中枢那次没能把盘上账号读全），宿主只能显示「稍后再试」，
 * 不能显示「Arco 没有账号 / 未登录」——后者会催生重新扫码的错误引导。
 */
data class AccountList(val accounts: List<SharedAccount>, val complete: Boolean)

sealed class AuthorizeOutcome {
    class Granted(val uid: String, val scopes: List<Scope>) : AuthorizeOutcome()

    /** 用户在授权页里点了拒绝或直接关掉。 */
    data object Denied : AuthorizeOutcome()

    /** 连不上中枢 ⇒ 「启动 Arco」引导（报告 §7.3 的 BrokerMissing）。 */
    data object Unavailable : AuthorizeOutcome()

    class Failed(val error: BrokerError) : AuthorizeOutcome()
}

sealed class AcquireResult {
    class Issued(val bundle: CredentialBundle) : AcquireResult()

    /** 缓存命中。与 [Issued] 分开是**事实不同**：这条一次网络/进程往返都没有。 */
    class Cached(val bundle: CredentialBundle) : AcquireResult()

    class Failed(val error: BrokerError) : AcquireResult()
}
