// 玩家资料补源的**唯一**实现（2026-10-28 设计报告 §3.1/§3.3）：缺资料或已过 TTL 的 uid → creator/home_info。
// 🔴 此前有两份实现、两套并发/上限/回写策略（PeerRepository 串行 limit 20/100；LadderViewModel 批 25 并发 8），
//    行为已经漂移。本类只搬家不改语义：调用方各自传参（limit / batchSize / concurrency / onBatch）。
// 🔴 目标集合判据 = LocalRepository.freshProfileUids（「有昵称且仍在 TTL 内」）：
//    过期的人会重新进补拉目标（用户 2026-10-19 反馈「别人换了头像/昵称，本机永远旧值」）。
package com.gimw.arco.data.peers

import com.gimw.arco.data.gateway.CreatorHomeInfo
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.ProfileEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 资料补源的两端出口（生产 = [LocalRepository]；[PeerRepository] 单测用 [PeerStore] 适配）。 */
interface ProfileCache {
    /** 仍在 TTL 内、可直接复用的 uid（判据同 [LocalRepository.freshProfileUids]）。 */
    suspend fun freshUids(staleBeforeMs: Long): Set<String>

    /** 落库：IGNORE 建行 + 刷新可变字段（昵称/头像类型/缩略图/抓取时刻）。 */
    suspend fun saveProfiles(rows: List<ProfileEntity>)
}

/** 生产实现：profiles 表 + 24h TTL（[LocalRepository.PROFILE_METADATA_TTL_MS]）。 */
class LocalProfileCache(private val local: LocalRepository) : ProfileCache {
    override suspend fun freshUids(staleBeforeMs: Long): Set<String> =
        local.freshProfileUids(staleBeforeMs).toSet()

    override suspend fun saveProfiles(rows: List<ProfileEntity>) = local.insertPeerProfiles(rows)
}

/**
 * 缺资料 / 过期集合 → `creator/home_info` 补源。
 *
 * @param nowMs 抓取时刻（写 `profiles.fetchedAt`，毫秒口径）与 TTL 比较的时间源；测试可注入。
 */
class ProfileResolver(
    private val cache: ProfileCache,
    private val homeInfo: suspend (gameUid: Long) -> CreatorHomeInfo?,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {

    /**
     * 只补「缺资料或已过 TTL」的 uid；**分批 + 批内有限并发**；每批落库后回调 [onBatch]。
     *
     * @param uids 候选集合（内部会 distinct，已新鲜的自动剔除）。
     * @param limit 本轮最多补几个（超出留到下一轮）；默认不限（天梯页口径）。
     * @param batchSize 每批人数：每批结束才落库 + 回调一次（天梯 25；PeerRepository 传 Int.MAX_VALUE = 单批）。
     * @param concurrency 批内并发度（天梯 8；PeerRepository 传 1 = 保持旧串行语义）。
     * @param skip 额外视为「已知」的 uid（如本轮刚由云视图建出来的行）。
     * @return 本轮补到的资料行（已落库）。
     */
    suspend fun resolve(
        uids: Collection<String>,
        limit: Int = Int.MAX_VALUE,
        batchSize: Int = DEFAULT_BATCH_SIZE,
        concurrency: Int = DEFAULT_CONCURRENCY,
        skip: Set<String> = emptySet(),
        onBatch: suspend (List<ProfileEntity>) -> Unit = {},
    ): List<ProfileEntity> {
        if (uids.isEmpty()) return emptyList()
        val staleBeforeMs = nowMs() - LocalRepository.PROFILE_METADATA_TTL_MS
        val fresh = try {
            cache.freshUids(staleBeforeMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 读不到「已补过」名单只会多问几个人的 home_info，不能因此整轮失败。
            emptySet()
        }
        val targets = uids.distinct()
            .filterNot { it in fresh || it in skip }
            .take(limit.coerceAtLeast(0))
        if (targets.isEmpty()) return emptyList()

        val learned = ArrayList<ProfileEntity>(targets.size)
        for (batch in targets.chunked(batchSize.coerceAtLeast(1))) {
            val fetched = ArrayList<ProfileEntity>(batch.size)
            for (group in batch.chunked(concurrency.coerceAtLeast(1))) {
                val results = coroutineScope {
                    group.map { uid -> async { uid to fetch(uid) } }.awaitAll()
                }
                for ((uid, info) in results) {
                    if (info == null) continue
                    homeInfoToProfile(uid, info, nowMs())?.let(fetched::add)
                }
            }
            if (fetched.isEmpty()) continue
            cache.saveProfiles(fetched)
            learned += fetched
            onBatch(fetched)
        }
        return learned
    }

    /** 单个 uid 失败（含非数字 uid）静默跳过：补名字是锦上添花，绝不中断整轮。 */
    private suspend fun fetch(uid: String): CreatorHomeInfo? {
        val numericUid = uid.toLongOrNull() ?: return null
        return try {
            homeInfo(numericUid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /** 天梯页口径：一批 25 人，一页 26 人 ≈ 3 批。 */
        const val DEFAULT_BATCH_SIZE = 25

        /** 批内并发度：`creator/home_info` 走官方网关，过快会被节流；4–8 足够快又安全。 */
        const val DEFAULT_CONCURRENCY = 4
    }
}
