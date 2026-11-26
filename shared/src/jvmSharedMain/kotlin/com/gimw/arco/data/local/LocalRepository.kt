package com.gimw.arco.data.local

import com.gimw.arco.data.local.dao.CoPlayStat
import com.gimw.arco.data.local.entity.LadderRankingCacheEntity
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.PlayProbeEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.local.entity.SyncLogEntity
import com.gimw.arco.data.local.entity.SyncStateEntity
import com.gimw.arco.data.local.entity.TierScoreEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** 库由平台侧注入（Android 走 androidMain 的 `LocalRepository(context)` 工厂；桌面端 W7 接线）。 */
class LocalRepository(private val database: ArcoDatabase) {

    suspend fun appendMatches(matches: List<MatchEntity>): List<Long> = withContext(Dispatchers.IO) {
        database.matchDao().insertAll(matches)
    }

    suspend fun countMatches(gameUid: String): Int = withContext(Dispatchers.IO) {
        database.matchDao().count(gameUid)
    }

    /** 本人行计数（`source <> 'peer'`）；云恢复「本机是否为空」判据专用（同玩占位行不算）。 */
    suspend fun countOwnMatches(gameUid: String): Int = withContext(Dispatchers.IO) {
        database.matchDao().countOwnMatches(gameUid)
    }

    /** 同玩统计（端外天梯玩家详情对话框；纯本地库 join，零服务器压力）。 */
    suspend fun coPlayStat(playerUid: String, selfUid: String): CoPlayStat? =
        database.matchDao().coPlayStat(playerUid, selfUid)

    /** 同玩统计的 Flow 版：peer 行异步落库后对话框自动刷新（见 [com.gimw.arco.data.local.dao.MatchDao.observeCoPlayStat]）。 */
    fun observeCoPlayStat(playerUid: String, selfUid: String): Flow<CoPlayStat> =
        database.matchDao().observeCoPlayStat(playerUid, selfUid)

    /** 「最近战绩」行数据源：本机可见的该玩家最新一局（epoch 秒）；无行 ⇒ null（展示层整行不渲染）。 */
    fun observeMaxPlayAt(playerUid: String): Flow<Long?> =
        database.matchDao().observeMaxPlayAt(playerUid)

    /** 该账号本地最早一局（epoch 秒）；无数据 ⇒ null。全史补拉下界。 */
    suspend fun earliestPlayAt(gameUid: String): Long? = withContext(Dispatchers.IO) {
        database.matchDao().earliestPlayAt(gameUid)
    }

    // Room 的 Flow 查询自带后台线程 + 主线程投递，无需 withContext（M3 首页窗口条）
    fun observeMatchesWindow(
        gameUid: String,
        fromSec: Long,
        toSec: Long,
    ): Flow<List<MatchEntity>> = database.matchDao().observeWindow(gameUid, fromSec, toSec)

    fun observeEarliest(gameUid: String): Flow<Long?> =
        database.matchDao().observeEarliest(gameUid)

    // 逐局记录页:所有人的局(自己 + peer),Room Flow 自带线程调度
    fun observeAllMatches(): Flow<List<MatchEntity>> =
        database.matchDao().observeAll()

    // 逐局记录页同玩资料(与 observeAllMatches 配套,必须同帧订阅):
    // profiles 表被 PeerRepository 异步补源写入 ⇒ 只有 Flow 才能让记录页在补源落库后自动刷新。
    fun observeAllProfiles(): Flow<List<ProfileEntity>> =
        database.profileDao().observeAll()

    // peer 数据一律 IGNORE：已有行（自己的完整战绩 / 自己的完整资料）绝不被动
    suspend fun appendPeerMatches(matches: List<MatchEntity>): List<Long> = withContext(Dispatchers.IO) {
        database.matchDao().insertAll(matches)
    }

    /**
     * peer 资料落库：**IGNORE 建行 + 刷新可变字段**（昵称/头像类型/缩略头像/抓取时刻）。
     *
     * 🔴 不能退回纯 `insertIgnore`：那正是「别人改了昵称头像、本机永远旧值」的病根。
     *    也不能退回 `upsert`(REPLACE)：会把本机自己的 `avatar_full_key` 抹掉（首页大图靠它）。
     */
    suspend fun insertPeerProfiles(profiles: List<ProfileEntity>) = withContext(Dispatchers.IO) {
        database.profileDao().upsertPeerProfiles(profiles)
    }

    /**
     * 补源判据（带参形态）：「有昵称**且**仍在 TTL 内」的 uid = 算「已经补过」的。
     * 只有新鲜的才算补过 ⇒ 过期的会重新进补拉目标（[com.gimw.arco.data.peers.PeerStore] 的无参版同义）。
     *
     * 🔴 2026-10-28：此前误接 `uidsWithDataBefore`（返回的是**过期**集合）⇒ 补源层会把
     *    「该刷新的人」当成新鲜而全部跳过，天梯过期资料永不重拉。现接 `uidsWithDataAfter`。
     */
    suspend fun freshProfileUids(staleBeforeMs: Long): List<String> = withContext(Dispatchers.IO) {
        database.profileDao().uidsWithDataAfter(staleBeforeMs)
    }

    /** 「该刷新的人」：没昵称 / 没抓取时刻 / 已过 TTL。天梯页 stale-while-revalidate 用。 */
    suspend fun staleProfileUids(staleBeforeMs: Long): List<String> = withContext(Dispatchers.IO) {
        database.profileDao().staleUids(staleBeforeMs)
    }

    suspend fun latestLevelStat(gameUid: String): LevelStatEntity? =
        withContext(Dispatchers.IO) {
            database.levelStatDao().latest(gameUid)
        }

    suspend fun upsertLevelStat(stat: LevelStatEntity) = withContext(Dispatchers.IO) {
        database.levelStatDao().insert(stat)
    }

    suspend fun upsertSeason(season: SeasonEntity) = withContext(Dispatchers.IO) {
        database.seasonDao().upsertSeason(season)
    }

    /** 删掉旧格式赛季键（含 `-`）；返回删除行数。见 [SeasonDao.deleteLegacyKeyed]。 */
    suspend fun deleteLegacySeasonKeys(): Int = withContext(Dispatchers.IO) {
        database.seasonDao().deleteLegacyKeyed()
    }

    /** 删掉旧格式赛季键的段位分；见 [TierScoreDao.deleteLegacyKeyed]。由下一轮 recomputeRanks 重建。 */
    suspend fun deleteLegacyTierScoreKeys(): Int = withContext(Dispatchers.IO) {
        database.tierScoreDao().deleteLegacyKeyed()
    }

    // Room Flow 自带后台查询 + 主线程投递，无需 withContext（M4 赛季预设 / 赛季管理页）
    fun observeSeasons(): Flow<List<SeasonEntity>> = database.seasonDao().observeAll()

    suspend fun listSeasons(): List<SeasonEntity> = withContext(Dispatchers.IO) {
        database.seasonDao().listAll()
    }

    // T11c：按赛季主键查（人工补录幂等 + 重算备用）。
    suspend fun getSeason(seasonKey: String): SeasonEntity? = withContext(Dispatchers.IO) {
        database.seasonDao().getByKey(seasonKey)
    }

    // T11c：段位重算输入——该账号的全部局。
    suspend fun listMatchesForGame(gameUid: String): List<MatchEntity> =
        withContext(Dispatchers.IO) {
            database.matchDao().listForGame(gameUid)
        }

    // F1 串号副本自愈：整账号清除，返回删除行数（幂等：已清过 ⇒ 0）。
    suspend fun deleteMatches(gameUid: String): Int =
        withContext(Dispatchers.IO) {
            database.matchDao().deleteForGame(gameUid)
        }

    // F1 混合集精确剪枝：按 playAt 删指定行（孪生判据见 ReplicaMatchRepairPolicy.isTwin）。
    // playAts 可能上千（全量串号），SQL IN 有长度上限 ⇒ 500 一批，与 markMatchesCloudSynced 同规。
    suspend fun deleteMatchesByPlayAts(gameUid: String, playAts: Set<Long>): Int =
        withContext(Dispatchers.IO) {
            playAts.chunked(500).sumOf { database.matchDao().deleteByPlayAts(gameUid, it) }
        }

    // R11：「永不」档同玩者残留清洗（幂等：已清过 ⇒ 0）。selfUids = 本机账号池 uid。
    suspend fun deletePeerMatches(selfUids: List<String>): Int =
        withContext(Dispatchers.IO) {
            database.matchDao().deletePeerRows(selfUids)
        }

    /** 账号池迁移：本机本人行（`source <> 'peer'`）的 uid。见 [com.gimw.arco.data.local.dao.MatchDao.ownLikeUids]。 */
    suspend fun distinctOwnLikeUids(): List<String> = withContext(Dispatchers.IO) {
        database.matchDao().ownLikeUids()
    }

    /** 「永不」档清洗：删账号池之外的资料行（池内账号含已登出，其资料是私人数据，永不清洗）。 */
    suspend fun deletePeerProfiles(keepUids: List<String>): Int = withContext(Dispatchers.IO) {
        if (keepUids.isEmpty()) 0
        else database.profileDao().deleteOutside(keepUids)
    }

    /**
     * 本人行落库前，清掉同键的 peer 占位行（`source='peer'`）。
     * 只影响 `(gameUid, playAt)` 精确匹配的占位行，不碰任何 official/cloud 行。
     */
    suspend fun deletePeerPlaceholders(gameUid: String, playAts: List<Long>): Int =
        withContext(Dispatchers.IO) {
            if (playAts.isEmpty()) 0
            else database.matchDao().deletePeerPlaceholders(gameUid, playAts)
        }

    // T11c：tier_scores 派生分读写。
    suspend fun upsertTierScores(rows: List<TierScoreEntity>) = withContext(Dispatchers.IO) {
        database.tierScoreDao().upsert(rows)
    }

    fun observeTierScores(gameUid: String): Flow<List<TierScoreEntity>> =
        database.tierScoreDao().observeForGame(gameUid)

    suspend fun listTierScores(gameUid: String): List<TierScoreEntity> = withContext(Dispatchers.IO) {
        database.tierScoreDao().listForGame(gameUid)
    }

    /** 全局覆盖为最近一次成功拉榜；空列表也会清掉全部旧快照。 */
    suspend fun replaceLadderRankingCache(rows: List<LadderRankingCacheEntity>) =
        withContext(Dispatchers.IO) {
            database.ladderRankingCacheDao().replaceSnapshot(rows)
        }

    /** 逐局记录玩家信息只读最近一次拉榜的本地快照，不走服务端兜底。 */
    suspend fun cachedLadderScore(gameUid: String): Long? = withContext(Dispatchers.IO) {
        database.ladderRankingCacheDao().scoreOf(gameUid)
    }

    // 段位页只读本地 Flow：该账号的全部局（最长连胜）。
    fun observeMatchesForGame(gameUid: String): Flow<List<MatchEntity>> =
        database.matchDao().observeForGame(gameUid)

    // 段位页英雄区「距赛季结束」：最新一行 level_stats 的 seasonLeftSeconds（缺失 → null）。
    fun observeLatestLevelStat(gameUid: String): Flow<LevelStatEntity?> =
        database.levelStatDao().observeLatest(gameUid)
            .map { rows -> rows.firstOrNull() }

    // 首页个人信息卡：昵称/头像只读本地 profiles（同步链从 creator/home_info 落库），本页不打网络。
    fun observeProfile(gameUid: String): Flow<ProfileEntity?> =
        database.profileDao().observeOne(gameUid)
            .map { rows -> rows.firstOrNull() }

    suspend fun getTierScore(gameUid: String, seasonKey: String): TierScoreEntity? =
        withContext(Dispatchers.IO) {
            database.tierScoreDao().get(gameUid, seasonKey)
        }

    // 数据文档 §10.5.2 补丁 3（修法 a）：本地赛季表是否覆盖给定自然日。
    suspend fun seasonCoversToday(dayStartSec: Long, dayEndSec: Long): Boolean =
        withContext(Dispatchers.IO) {
            database.seasonDao().countCoveringDay(dayStartSec, dayEndSec) > 0
        }

    // 探测快照按账号读写（数据文档 §10.5.2 补丁 1）。
    suspend fun getPlayProbe(gameUid: String): PlayProbeEntity? =
        withContext(Dispatchers.IO) {
            database.playProbeDao().get(gameUid)
        }

    suspend fun upsertPlayProbe(row: PlayProbeEntity) = withContext(Dispatchers.IO) {
        database.playProbeDao().upsert(row)
    }

    suspend fun upsertProfile(profile: ProfileEntity) = withContext(Dispatchers.IO) {
        database.profileDao().upsert(profile)
    }

    suspend fun getProfile(gameUid: String): ProfileEntity? = withContext(Dispatchers.IO) {
        database.profileDao().get(gameUid)
    }

    suspend fun listProfiles(): List<ProfileEntity> = withContext(Dispatchers.IO) {
        database.profileDao().getAll()
    }

    suspend fun upsertSyncState(state: SyncStateEntity) = withContext(Dispatchers.IO) {
        database.syncStateDao().upsert(state)
    }

    suspend fun getSyncState(gameUid: String): SyncStateEntity? =
        withContext(Dispatchers.IO) {
            database.syncStateDao().get(gameUid)
        }

    suspend fun appendSyncLog(log: SyncLogEntity) = withContext(Dispatchers.IO) {
        database.syncLogDao().insert(log)
        database.syncLogDao().trim(500)
    }

    suspend fun markMatchesCloudSynced(gameUid: String, playAts: List<Long>) =
        withContext(Dispatchers.IO) {
            database.matchDao().markCloudSynced(gameUid, playAts)
        }

    suspend fun pendingCloudMatches(gameUid: String): List<MatchEntity> =
        withContext(Dispatchers.IO) {
            database.matchDao().pendingCloud(gameUid)
        }

    /** 该账号本机可见的最新对局时刻(epoch 秒，含同玩占位行);无数据 ⇒ null。 */
    suspend fun maxPlayAt(gameUid: String): Long? =
        withContext(Dispatchers.IO) {
            database.matchDao().maxPlayAt(gameUid)
        }

    /** 本人行最新对局时刻（`source <> 'peer'`）；云下行全量/增量水位判据专用（D-3）。 */
    suspend fun maxOwnPlayAt(gameUid: String): Long? =
        withContext(Dispatchers.IO) {
            database.matchDao().maxOwnPlayAt(gameUid)
        }

    companion object {
        /**
         * peer 资料缓存 TTL（**毫秒**）= 7 天：超过即视为过期，重新查 `creator/home_info`。
         *
         * 🔴 口径统一：`profiles.fetchedAt` 一律存**毫秒**（2026-10-19 统一；此前 PeerRepository 写秒、
         *    SyncOrchestrator/LadderViewModel 写毫秒 ⇒ 混用会让任何 TTL 比较失真一千倍）。
         * 🔴 本常量与 `ProfileDao.uidsWithData()` 的 SQL 字面量 `86400000` **必须恒等**
         *    （Room `@Query` 只吃编译期常量字符串，插不进来），由 `ProfileDaoTtlTest` 断言兜底。
         */
        const val PROFILE_METADATA_TTL_MS: Long = 24L * 3600 * 1000
    }
}

/**
 * 🔴 W5b：`Any?` 容错工厂（原 androidMain `LocalRepository(context: Context)` 提升为 expect，
 * 语义同 [com.gimw.arco.data.window.WindowPreferences]）：androidMain actual 传 Context 就用它、
 * 传平台无关句柄则回退已装 application Context；desktopMain actual 用桌面端 ArcoDatabase 单例。
 */
expect fun LocalRepository(context: Any? = null): LocalRepository
