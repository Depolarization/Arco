package com.gimw.arco.data.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * JWT 缓存 + 云通道可用性判定（T17 阶段 3）。
 *
 * 三件事：
 * 1. **按 `expiresAt` 复用**：一张票在到期前（留 [REFRESH_SKEW_SEC] 提前量）只换一次；
 *    🔴 只存内存，绝不持久化 —— JWT 泄漏面比 SharedPreferences 上的凭据密文更难收。
 * 2. **判定结果缓存**：`availability` 反映「Edge Function 可达 ∧ JWT 获取成功」，
 *    消费点（UI 开关 / 同玩好友拉取）只读缓存，**不为开关本身发请求**。
 * 3. **不重试风暴**：单飞 mutex + 失败冷却 [FAILURE_COOLDOWN_MS]；冷却期内复用上次真实失败，
 *    不再打 Edge Function。🔴 冷却必须在**拿到锁之后**复查：排队中的调用方早就通过了锁外那道判断，
 *    只查一次等于每个排队者各发一次请求。
 *    🔴 冷却**按 gameUid 分区**（[negativesByUid]）：多账号下 A 的失败绝不能回放给 B，
 *    否则会出现「服务端全 200、客户端却报登录失效」的幽灵故障。
 *    「未登录 / 凭据不可得」= [CloudException.Disabled] **不进冷却**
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

    /** 🔴 [token] 的快速路径在锁外读它，而换票写在锁内、可能是另一个线程 ⇒ 必须用并发安全表。 */
    private val tokensByUid = ConcurrentHashMap<String, CloudToken>()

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
            val credential = credentialSource?.invoke(gameUid) ?: throw CloudException.Disabled
            val fresh = try {
                auth.fetchJwt(credential)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CloudException) {
                recordFailure(gameUid, e)
                throw e
            }
            tokensByUid[gameUid] = fresh
            negativesByUid.remove(gameUid)
            publishAvailability(gameUid, true)
            fresh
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
        publishAvailability(gameUid, false)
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
            negativesByUid[gameUid] = Negative(e, nowMs() + FAILURE_COOLDOWN_MS)
        }
        publishAvailability(gameUid, false)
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
