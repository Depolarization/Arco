package com.gimw.arco.sdk

import com.gimw.arco.data.auth.StoredCredential

/**
 * 中枢的**判定核心**：把一次跨进程调用变成「拒 / 待授权 / 元数据 / 票据」四选一。
 *
 * 🔴 这里**不碰任何 android 类型，也不碰任何凭据来源**。凭据怎么来（AuthManager 定向续期、
 * CloudAccess 换 JWT）由平台侧的 [CredentialIssuer] 实现；本文件只负责：
 * 协议校验 → 调用方身份 → grant 判定 → code 生命周期 → 组装响应。
 * 这么切的理由不是洁癖：这些判定是「撤销后必须立刻拒发」「nonce 不符必须一次性烧掉」
 * 这类**只能在单测里被证伪**的安全性质。
 *
 * 与报告 §6.3 的唯一偏离（有意的）：`exchange` 只回**授权元数据**（uid/scopes/grant_id），
 * 票据一律走 `acquire` 单一路径发放。报告原文让 exchange 直接回 CredentialBundle，
 * 那会多出第二条发放面 —— 审计面与撤销面都必须是**一处**，否则「撤销后仍在漏票」没法一句话证明。
 */
class BrokerCore(
    private val vault: CodeVault,
    private val grants: GrantStore,
    private val issuer: CredentialIssuer,
    private val accounts: BrokerAccountSource,
    private val identity: CallerIdentityResolver,
    private val log: BrokerLog = BrokerLog.NOOP,
) {

    companion object {
        /** 一次性 code 必须至少 32 位十六进制：短于此直接拒，省掉一次哈希与查表。 */
        private const val MIN_CODE_HEX_LEN = 32
        private const val MIN_NONCE_LEN = 16
    }

    /**
     * @param callerPackage 由传输层给出的**已核实**调用方包名（Android：Binder.getCallingUid()
     *   → getPackagesForUid；provider 无法伪造，因为核实动作在系统侧）。
     * @param permissionGranted 是否持有 signature 权限（同证书才可能持有）。
     */
    suspend fun handle(
        callerPackage: String,
        permissionGranted: Boolean,
        method: String,
        request: Map<String, String>,
    ): Map<String, String> {
        if (callerPackage.isBlank() || !permissionGranted) {
            log.warn("拒绝：调用方身份或权限不过 caller=$callerPackage method=$method")
            return failure(BrokerError.UnauthorizedCaller, "caller identity or permission missing")
        }
        if (method !in BrokerContract.METHODS) {
            return failure(BrokerError.BadRequest, "unknown method")
        }
        if (request[BrokerContract.KEY_VERSION] != BrokerContract.PROTOCOL_VERSION) {
            return failure(BrokerError.BadRequest, "protocol version mismatch")
        }
        val identityOk = identity.isTrustedBrokerCaller(callerPackage)
        if (!identityOk) {
            log.warn("拒绝：调用方证书与中枢不同源 caller=$callerPackage")
            return failure(BrokerError.UnauthorizedCaller, "signing certificate not trusted")
        }
        return when (method) {
            BrokerContract.METHOD_PING -> ok(mapOf(BrokerContract.KEY_BROKER_VERSION to BrokerContract.PROTOCOL_VERSION))
            BrokerContract.METHOD_LIST_ACCOUNTS -> listAccounts(callerPackage)
            BrokerContract.METHOD_AUTHORIZE -> authorize(callerPackage, request)
            BrokerContract.METHOD_EXCHANGE -> exchange(callerPackage, request)
            BrokerContract.METHOD_ACQUIRE -> acquire(callerPackage, request)
            BrokerContract.METHOD_REVOKE -> revoke(callerPackage, request)
            else -> failure(BrokerError.BadRequest, "unknown method")
        }
    }

    // ------------------------------------------------------------------ 各方法

    private suspend fun listAccounts(callerPackage: String): Map<String, String> {
        val snapshot = accounts.snapshot()
        val owned = grants.grantsOf(callerPackage).associateBy { it.gameUid }
        val lines = snapshot.uids.map { uid ->
            SharedAccount(
                uid = uid,
                hasGrant = owned[uid] != null,
                scopes = owned[uid]?.scopes ?: emptyList(),
            ).toWire()
        }
        return ok(
            LinkedHashMap<String, String>().apply {
                put(BrokerContract.KEY_ACCOUNTS, lines.joinToString("|"))
                // 🔴 「一条都没有」与「这次没能读全」必须可分辨，否则消费方会把读不出来的账号
                //    列表当成「Arco 没登录」，进而引导用户去重扫 —— 那是本工程的老错误。
                put(BrokerContract.KEY_ACCOUNTS_COMPLETE, if (snapshot.complete) "1" else "0")
            },
        )
    }

    private suspend fun authorize(callerPackage: String, request: Map<String, String>): Map<String, String> {
        val nonce = request[BrokerContract.KEY_NONCE]?.trim().orEmpty()
        if (nonce.length < MIN_NONCE_LEN) {
            return failure(BrokerError.BadRequest, "nonce missing or too short")
        }
        val scopes = Scope.parseList(request[BrokerContract.KEY_SCOPES])
            ?: return failure(BrokerError.BadRequest, "scopes malformed")
        val unsupported = scopes.filter { it == Scope.CREATOR }
        if (unsupported.isNotEmpty()) {
            return failure(BrokerError.UnsupportedScope, "scope not issued in protocol v${BrokerContract.PROTOCOL_VERSION}")
        }
        val requestedUid = request[BrokerContract.KEY_UID]?.trim()?.takeIf { it.isNotEmpty() }
        // 🔴 扫码授权的轮询幂等(2026-11-01):同 nonce 的 pending 已存在 ⇒ 不再新建。
        //    已批准(用户在授权页扫了码并同意)⇒ 直接按批准账号发票;未批准 ⇒ 原样返回同
        //    requestId(消费方继续展示同一张码)。这发生在静默路径之前:批准后 grant 已落,
        //    静默路径也能发票,但批准账号可能不同于「轮询时能解析出的账号」,以批准记录为准。
        vault.pendingOfNonce(callerPackage, nonce)?.let { pending ->
            val approvedUid = pending.approvedUid
                ?: return ok(linkedMapOf(
                    BrokerContract.KEY_NEEDS_CONSENT to "1",
                    BrokerContract.KEY_REQUEST_ID to pending.requestId,
                    BrokerContract.KEY_UID to pending.preferredUid.orEmpty(),
                ))
            val code = vault.issueApprovedCode(callerPackage, nonce)
                ?: return failure(BrokerError.BadCode, "approved pending expired")
            return ok(mapOf(
                BrokerContract.KEY_CODE to code,
                BrokerContract.KEY_CODE_TTL_MS to BrokerContract.CODE_TTL_MS.toString(),
                BrokerContract.KEY_UID to approvedUid,
            ))
        }
        // 一次 handle 里只读一遍盘（snapshot 会走 Keystore 三态读，重复调用既慢又不必要地
        // 让「同一次请求内账号列表变了」这种分裂判定成为可能）。
        val snapshot = accounts.snapshot()
        val uid: String? = if (requestedUid != null) {
            when {
                requestedUid in snapshot.uids -> requestedUid
                snapshot.complete ->
                    return failure(BrokerError.NoCredential, "uid not present in broker store")
                // 🔴 读不全 ⇒「这个号不在盘上」这句话没有资格说；落回「稍后再试」，不引导重扫。
                else -> return failure(BrokerError.RefreshFailed, "broker store partially unreadable")
            }
        } else {
            when {
                // 本机只有一个账号 ⇒ 可以直接定。
                snapshot.uids.size == 1 -> snapshot.uids.single()
                // 一个都没读出来：读全了 = 真没登录；没读全 = 判不了。这两种对用户是两句话。
                snapshot.uids.isEmpty() && snapshot.complete ->
                    return failure(BrokerError.NoCredential, "no account on this device")
                snapshot.uids.isEmpty() ->
                    return failure(BrokerError.RefreshFailed, "broker store unreadable")
                // 多账号且没指定 ⇒ 交给人选，绝不代猜。
                else -> null
            }
        }

        if (uid != null) {
            val existing = grants.find(callerPackage, uid)
            if (existing != null && scopes.all { existing.allows(it) }) {
                // 已有覆盖所请求 scope 的 grant ⇒ 静默铸码，不再打扰用户（报告 §6.3 的静默路径）。
                val code = runCatching { vault.issueCodeSilently(callerPackage, uid, scopes, nonce) }
                    .getOrElse {
                        log.warn("静默铸码被限额挡下 caller=$callerPackage reason=${it.message}")
                        return failure(BrokerError.RefreshFailed, "code limit reached")
                    }
                return ok(
                    mapOf(
                        BrokerContract.KEY_CODE to code,
                        BrokerContract.KEY_CODE_TTL_MS to BrokerContract.CODE_TTL_MS.toString(),
                        BrokerContract.KEY_UID to uid,
                    ),
                )
            }
        }

        // 🔴 走到这里**必须**登记一条待授权请求并回 requestId：没有 id 的 needs_consent 是死路
        //    —— 消费方拿不到可拉起的授权页，用户点了同意也没有 code 可回（协议上等于永久卡在第一步）。
        //    uid 为 null（多账号未指定）时同样登记：选账号本来就是授权页的职责。
        val requestId = runCatching { vault.addPending(callerPackage, scopes, uid, nonce) }
            .getOrElse { return failure(BrokerError.RefreshFailed, "pending limit reached") }
        return ok(
            LinkedHashMap<String, String>().apply {
                put(BrokerContract.KEY_NEEDS_CONSENT, "1")
                put(BrokerContract.KEY_REQUEST_ID, requestId)
                // 「没有 preferred uid」与「preferred uid 是空串」在消费方侧是同一件事，
                // 但必须让键存在 ⇒ 消费方能区分「协议给了答案」与「字段缺失」。
                put(BrokerContract.KEY_UID, uid.orEmpty())
            },
        )
    }

    private suspend fun exchange(callerPackage: String, request: Map<String, String>): Map<String, String> {
        val code = request[BrokerContract.KEY_CODE]?.trim().orEmpty()
        val nonce = request[BrokerContract.KEY_NONCE]?.trim().orEmpty()
        if (code.length < MIN_CODE_HEX_LEN || nonce.length < MIN_NONCE_LEN) {
            return failure(BrokerError.BadRequest, "code or nonce malformed")
        }
        val issued = vault.redeem(code, callerPackage, nonce)
            ?: return failure(BrokerError.BadCode, "code unknown, used, expired, caller-mismatched or nonce-mismatched")
        val grant = grants.find(callerPackage, issued.gameUid)
            ?: return failure(BrokerError.Revoked, "grant withdrawn between consent and exchange")
        if (!issued.scopes.all { grant.allows(it) }) {
            return failure(BrokerError.Revoked, "grant no longer covers the consented scopes")
        }
        // 🔴 只回元数据。票据一律走 acquire —— 发放面必须只有一处。
        return ok(
            mapOf(
                BrokerContract.KEY_UID to grant.gameUid,
                BrokerContract.KEY_GRANT_ID to grant.id,
                BrokerContract.KEY_SCOPES to grant.scopes.joinToString(",") { it.wire },
                BrokerContract.KEY_ISSUED_AT_MS to grant.issuedAtMs.toString(),
            ),
        )
    }

    private suspend fun acquire(callerPackage: String, request: Map<String, String>): Map<String, String> {
        val uid = request[BrokerContract.KEY_UID]?.trim().orEmpty()
        if (uid.isEmpty()) return failure(BrokerError.BadRequest, "uid required")
        val scopeWire = request[BrokerContract.KEY_SCOPES]?.trim().orEmpty()
        if (scopeWire.contains(',')) {
            // 🔴 一次只取一种票：混着要会诱导消费方把两张不同 TTL 的东西当成一件事。
            return failure(BrokerError.BadRequest, "acquire takes exactly one scope")
        }
        val scope = Scope.fromWire(scopeWire) ?: return failure(BrokerError.BadRequest, "scope unknown")
        if (scope == Scope.CREATOR) return failure(BrokerError.UnsupportedScope, "creator scope is P3")

        val grant = grants.find(callerPackage, uid)
            ?: return failure(BrokerError.Revoked, "no grant for this caller and uid")
        if (!grant.allows(scope)) return failure(BrokerError.Revoked, "scope not granted")
        val snapshot = accounts.snapshot()
        if (uid !in snapshot.uids) {
            if (!snapshot.complete) {
                // 🔴 读不出来 ≠ 账号没了：这里如果直接 revokeFor，一次 Keystore 抖动就会
                //    把用户点过同意的授权**永久**抹掉（下次得重新授权，且没人知道为什么）。
                return failure(BrokerError.RefreshFailed, "broker store partially unreadable")
            }
            // 盘上确定没有该账号（登出/被移除）⇒ 授权行留着也没用，就地清掉，别让它一直「看似有效」。
            grants.revokeFor(callerPackage, uid)
            return failure(BrokerError.NoCredential, "uid absent from broker store")
        }

        return when (val result = issuer.issue(uid, scope, grant.id)) {
            is IssueResult.Ok -> {
                val bundle = result.bundle
                if (!bundle.isValid()) {
                    // 🔴 不自洽的包（如 ugc 缺 region/device_id）**不发**：消费方拿它去打官方，
                    //    只会得到归因错误的 `-1000433`，然后把「中枢发票有问题」排成「用户登录有问题」。
                    log.warn("签发原语给出的包字段不自洽 scope=${scope.wire} uid=${bundle.gameUid}")
                    failure(BrokerError.RefreshFailed, "issued bundle malformed")
                } else if (grants.find(callerPackage, uid) == null) {
                    // 🔴 发票途中的复查（静态审查发现 3A）：issuer.issue 是秒级网络操作，期间
                    //    revoke 可能已发生——在飞的这一张在回程时被拦下，撤销面就真正闭环了。
                    failure(BrokerError.Revoked, "grant withdrawn during issuance")
                } else {
                    grants.touch(grant.id)
                    ok(bundle.toBundleMap())
                }
            }

            is IssueResult.Failed -> {
                log.warn("签发失败 scope=${scope.wire} reason=${result.error.wire}")
                failure(result.error, "issuer refused")
            }
        }
    }

    private suspend fun revoke(callerPackage: String, request: Map<String, String>): Map<String, String> {
        val uid = request[BrokerContract.KEY_UID]?.trim()?.takeIf { it.isNotEmpty() }
        val targets = if (uid == null) grants.grantsOf(callerPackage).map { it.gameUid } else listOf(uid)
        var removed = false
        for (target in targets) {
            if (grants.revokeFor(callerPackage, target)) removed = true
            // 🔴 撤销必须把「已经发出去、还没兑换的 code」一起作废，否则存在一段
            //    「用户已点撤销、但那张票照样能换出凭据」的窗口。
            vault.invalidateCodes(callerPackage, target)
        }
        return ok(mapOf("revoked" to if (removed) "1" else "0"))
    }

    // ------------------------------------------------------------------ 组装

    /**
     * 响应组装。**不过滤空值**：`accounts=""`（本机没账号）与「没有 accounts 这个键」
     * 是两件不同的事，后者会让消费方把「空列表」读成「协议不支持」并触发错误的降级。
     */
    private fun ok(extra: Map<String, String>): Map<String, String> =
        LinkedHashMap<String, String>().apply {
            put(BrokerContract.KEY_VERSION, BrokerContract.PROTOCOL_VERSION)
            put(BrokerContract.KEY_OK, "1")
            putAll(extra)
        }

    private fun failure(error: BrokerError, safeMessage: String): Map<String, String> =
        LinkedHashMap<String, String>().apply {
            put(BrokerContract.KEY_VERSION, BrokerContract.PROTOCOL_VERSION)
            put(BrokerContract.KEY_OK, "0")
            put(BrokerContract.KEY_ERR, error.wire)
            put(BrokerContract.KEY_MSG, safeMessage)
        }
}

/** 凭据发放原语。平台侧实现必须**只**返回派生凭据，绝不返回 stoken 家族的任何字段。 */
interface CredentialIssuer {
    suspend fun issue(gameUid: String, scope: Scope, grantId: String): IssueResult
}

sealed class IssueResult {
    class Ok(val bundle: CredentialBundle) : IssueResult()
    class Failed(val error: BrokerError) : IssueResult()
}

/** 中枢盘上到底有哪些账号（只读，不切活跃账号）。 */
interface BrokerAccountSource {
    suspend fun snapshot(): AccountSnapshot
}

/**
 * 一次账号读取的**结果**，而不是一份名单。
 *
 * 🔴 [complete] = false 的含义是「盘上**可能**还有读不出来的账号」（Keystore 开机未就绪 /
 * DPAPI 容器损坏 / 该条密文本次解不开），这与「账号不存在」是两件不同的事。
 * 把二者混为一谈会复刻本工程反复出现过的那类事故：一次读取抖动被当成「没登录」，
 * 进而删数据 / 甩用户回扫码墙（见 CredentialStore 三态读、AuthManager R16 N4）。
 * 因此**任何**「据此撤销授权 / 判定无凭据」的分支都必须先看 [complete]。
 */
data class AccountSnapshot(val uids: List<String>, val complete: Boolean) {
    fun contains(uid: String): Boolean = uids.contains(uid)
}

/**
 * 调用方证书是否可信。**核实动作必须在平台侧**（PackageManager 读签名），
 * 本接口只是把结论递进来；实现方返回 false 的一切情形都应当是「默认拒」。
 */
interface CallerIdentityResolver {
    suspend fun isTrustedBrokerCaller(callerPackage: String): Boolean
}

interface BrokerLog {
    fun info(message: String)
    fun warn(message: String)

    companion object {
        val NOOP = object : BrokerLog {
            override fun info(message: String) {}
            override fun warn(message: String) {}
        }
    }
}

