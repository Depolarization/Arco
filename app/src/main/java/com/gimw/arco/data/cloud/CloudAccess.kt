package com.gimw.arco.data.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * JWT 缓存 + 云通道可用性判定（T17 阶段 3）。
 *
 * 三件事：
 * 1. **按 `expiresAt` 复用**：一张票在到期前（留 [REFRESH_SKEW_SEC] 提前量）只换一次；
 *    🔴 只存内存，绝不持久化 —— JWT 泄漏面比 SharedPreferences 上的凭据密文更难收。
 * 2. **判定结果缓存**：`availability` 反映「Edge Function 可达 ∧ JWT 获取成功」，
 *    消费点（UI 开关 / 同玩好友拉取）只读缓存，**不为开关本身发请求**。
 * 3. **不重试风暴**：单飞 mutex + 失败冷却 [FAILURE_COOLDOWN_MS]；冷却期内复用上次真实失败，
 *    不再打 Edge Function。「未登录 / 凭据不可得」= [CloudException.Disabled] **不进冷却**
 *    （它一个请求都没发，登录完必须立刻恢复）。
 *
 * 进程内用 [Shared]：判定与票面缓存只有全局唯一才谈得上「避免每次拉数据都探测」。
 */
class CloudAccess(
    private val auth: ArcoAuthHttp = ArcoAuthClient(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : CloudTokens {

    companion object {
        /** 生产共享实例（凭据源由 App 接线处注入，见 [useCredentialSource]）。 */
        val Shared = CloudAccess()

        /** 到期前提前换票的余量：抵消客户端墙钟误差，避免踩线 401。 */
        private const val REFRESH_SKEW_SEC = 300L

        /** 失败冷却：与 Edge Function 服务端 60s 防重放缓存同口径，再密也不会更快出结果。 */
        private const val FAILURE_COOLDOWN_MS = 60_000L
    }

    @Volatile
    private var credentialSource: (suspend (String) -> ScanCredential?)? = null

    /** 安装凭据源；**首个生效**（多处接线时后来的那份与它等价，不必替换）。 */
    fun useCredentialSource(source: suspend (String) -> ScanCredential?) {
        if (credentialSource == null) credentialSource = source
    }

    private val mutex = Mutex()
    private val tokensByUid = HashMap<String, CloudToken>()

    private var lastFailure: CloudException? = null
    private var failureUntilMs = 0L

    private val _availability = MutableStateFlow(false)

    /** 缓存的云通道判定，UI 直接 collect（初值 false = 尚未验通）。 */
    val availability: StateFlow<Boolean> = _availability.asStateFlow()

    /** 只读缓存判定，绝不触发网络。 */
    fun cachedAvailable(): Boolean = _availability.value

    override suspend fun token(gameUid: String): CloudToken {
        liveToken(gameUid)?.let { return it }
        rethrowCooldown()?.let { throw it }
        return mutex.withLock {
            liveToken(gameUid)?.let { return it }
            val credential = credentialSource?.invoke(gameUid) ?: throw CloudException.Disabled
            val fresh = try {
                auth.fetchJwt(credential)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CloudException) {
                recordFailure(e)
                throw e
            }
            tokensByUid[gameUid] = fresh
            lastFailure = null
            failureUntilMs = 0L
            _availability.value = true
            fresh
        }
    }

    /**
     * 作废后重取（401 唯一一次重试的入口）。
     * 连冷却一起清：否则「刚失败过」会把这次本该立即重取的尝试直接挡回。
     */
    override fun invalidate(gameUid: String) {
        tokensByUid.remove(gameUid)
        lastFailure = null
        failureUntilMs = 0L
        _availability.value = false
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
            _availability.value = false
            return false
        }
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

    private fun rethrowCooldown(): CloudException? {
        val failure = lastFailure ?: return null
        if (failure is CloudException.Disabled) return null
        if (nowMs() >= failureUntilMs) return null
        return failure
    }

    private fun recordFailure(e: CloudException) {
        lastFailure = e
        failureUntilMs = if (e is CloudException.Disabled) 0L else nowMs() + FAILURE_COOLDOWN_MS
        _availability.value = false
    }
}
