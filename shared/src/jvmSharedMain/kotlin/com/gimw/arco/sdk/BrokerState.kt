package com.gimw.arco.sdk

import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.sync.withLock

/**
 * 中枢侧的**易失状态**：待授权请求 + 一次性 code。全部只在内存，**永不落盘**。
 *
 * 为什么用「哈希作键」而不是明文 code：
 * 一旦中枢进程被 dump（ rooted 设备上的 `/data/anr`、hprof、或崩溃日志附带内存片段），
 * 明文 code 就是一张还能用的兑换券。存 `sha256(code)` ⇒ 内存里最多剩下一堆摘要，
 * 摘要反推不出 code，而兑换方本来就持有 code 原文（自己生成的）。
 * 🔴 这不是「防同机恶意软件」（报告 §5.6 明言不承诺），只是把泄露面从「票据」缩到「摘要」。
 *
 * 三条生命周期约束，逐条有单测钉死：
 * 1. **单次使用**：兑换即置 `used`，第二次兑换直接 `BadCode`（即使还在 TTL 内）。
 * 2. **TTL ≤5min**：超期即拒，并在任意一次触碰时顺带清理（不常驻陈迹）。
 * 3. **nonce 绑定**：兑换时必须提供与授权时同一个 nonce 的哈希 ⇒ 即便 code 被同签名的
 *    兄弟应用从别处截到手，没有 nonce 也换不出票（报告 §6.3 的「防重放」那一环）。
 */
class CodeVault(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val random: SecureRandom = SecureRandom(),
) {

    private val lock = Any()

    /** requestId → 待授权请求。 */
    private val pending = LinkedHashMap<String, PendingConsent>()

    /** sha256(code) → 已发出的 code。 */
    private val codes = LinkedHashMap<String, IssuedCode>()

    /** 消费方请求 authorize：登记待授权请求，返回 requestId。 */
    fun addPending(
        callerPackage: String,
        scopes: List<Scope>,
        preferredUid: String?,
        nonce: String,
    ): String {
        require(scopes.isNotEmpty()) { "授权请求必须至少带一个 scope" }
        require(nonce.isNotBlank()) { "授权请求必须带 nonce" }
        val id = synchronized(lock) {
            gcLocked()
            val mine = pending.values.count { it.callerPackage == callerPackage }
            require(mine < BrokerContract.MAX_PENDING_PER_CALLER) { "pending_limit" }
            val requestId = "req-" + hex(12)
            pending[requestId] = PendingConsent(
                requestId = requestId,
                callerPackage = callerPackage,
                scopes = scopes,
                preferredUid = preferredUid,
                nonceHash = sha256Hex(nonce),
                createdAtMs = nowMs(),
            )
            requestId
        }
        return id
    }

    fun pendingOf(requestId: String): PendingConsent? = synchronized(lock) {
        gcLocked()
        pending[requestId]?.takeIf { it.createdAtMs + BrokerContract.PENDING_TTL_MS > nowMs() }
    }

    /**
     * 按 (调用方, nonce 哈希) 查待授权请求——**扫码授权的查找键**(2026-11-01)。
     * 消费方先 authorize 建待授权请求、再把 nonce 展示成二维码;用户在授权页扫码同意后,
     * 消费方轮询 authorize:本方法定位到同一请求 ⇒ 已批则发票,未批则幂等返回同 requestId。
     * caller 必须匹配(pending 建立时的 Binder 身份),不匹配按查无处理。
     */
    fun pendingOfNonce(callerPackage: String, nonce: String): PendingConsent? = synchronized(lock) {
        gcLocked()
        val hash = sha256Hex(nonce)
        pending.values.firstOrNull {
            it.callerPackage == callerPackage && it.nonceHash == hash &&
                it.createdAtMs + BrokerContract.PENDING_TTL_MS > nowMs()
        }
    }

    /**
     * 扫码侧查找:**不知调用方**(手机不识别兄弟应用包名——包可见性+零信任),
     * 仅按 nonce 定位;返回后调用方以 pending 里的 Binder 身份为准。
     */
    fun pendingOfNonceAny(nonce: String): PendingConsent? = synchronized(lock) {
        gcLocked()
        val hash = sha256Hex(nonce)
        pending.values.firstOrNull {
            it.nonceHash == hash && it.createdAtMs + BrokerContract.PENDING_TTL_MS > nowMs()
        }
    }

    /** 扫码授权:用户同意后回填批准账号(不改 createdAt/TTL;幂等,重复批准以最后一次为准)。 */
    fun approvePending(requestId: String, approvedUid: String) {
        synchronized(lock) {
            val cur = pending[requestId] ?: return
            pending[requestId] = cur.copy(approvedUid = approvedUid)
        }
    }

    /**
     * 扫码授权取票:已批准的 pending 直接铸码并消费(**不经授权页二次铸码**)。
     * pending 不存在/未批准/超期 ⇒ null。票据 TTL/单次使用/nonce 绑定与 [issueCode] 完全一致。
     */
    fun issueApprovedCode(callerPackage: String, nonce: String): String? = synchronized(lock) {
        gcLocked()
        val hash = sha256Hex(nonce)
        val pending = pending.values.firstOrNull {
            it.callerPackage == callerPackage && it.nonceHash == hash &&
                it.createdAtMs + BrokerContract.PENDING_TTL_MS > nowMs()
        } ?: return null
        val uid = pending.approvedUid ?: return null
        val raw = mintLocked(callerPackage, uid, pending.scopes, pending.nonceHash)
        this.pending.remove(pending.requestId)
        raw
    }

    /** 列出某消费方的待授权请求（授权页在「被直接拉起、没带 requestId」时用）。 */
    fun pendingFor(callerPackage: String): List<PendingConsent> = synchronized(lock) {
        gcLocked()
        pending.values.filter { it.callerPackage == callerPackage }
    }

    fun dropPending(requestId: String) {
        synchronized(lock) { pending.remove(requestId) }
    }

    /**
     * 用户在中枢里点「同意」⇒ 铸一张一次性 code。返回 code **原文**（只经由 Activity result
     * 交回发起者一次，中枢不留副本）。
     */
    fun issueCode(pending: PendingConsent, gameUid: String, scopes: List<Scope>): String {
        require(scopes.all { pending.scopes.contains(it) }) { "code_scope_subset" }
        return synchronized(lock) {
            val raw = mintLocked(pending.callerPackage, gameUid, scopes, pending.nonceHash)
            this.pending.remove(pending.requestId)
            raw
        }
    }

    /**
     * 静默路径：已存在覆盖所请求 scope 的 grant ⇒ 不经授权页直接铸码（报告 §6.3）。
     * 与 [issueCode] 共用 [mintLocked]，因此限额、TTL、nonce 绑定这三条约束对两条路径**同样成立**。
     */
    fun issueCodeSilently(callerPackage: String, gameUid: String, scopes: List<Scope>, nonce: String): String {
        require(scopes.isNotEmpty()) { "授权请求必须至少带一个 scope" }
        require(nonce.isNotBlank()) { "授权请求必须带 nonce" }
        return synchronized(lock) {
            mintLocked(callerPackage, gameUid, scopes, sha256Hex(nonce))
        }
    }

    private fun mintLocked(callerPackage: String, gameUid: String, scopes: List<Scope>, nonceHash: String): String {
        require(scopes.isNotEmpty()) { "code needs at least one scope" }
        gcLocked()
        val mine = codes.values.count { it.callerPackage == callerPackage && !it.used }
        check(mine < BrokerContract.MAX_CODES_PER_CALLER) { "code_limit" }
        check(codes.size < BrokerContract.MAX_CODES_TOTAL) { "code_total_limit" }
        val raw = hex(24)
        codes[sha256Hex(raw)] = IssuedCode(
            codeHash = sha256Hex(raw),
            callerPackage = callerPackage,
            gameUid = gameUid,
            scopes = scopes,
            nonceHash = nonceHash,
            expiresAtMs = nowMs() + BrokerContract.CODE_TTL_MS,
            used = false,
        )
        return raw
    }

    /**
     * 兑换一次性 code。**任何**不通过（未知 / 已用 / 过期 / nonce 不符 / 调用方不符）
     * 都返回 null，且**已用位置一律消耗**——nonce 不符也消耗，否则攻击者可以对同一 code
     * 反复试探 nonce。
     */
    fun redeem(code: String, callerPackage: String, nonce: String): IssuedCode? {
        val hash = sha256Hex(code)
        return synchronized(lock) {
            gcLocked()
            val record = codes[hash] ?: return@synchronized null
            // 🔴 先摘走再判定：判定失败的 code 不允许第二次被尝试。
            codes.remove(hash)
            if (record.used) return@synchronized null
            if (record.expiresAtMs <= nowMs()) return@synchronized null
            if (record.callerPackage != callerPackage) return@synchronized null
            if (record.nonceHash != sha256Hex(nonce)) return@synchronized null
            record
        }
    }

    /** 静默续取路径不需要 code，但仍要能查出「这张 code 是给谁的」——测试与诊断用。 */
    fun outstandingCodes(): Int = synchronized(lock) {
        gcLocked()
        codes.size
    }

    fun outstandingPending(): Int = synchronized(lock) {
        gcLocked()
        pending.size
    }

    /** 撤销某个 grant 后，把该 (包名, uid) 尚未消费的 code 一并作废。 */
    fun invalidateCodes(callerPackage: String, gameUid: String) {
        synchronized(lock) {
            val dead = codes.entries.filter {
                it.value.callerPackage == callerPackage && it.value.gameUid == gameUid
            }.map { it.key }
            dead.forEach { codes.remove(it) }
        }
    }

    private fun gcLocked() {
        val now = nowMs()
        pending.entries.filter { it.value.createdAtMs + BrokerContract.PENDING_TTL_MS <= now }
            .map { it.key }.forEach { pending.remove(it) }
        codes.entries.filter { it.value.expiresAtMs <= now }.map { it.key }.forEach { codes.remove(it) }
    }

    private fun hex(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun sha256Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * 持久授权表。落盘由平台侧 [GrantPersistence] 负责（Android = 独立 SharedPreferences 文件），
 * 本类只管**判定**，好让「撤销后立刻拒发」这类安全性质能在 JVM 里被证伪。
 *
 * 🔴 表里存的是 `{包名, gameUid, scopes, 时间}`，**没有任何票据**：它泄了也只是泄「谁授权了谁」，
 * 不泄凭据。因此不加密（与 `AccountPool` 同级），但主 App 已 `allowBackup=false` ⇒ 不进云备份。
 */
class GrantStore(private val persistence: GrantPersistence, private val nowMs: () -> Long = { System.currentTimeMillis() }) {

    /**
     * 用 [Mutex] 而不是 `synchronized`：临界区里有挂起的 `persistence.loadAll()`/`saveAll()`，
     * synchronized 块内出现挂起点是编译错（K2 直接拒），Mutex 本就为「跨挂起持有」而生。
     * 本表的操作频率 = 中枢被调用频率（个位数/分钟），互斥开销可忽略。
     */
    private val mutex = kotlinx.coroutines.sync.Mutex()
    private var cache: List<Grant>? = null

    suspend fun all(): List<Grant> = mutex.withLock {
        cache ?: persistence.loadAll().also { cache = it }
    }

    suspend fun find(callerPackage: String, gameUid: String): Grant? =
        all().firstOrNull { it.callerPackage == callerPackage && it.gameUid == gameUid }

    suspend fun grantsOf(callerPackage: String): List<Grant> =
        all().filter { it.callerPackage == callerPackage }

    /** 首次同意或补授新 scope ⇒ 覆盖写入同一行（一个 (包名,uid) 只有一条 grant）。 */
    suspend fun grant(
        callerPackage: String,
        gameUid: String,
        scopes: List<Scope>,
        labelSnapshot: String? = null,
    ): Grant {
        val now = nowMs()
        // 🔴 读-改-写必须在**同一个**临界区（静态审查发现 b）：find() 与写入分属两个临界区时，
        // 并发 grant 同一 (caller,uid) 会整行覆盖、丢掉先到的 scope 合并。
        return mutex.withLock {
            val list = (cache ?: persistence.loadAll()).toMutableList()
            val existing = list.firstOrNull { it.callerPackage == callerPackage && it.gameUid == gameUid }
            val next = if (existing == null) {
                Grant(
                    id = "g" + now.toString(16) + callerPackage.hashCode().toString(16),
                    callerPackage = callerPackage,
                    gameUid = gameUid,
                    scopes = scopes,
                    issuedAtMs = now,
                    lastUsedAtMs = now,
                    labelSnapshot = labelSnapshot?.takeIf { it.isNotBlank() },
                )
            } else {
                val merged = (existing.scopes + scopes).distinct()
                // 应用名快照随每次同意刷新（空值不覆盖旧快照）。
                existing.copy(
                    scopes = merged,
                    lastUsedAtMs = now,
                    labelSnapshot = labelSnapshot?.takeIf { it.isNotBlank() } ?: existing.labelSnapshot,
                )
            }
            list.removeAll { it.callerPackage == callerPackage && it.gameUid == gameUid }
            list += next
            cache = list
            persistence.saveAll(list)
            next
        }
    }

    suspend fun touch(grantId: String) {
        val now = nowMs()
        mutex.withLock {
            val list = (cache ?: persistence.loadAll()).toMutableList()
            val idx = list.indexOfFirst { it.id == grantId }
            if (idx >= 0) {
                list[idx] = list[idx].copy(lastUsedAtMs = now)
                cache = list
                persistence.saveAll(list)
            }
        }
    }

    suspend fun revoke(grantId: String): Boolean {
        var removed = false
        mutex.withLock {
            val list = (cache ?: persistence.loadAll()).toMutableList()
            removed = list.removeAll { it.id == grantId }
            if (removed) {
                cache = list
                persistence.saveAll(list)
            }
        }
        return removed
    }

    suspend fun revokeFor(callerPackage: String, gameUid: String): Boolean {
        val id = all().firstOrNull { it.callerPackage == callerPackage && it.gameUid == gameUid }?.id ?: return false
        return revoke(id)
    }

    /** 中枢账号被删（登出/移除账号）⇒ 与该 uid 相关的授权全部失效。 */
    suspend fun revokeForGameUid(gameUid: String) {
        mutex.withLock {
            val list = (cache ?: persistence.loadAll()).toMutableList()
            val hit = list.removeAll { it.gameUid == gameUid }
            if (hit) {
                cache = list
                persistence.saveAll(list)
            }
        }
    }

    /**
     * 内存表与磁盘脱钩（账号切换/重装后强制重读）。
     * 🔴 与读写**同一把** mutex（静态审查发现 b）：`cache` 非 @Volatile，用另一个监视器
     * （synchronized(this)）清它就是可见性洞。
     */
    suspend fun invalidateCache() {
        mutex.withLock { cache = null }
    }
}

/** grant 的落盘接口。Android 侧用 SharedPreferences；单测用内存实现。 */
interface GrantPersistence {
    suspend fun loadAll(): List<Grant>
    suspend fun saveAll(grants: List<Grant>)
}


/**
 * grant 行的**持久化编解码**（U+001F 分隔）。抽到 jvmSharedMain 的理由不是洁癖：
 * 「旧格式 6 段行兼容解码」「label 控制符消毒」「往返无损」这些不变量必须在 JVM 单测里可证伪。
 * label 可能含任意字符（PackageManager.loadLabel 的返回不受我们控制）⇒ 落盘前消毒
 * （控制符与分隔符替换为空格），decode 对段数不对的行返回 null（fail-closed,调用方跳过）。
 */
internal object GrantRowCodec {
    /** 行内字段分隔符（单元分隔符 U+001F；label 消毒保证内容里不会出现）。 */
    internal val SEP: String = Char(0x1F).toString()
    private const val FIELD_COUNT_NEW = 7
    private const val FIELD_COUNT_LEGACY = 6

    fun encode(g: Grant): String = listOf(
        g.id,
        g.callerPackage,
        g.gameUid,
        g.scopes.joinToString("+") { it.wire },
        g.issuedAtMs.toString(),
        g.lastUsedAtMs.toString(),
        g.labelSnapshot.orEmpty(),
    ).joinToString(SEP) { sanitize(it) }

    fun decode(line: String): Grant? {
        val parts = line.split(SEP)
        if (parts.size != FIELD_COUNT_NEW && parts.size != FIELD_COUNT_LEGACY) return null
        val label = if (parts.size == FIELD_COUNT_NEW) sanitize(parts[6]).takeIf { it.isNotEmpty() } else null
        val scopes = if (parts[3].isEmpty()) emptyList()
        else parts[3].split('+').map { Scope.fromWire(it) ?: return null }
        val issued = parts[4].toLongOrNull() ?: return null
        val used = parts[5].toLongOrNull() ?: return null
        return Grant(
            id = parts[0], callerPackage = parts[1], gameUid = parts[2],
            scopes = scopes, issuedAtMs = issued, lastUsedAtMs = used, labelSnapshot = label,
        )
    }

    /** 控制符与分隔符消毒（label 的来源不受我们控制；其余字段本就不含）。 */
    private fun sanitize(text: String): String =
        text
            .replace(Char(0x1F), ' ')
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
}