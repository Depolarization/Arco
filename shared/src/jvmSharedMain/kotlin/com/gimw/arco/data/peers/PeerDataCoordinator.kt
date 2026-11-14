// 同玩者数据的**唯一**调度器（2026-10-28 设计报告 §3.2/§3.5，用户裁决「账号级 A」）。
// 🔴 职责：全史 / 按天拉 `arco_public_games` 的 peer 行 + 24h TTL + 单飞 + 账号池绑定。
//    「永不」闸不搬家：真正的云端闸仍在 PeerRepository.fetchAndStore 里，本类不得绕过。
// 🔴 账号级触发：AppGate 在账号会话建立后 bind(selfUid, poolUids)，本人数据可用后 ensureFullHistory()；
//    记录页 / 天梯页只用 ensureFullHistory() 当失败重试钩子（TTL 成功才推进 ⇒ 失败下次重试），
//    以及 ensureDay() 拉当前浏览天的增量。页面不再直接调 PeerRepository。
// 🔴 2026-11-14（P0-4，用户批准「完善 peer 信息查询」）新增 [ensurePeerFresh]：
//    玩家信息对话框打开时的**定向自愈**——单 uid 增量拉公开行 + 当前赛季榜分点查，
//    10min/peer 节流（与对方上行 debounce 对齐）+ 单飞 + 失败不推进。
//    「对话框零网络」的旧纪律就此修订：对话框组件本身仍纯 UI，网络由 VM 经本类发起。
// 🔴 天梯仍不触发**本人战绩**同步：本类只拉公开 peer 行，绝不碰 SyncOrchestrator。
package com.gimw.arco.data.peers

import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.sync.MERGE_UPLOAD_WINDOW_MS
import com.gimw.arco.domain.time.dayBoundsEpoch
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "PeerCoordinator"

/** 一次补拉调度的结果：区分「没做（未绑定 / TTL 内 / 已有同键单飞）」与成功/失败（失败不推进 TTL）。 */
enum class PeerPullOutcome { NoOp, Success, Failed }

/**
 * 对话框榜分拉取的三态（2026-11-14 P0-4）：
 * - [PeerScoreOutcome.Skipped]：无赛季键 / 闸关 / 节流内 / 未绑定 ⇒ 显示层走既有缓存回退；
 * - [PeerScoreOutcome.Fresh]：拉到了当前赛季的**云上事实**——`score=null` = 不在榜或已隐藏
 *   （服务端 include 分支显式 `visible = 1`，`.agent_work/ladder-v4-season-key-compat.sql`）
 *   ⇒ 显示层隐藏分数行（诚实语义，不再显示任意旧赛季的缓存分）；
 * - [PeerScoreOutcome.Failed]：网络/协议失败 ⇒ 显示层回退缓存（不比现状差）。
 */
sealed interface PeerScoreOutcome {
    data object Skipped : PeerScoreOutcome
    data class Fresh(val score: Long?) : PeerScoreOutcome
    data object Failed : PeerScoreOutcome
}

/** [PeerDataCoordinator.ensurePeerFresh] 的双路结果。 */
data class PeerFreshResult(val matches: PeerPullOutcome, val score: PeerScoreOutcome)

/**
 * 构造参数面很窄（lambda 注入）：生产由 [createPeerDataCoordinator] 装配，
 * 单测直接传真值，不需要 Room / DataStore。
 */
class PeerDataCoordinator(
    private val pull: suspend (
        selfUid: String,
        poolUids: Set<String>,
        fromSec: Long,
        toSec: Long,
        profileFetchLimit: Int,
    ) -> Boolean,
    private val earliestPlayAt: suspend (selfUid: String) -> Long?,
    private val lastBackfillAt: suspend (selfUid: String) -> Long?,
    private val markBackfilled: suspend (selfUid: String, atMs: Long) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    // ── 以下为 2026-11-14 P0-4（对话框定向自愈）新增；带默认值 ⇒ 既有测试/装配无需感知 ──
    /** 单 peer 定向拉取（战绩增量/首拉）；[PeerRepository.fetchPeerGames] 的适配位。 */
    private val peerPull: suspend (selfUid: String, peerUid: String, fromSec: Long?, limit: Int) -> Boolean = { _, _, _, _ -> false },
    /** 该 peer 本地 MAX(play_at)（秒）；null = 本地无他的任何行 ⇒ 首拉走「最新 N 局」。 */
    private val maxPlayAtSec: suspend (peerUid: String) -> Long? = { null },
    /** 当前赛季榜分点查；null = 不在榜/已隐藏（诚实语义）。异常由 [ensurePeerFresh] 归类为 Failed。 */
    private val scorePull: suspend (selfUid: String, peerUid: String, seasonKey: String) -> Long? = { _, _, _ -> null },
    /** 云端总闸（备份开 ∧ 通道可用）——关 ⇒ 战绩与榜分一起停（既有裁决：关备份 = 零云端请求）。 */
    private val cloudEnabled: suspend (selfUid: String) -> Boolean = { true },
) {

    private data class Binding(val selfUid: String, val poolUids: Set<String>)

    @Volatile
    private var binding: Binding? = null

    private val fullLock = Any()
    private val fullInFlight = mutableSetOf<String>()

    private val dayLock = Any()
    private val dayInFlight = mutableSetOf<String>()

    // ── P0-4 对话框自愈状态（进程内存；不持久化——节流钟没有跨进程语义）──
    private val freshLock = Any()
    private val freshInFlight = mutableSetOf<String>()

    /** 🔴 键 = **peer uid 全局**（不分活跃账号）：peer 行跨账号共享同一本地库，A 查过 B 再查 = no-op。 */
    private val lastPeerFreshAt = ConcurrentHashMap<String, Long>()

    /**
     * 绑定当前账号与**账号池**（含已主动登出）。池未绑定前 [ensureFullHistory] / [ensureDay] 一律 no-op——
     * 否则会用「只有当前 uid」的残缺集合给本机账号落 peer 占位行。
     */
    fun bind(selfUid: String, poolUids: Set<String>) {
        if (selfUid.isBlank()) return
        val next = Binding(
            selfUid = selfUid,
            poolUids = (poolUids + selfUid).filter { it.isNotBlank() }.toSet(),
        )
        // 同一账号同一池的重复绑定（账号列表刷新会反复发同值）不重置任何状态。
        if (binding == next) return
        binding = next
    }

    /**
     * 全史补拉：`[自己最早一局, now]`，按账号 24h TTL + 单飞；**成功才推进 TTL**。
     * 本地还没有本人对局（新装 / 首登 / 同步未落库）⇒ no-op（没有自己的局就没有同玩可算）。
     */
    suspend fun ensureFullHistory(): PeerPullOutcome {
        val bound = binding ?: return PeerPullOutcome.NoOp
        val earliest = earliestPlayAt(bound.selfUid) ?: return PeerPullOutcome.NoOp
        val now = nowMs()
        val last = try {
            lastBackfillAt(bound.selfUid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (last != null && now - last < FULL_HISTORY_TTL_MS) return PeerPullOutcome.NoOp
        synchronized(fullLock) {
            if (!fullInFlight.add(bound.selfUid)) return PeerPullOutcome.NoOp
        }
        return try {
            val ok = pullOrFalse {
                pull(bound.selfUid, bound.poolUids, earliest, now / 1000L, FULL_HISTORY_PROFILE_LIMIT)
            }
            if (ok) {
                bestEffort { markBackfilled(bound.selfUid, now) }
                PeerPullOutcome.Success
            } else {
                PeerPullOutcome.Failed
            }
        } finally {
            synchronized(fullLock) { fullInFlight.remove(bound.selfUid) }
        }
    }

    /** 按天增量：只拉选中天（含分界小时）的公开对局；同一账号同一天并发触发时只跑一次。 */
    suspend fun ensureDay(day: LocalDate, boundaryHour: Int): PeerPullOutcome {
        val bound = binding ?: return PeerPullOutcome.NoOp
        val key = "${bound.selfUid}|$day|$boundaryHour"
        synchronized(dayLock) {
            if (!dayInFlight.add(key)) return PeerPullOutcome.NoOp
        }
        return try {
            val (from, to) = dayBoundsEpoch(day, boundaryHour)
            val ok = pullOrFalse {
                pull(bound.selfUid, bound.poolUids, from, to, DAY_PROFILE_LIMIT)
            }
            if (ok) PeerPullOutcome.Success else PeerPullOutcome.Failed
        } finally {
            synchronized(dayLock) { dayInFlight.remove(key) }
        }
    }

    /**
     * 玩家信息对话框打开时的**定向自愈**（2026-11-14 P0-4，用户批准「完善 peer 信息查询」）。
     *
     * 旧纪律「对话框零网络」修订于此：对话框组件本身仍是纯 UI（供数的 VM 发起，本类调度）；
     * 过去「最近战绩/榜分」只能等 24h 全史 TTL 或按天增量，本方法把收敛时机提前到「看谁就查谁」。
     *
     * 行为：
     * ① 战绩增量：水位 = 该 peer 本地 MAX(play_at)（升序拉新行，IGNORE 落库天然去重）；
     *    本地无他的行 ⇒ 首拉**最新 200 局**（降序）——对任意不活跃玩家都能给出真实最晚一局，
     *    负载恒有硬上界（[PEER_FRESH_ROW_LIMIT]）。
     * ② 榜分（[seasonKey] 非空才做）：当前赛季点查 `p_include_uid=<peer>`——服务端 include 分支
     *    显式 `visible = 1`（`.agent_work/ladder-v4-season-key-compat.sql`，客户端 v6 真机佐证）
     *    ⇒ 不泄露隐藏行；不在榜/已隐藏 ⇒ [PeerScoreOutcome.Fresh(null)] ⇒ 显示层隐藏分数行。
     *
     * 节流与失败语义：
     * - 🔴 间隔 = [PEER_FRESH_MIN_INTERVAL_MS]（= 上行合并窗口）：对方云端行的最快变化节奏就是它，
     *   间隔小于它必然空手；键 = **peer uid 全局**（数据跨账号共享，切号不绕闸）；
     * - 🔴 成功才推进节流钟；任一路失败不推进 ⇒ 下次打开对话框即重试；
     * - 单飞：同 peer 并发触发只跑一次。
     */
    suspend fun ensurePeerFresh(peerUid: String, seasonKey: String?): PeerFreshResult {
        val bound = binding ?: return noFresh("unbound")
        // 🔴 本机账号（池内含自己）整单 no-op：他们有真实行，公开占位行会污染归属；
        //    对话框对他们显示的就是本地真实数据，无需拉取。
        if (peerUid in bound.poolUids) return noFresh("pool-uid", peerUid)
        // 「永不」闸（备份关/通道不可用）⇒ 战绩与榜分一起停（既有裁决：关备份 = 零云端请求）。
        if (!cloudEnabled(bound.selfUid)) return noFresh("gate-off", peerUid)
        val now = nowMs()
        lastPeerFreshAt[peerUid]?.let { last ->
            if (now - last < PEER_FRESH_MIN_INTERVAL_MS) return noFresh("throttled", peerUid)
        }
        synchronized(freshLock) {
            if (!freshInFlight.add(peerUid)) return noFresh("in-flight", peerUid)
        }
        return try {
            val watermark = try {
                maxPlayAtSec(peerUid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ArcoLog.w(TAG, "peer watermark lookup failed: ${e.javaClass.simpleName}")
                null
            }
            val matchesOk = pullOrFalse {
                peerPull(bound.selfUid, peerUid, watermark, PEER_FRESH_ROW_LIMIT)
            }
            val score: PeerScoreOutcome = if (seasonKey == null) {
                PeerScoreOutcome.Skipped
            } else {
                try {
                    PeerScoreOutcome.Fresh(scorePull(bound.selfUid, peerUid, seasonKey))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PeerScoreOutcome.Failed
                }
            }
            if (matchesOk) lastPeerFreshAt[peerUid] = now
            PeerFreshResult(
                matches = if (matchesOk) PeerPullOutcome.Success else PeerPullOutcome.Failed,
                score = score,
            )
        } finally {
            synchronized(freshLock) { freshInFlight.remove(peerUid) }
        }
    }

    /** 节流内 / 未绑定 / 池内 / 闸关 / 单飞撞车的统一出口：什么都不做、不清既有显示状态。 */
    private fun noFresh(reason: String, peerUid: String? = null): PeerFreshResult {
        // 跳过原因留痕；uid 明文 = 2026-10-31 用户裁决（「UID 非隐私，日志明文便于对账」）
        ArcoLog.i(TAG, "peer fresh skipped: reason=$reason" + (peerUid?.let { " peer=$it" } ?: ""))
        return PeerFreshResult(PeerPullOutcome.NoOp, PeerScoreOutcome.Skipped)
    }

    /**
     * 拉取失败只降级为 false，**取消必须原样上抛**：`runCatching` 会连 CancellationException 一起吞掉，
     * 切号/退页时协程会被当成「正常失败」继续跑，破坏结构化并发。
     */
    private suspend fun pullOrFalse(block: suspend () -> Boolean): Boolean = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** TTL 记账是锦上添花：写失败不影响本轮结果，但取消同样要上抛。 */
    private suspend fun bestEffort(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // ignore
        }
    }

    companion object {
        /** 全史补拉按账号记账的最小间隔；失败不推进 ⇒ 下次进页面即重试。 */
        private const val FULL_HISTORY_TTL_MS = 24L * 60L * 60L * 1000L

        /** 全史一轮的资料补源上限：量大，放宽到 100（按天仍用 PeerRepository 默认 20）。 */
        private const val FULL_HISTORY_PROFILE_LIMIT = 100

        /** 按天一轮的资料补源上限（沿用 PeerRepository 默认值）。 */
        private const val DAY_PROFILE_LIMIT = 20

        /**
         * 对话框定向自愈的最小间隔（2026-11-14 P0-4）；失败不推进 ⇒ 下次打开对话框即重试。
         * 🔴 取值 = [MERGE_UPLOAD_WINDOW_MS]（对方上行 debounce）：对方云端行的最快变化节奏就是它，
         *    间隔小于它拉取必然空手（定义上的浪费）；大于它引入可感知滞后且省不了钱（请求免费）。
         */
        private const val PEER_FRESH_MIN_INTERVAL_MS = MERGE_UPLOAD_WINDOW_MS

        /** 首拉（无水位）的行数上限 = 一页 = 单请求；「最近 200 局」对不活跃玩家也必含最晚一局。 */
        private const val PEER_FRESH_ROW_LIMIT = CloudBaseGateway.PAGE_SIZE

        /** 进程级单例：账号会话（AppGate）与两个页面共用同一份绑定 / TTL / 单飞状态。 */
        val shared: PeerDataCoordinator by lazy { createPeerDataCoordinator() }
    }
}

private fun createPeerDataCoordinator(): PeerDataCoordinator {
    val repo = createPeerRepository()
    val local = LocalRepository()
    val settings = SettingsPreferences()
    // 榜分点查走 anon 读榜通道（fetchLadderRanking 无需票），与天梯页同一份网关协议。
    val gateway: CloudGateway = CloudBaseGateway(CloudBaseHttpImpl())
    return PeerDataCoordinator(
        pull = { selfUid, pool, from, to, limit ->
            repo.fetchAndStore(selfUid, pool, from, to, limit)
        },
        earliestPlayAt = { local.earliestPlayAt(it) },
        lastBackfillAt = { runCatching { settings.peerBackfillAtMs(it).first() }.getOrNull() },
        markBackfilled = { uid, at -> runCatching { settings.setPeerBackfillAtMs(uid, at) } },
        peerPull = { selfUid, peerUid, fromSec, limit ->
            repo.fetchPeerGames(selfUid, peerUid, fromSec, limit)
        },
        maxPlayAtSec = { peerUid ->
            local.observeMaxPlayAt(peerUid).first()
        },
        scorePull = { _, peerUid, seasonKey ->
            gateway.fetchLadderRanking(seasonKey, limit = 1, includeUid = peerUid)
                .firstOrNull { it.gameUid == peerUid }?.score
        },
        cloudEnabled = { selfUid ->
            runCatching { settings.cloudBackupEnabled(selfUid).first() }.getOrDefault(true) &&
                CloudAccess.Shared.probe(selfUid)
        },
    )
}
