package com.gimw.arco.data.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * JWT 缓存 + 云通道可用性判定（T17 阶段 3；v9 加「换票下放预检 + 瞬时短退避」，加固报告 §5.2/§9.2）。
 *
 * 四件事：
 * 1. **按 `expiresAt` 复用**：一张票在到期前（留 [REFRESH_SKEW_SEC] 提前量）只换一次；
 *    🔴 只存内存，绝不持久化 —— JWT 泄漏面比 SharedPreferences 上的凭据密文更难收。
 * 2. **判定结果缓存**：`availability` 反映「Edge Function 可达 ∧ JWT 获取成功」，
 *    消费点（UI 开关 / 同玩好友拉取）只读缓存，**不为开关本身发请求**。
 * 3. **不重试风暴**：单飞 mutex + 失败冷却；冷却期内复用上次真实失败，不再打 Edge Function。
 *    🔴 冷却**按 gameUid 分区**（[negativesByUid]）：多账号下 A 的失败绝不能回放给 B。
 *    🔴 v9 冷却**按失败类型分级**：Transport（网络/服务端瞬时）= [TRANSPORT_COOLDOWN_MS] 15s 短闸
 *    + 自动重试一次（见 4）；其余（凭据类确定性失败）维持 60s。
 *    「未登录 / 凭据不可得」= [CloudException.Disabled] **不进冷却**。
 * 4. **换票预检（下放）**：真正换票前先由 [preflight] 直连米哈游自查登录态（走用户自己的 IP）——
 *    `Dead` ⇒ 本地判死抛 [CloudException.GameLoginDead]（不发换票）；`NetworkError` ⇒ 不拦换票
 *    （绑定命中时换票可成功）。Transport 失败后经 [retryScope] 在 15s 后自动重试一次
 *    （「云端繁忙，将自动重试」的机制本体）。
 *
 * 进程内用 [Shared]：判定与票面缓存只有全局唯一才谈得上「避免每次拉数据都探测」。
 */
class CloudAccess(
    private val auth: ArcoAuthHttp = ArcoAuthClient(),
    private val preflight: CloudPreflight = MihoyoPreflight(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : CloudTokens {

    companion object {
        /** 生产共享实例（凭据源由 App 接线处注入，见 [useCredentialSource]）。 */
        val Shared = CloudAccess()

        /** 到期前提前换票的余量：抵消客户端墙钟误差，避免踩线 401。 */
        private const val REFRESH_SKEW_SEC = 300L

        /** 失败冷却：与 Edge Function 服务端 60s 防重放缓存同口径，再密也不会更快出结果。 */
        private const val FAILURE_COOLDOWN_MS = 60_000L

        /** v9：Transport（瞬时故障）短冷却——上游阵发是分钟级，15s 后自动重试命中率远高于 60s 死等。 */
        private const val TRANSPORT_COOLDOWN_MS = 15_000L
    }

    @Volatile
    private var credentialSource: (suspend (String) -> ScanCredential?)? = null

    /** v9：Transport 失败后的自动重试作用域（AppGate 装配时注入；未注入 = 不自动重试，单测默认无）。 */
    @Volatile
    private var retryScope: CoroutineScope? = null

    /** 安装凭据源；**首个生效**（多处接线时后来的那份与它等价，不必替换）。 */
    fun useCredentialSource(source: suspend (String) -> ScanCredential?) {
        if (credentialSource == null) credentialSource = source
    }

    /** 安装自动重试作用域（首个生效）。 */
    fun useRetryScope(scope: CoroutineScope) {
        if (retryScope == null) retryScope = scope
    }

    private val mutex = Mutex()

    /** 🔴 [token] 的快速路径在锁外读它，而换票写在锁内、可能是另一个线程 ⇒ 必须用并发安全表。 */
    private val tokensByUid = ConcurrentHashMap<String, CloudToken>()

    /** v9：Transport 自动重试的在途标记（每 uid 至多一个在途重试，防风暴）。 */
    private val retryInFlight = ConcurrentHashMap<String, Boolean>()

    /**
     * 负缓存：**按 gameUid 分区**（异常 + 冷却截止时刻合成一个不可变对）。
     *
     * 🔴 2026-10-20 多账号事故：此前是**单个全局字段**，于是「B 账号换票失败」的冷却会原样回放给
     * A 账号 —— A 一张请求都没发、服务端日志里全是 200，UI 却显示 B 那条「云登录凭据无效」/
     * 「云请求失败」。实测证据：21:32（13:32 UTC）湖北 IP 连换 4 个账号，`arco-auth` 4 次全 200，
     * 客户端仍报错 ⇒ 失败是**从别人那儿抄来的**。用 ConcurrentHashMap 让每个 UID 只看得见自己的失败。
     *
     * 值整体不可变（`Negative` 是 data class）⇒ 锁外快路径读到的一定是「完整的一对」，不会出现
     * 「读到新时刻配旧异常」。键数量受账号数约束，不会无界增长。
     */
    private val negativesByUid = ConcurrentHashMap<String, Negative>()

    /**
     * 最近一次 [probe] 的账号。`availability` 是**单账号口径**的结论（UI 只显示当前账号那一条通道），
     * 所以只有「被探测过的那个账号」有权改写它 —— 否则别的账号的后台失败会把当前账号的绿灯打灭。
     */
    @Volatile
    private var probedUid: String? = null

    private val _availability = MutableStateFlow(false)

    /** 缓存的云通道判定，UI 直接 collect（初值 false = 尚未验通）。 */
    val availability: StateFlow<Boolean> = _availability.asStateFlow()

    /** 只读缓存判定，绝不触发网络。 */
    fun cachedAvailable(): Boolean = _availability.value

    override suspend fun token(gameUid: String): CloudToken {
        // 锁外这两道只是「省一次排队」的快路径，允许读到过期状态；
        // 🔴 权威判定是下面拿到锁之后的复查：缺它时，并发调用方会全部越过锁外那道冷却、
        // 在 mutex 上排成一队各发一次换票请求（真机 3 连 POST 的根因）。
        liveToken(gameUid)?.let { return it }
        rethrowCooldown(gameUid)?.let { throw it }
        return mutex.withLock {
            liveToken(gameUid)?.let { return it }
            rethrowCooldown(gameUid)?.let { throw it }
            val fresh = try {
                val credential = credentialSource?.invoke(gameUid) ?: throw CloudException.Disabled
                val evidence = runPreflight(gameUid, credential)
                auth.fetchJwt(credential, evidence)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CloudException) {
                recordFailure(gameUid, e)
                CloudTelemetry.bumpFailure(gameUid, e)
                throw e
            }
            tokensByUid[gameUid] = fresh
            negativesByUid.remove(gameUid)
            publishAvailability(gameUid, true)
            CloudDiagnostics.record("换票成功（uid=$gameUid）")
            CloudTelemetry.bump("mint_ok", gameUid)
            fresh
        }
    }

    /**
     * v9 换票预检 → v10 返回证据：Dead ⇒ 本地判死（不发换票）；NetworkError ⇒ 不拦
     * （绑定命中时换票可成功；未绑定 + 无证据 = 服务端 verify_unavailable，与「上游不可达」同分类）；
     * Ok ⇒ 返回 [AttestEvidence] 供换票随票上报（服务端未绑定凭据据此零上游签发 attested 票）。
     * 预检结果各自上报遥测 + 诊断环。
     */
    private suspend fun runPreflight(gameUid: String, credential: ScanCredential): AttestEvidence? {
        return when (val result = preflight.check(credential)) {
            is PreflightResult.Ok -> {
                CloudTelemetry.bump("preflight_ok", gameUid)
                result.evidence
            }
            PreflightResult.Dead -> {
                CloudDiagnostics.record("预检：游戏登录态已失效（uid=$gameUid）")
                CloudTelemetry.bump("preflight_dead", gameUid)
                throw CloudException.GameLoginDead
            }
            PreflightResult.NetworkError -> {
                // 预检自身的网络失败不代表登录态死——放行换票，让真正的失败在换票处归类。
                CloudTelemetry.bump("preflight_net", gameUid)
                null
            }
        }
    }

    /**
     * 作废后重取（401 唯一一次重试的入口）。
     * 连冷却一起清：否则「刚失败过」会把这次本该立即重取的尝试直接挡回。
     *
     * 🔴 这条口子只服务两处：网关 401 重放（能走到这儿说明上一张票是真取到的）、
     * 登出（登录后必须立刻可用）。冷却只在**拿不到票**时生效，两者不冲突。
     * 🔴 只清 [gameUid] 自己那一条 —— 清别人的等于把别的账号的失败记录也一起抹掉。
     */
    override fun invalidate(gameUid: String) {
        tokensByUid.remove(gameUid)
        negativesByUid.remove(gameUid)
        retryInFlight.remove(gameUid)
        publishAvailability(gameUid, false)
    }

    /** 此刻取票会命中负缓存（直接重放旧失败、不发请求）⇒ true。 */
    override fun isCoolingDown(gameUid: String): Boolean = rethrowCooldown(gameUid) != null

    /**
     * 只验证「[gameUid] 的云通道此刻是否可用」，**不认领** [availability] 的归属
     * （与 [probe] 的区别：后台同步校验不应把 UI 绿灯改判成正在被同步的那个旧账号）。
     *
     * [ignoreCooldown] = true 时先清掉该 UID 的负缓存再真取一次票：用于清理「陈旧失败留痕」——
     * 若不清，60s 冷却会让校验直接重放刚才那条失败，失败记录就永远清不掉（切号见到的幽灵报错）。
     */
    suspend fun verifyChannel(gameUid: String, ignoreCooldown: Boolean = false): Boolean {
        if (gameUid.isBlank()) return false
        if (ignoreCooldown) negativesByUid.remove(gameUid)
        return try {
            token(gameUid)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudException) {
            false
        }
    }

    /**
     * 云通道判据：能拿到 JWT 就算通。命中缓存时**一个请求都不发**。
     * [gameUid] 为 null（未登录）⇒ 直接 false，不打网络。
     *
     * 🔴 结果一律写回 [availability]（票面按 UID 分区，判定只有一个）：切号后新账号拿不到票时，
     * 不能留着上一个账号的 `true`，否则 UI 会显示一条死通道。
     */
    suspend fun probe(gameUid: String?): Boolean {
        if (gameUid.isNullOrBlank()) {
            probedUid = null
            _availability.value = false
            return false
        }
        // 先认领「这条判定归谁」，再取票：取票过程中的成功/失败都由 publishAvailability 按本 UID 改写。
        probedUid = gameUid
        val available = try {
            token(gameUid)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudException) {
            false
        }
        _availability.value = available
        return available
    }

    // ------------------------------------------------------------------ 内部

    private fun liveToken(gameUid: String): CloudToken? {
        val token = tokensByUid[gameUid] ?: return null
        val nowSec = nowMs() / 1000L
        return token.takeIf { it.expiresAtSec - REFRESH_SKEW_SEC > nowSec }
    }

    private fun rethrowCooldown(gameUid: String): CloudException? {
        val negative = negativesByUid[gameUid] ?: return null
        if (negative.failure is CloudException.Disabled) return null
        return negative.failure.takeIf { nowMs() < negative.untilMs }
    }

    private fun recordFailure(gameUid: String, e: CloudException) {
        // Disabled 一个请求都没发，不算失败 ⇒ 清掉该 UID 的冷却，登录完立刻能用。
        if (e is CloudException.Disabled) {
            negativesByUid.remove(gameUid)
        } else {
            // v9：Transport（瞬时）短冷却；凭据类确定性失败维持 60s。
            val cooldown = if (e is CloudException.Transport) TRANSPORT_COOLDOWN_MS else FAILURE_COOLDOWN_MS
            negativesByUid[gameUid] = Negative(e, nowMs() + cooldown)
            CloudDiagnostics.record("换票失败（uid=$gameUid）：${e.message}")
            scheduleTransportRetry(gameUid, e)
        }
        publishAvailability(gameUid, false)
    }

    /**
     * v9：Transport 失败 ⇒ 15s 后自动重试一次（每 uid 至多一个在途重试）。
     * 重试即直接 [token]：届时冷却已过，成功则清负缓存并恢复 availability，失败则重新记录。
     * 其余失败类型（凭据/协议）不自动重试——重试无意义。
     */
    private fun scheduleTransportRetry(gameUid: String, e: CloudException) {
        if (e !is CloudException.Transport) return
        val scope = retryScope ?: return
        if (retryInFlight.putIfAbsent(gameUid, true) != null) return
        scope.launch {
            try {
                delay(TRANSPORT_COOLDOWN_MS)
            } finally {
                retryInFlight.remove(gameUid)
            }
            runCatching { token(gameUid) }
        }
    }

    /**
     * 只有「当前被探测的账号」能改写 [availability]。
     * 从未探测过（[probedUid] 为 null）时按旧行为直接写，保持单账号场景零变化。
     */
    private fun publishAvailability(gameUid: String, available: Boolean) {
        val probed = probedUid
        if (probed != null && probed != gameUid) return
        _availability.value = available
    }

    private data class Negative(val failure: CloudException, val untilMs: Long)
}
