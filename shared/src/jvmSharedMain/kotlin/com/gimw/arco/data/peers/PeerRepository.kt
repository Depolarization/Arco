package com.gimw.arco.data.peers

import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.PublicGameRow
import com.gimw.arco.data.cloud.PublicGamesResult
import com.gimw.arco.data.gateway.CreatorHomeInfo
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import com.gimw.arco.domain.model.mapResult
import com.gimw.arco.platform.ArcoLog

/** 每轮补源的家数上限：一页 peer 通常远少于此，超出留到下一轮（不做突发请求）。 */
private const val MAX_PEER_PROFILE_FETCHES = 20

/** 🔴 日志只打条数、绝不打 uid（仓库硬纪律：公开行的 uid 属于他人隐私标识）。 */
private const val TAG = "PeerRepository"

/** peer 数据的落库出口；拆出来才能在没有 Android/Room 的环境里单测。 */
interface PeerStore {
    suspend fun saveMatches(rows: List<MatchEntity>)
    suspend fun saveProfiles(rows: List<ProfileEntity>)

    /**
     * 本地**新鲜**资料的 uid 集合：补源只打「没有资料或资料已过 TTL」的那些。
     *
     * 🔴 2026-10-19 起语义收紧为「**只有新鲜的才算补过**」（TTL = `LocalRepository.PROFILE_METADATA_TTL_MS`，7 天）。
     *    旧语义是「所有已存 uid」⇒ 补过一次就永远不再问 home_info ⇒ 别人改了昵称/头像本机永远旧值。
     * 🔴 实现侧（RoomPeerStore）走 `ProfileDao.uidsWithData()`，阈值在 SQL 里算 ⇒ 本接口保持无参。
     */
    suspend fun knownProfileUids(): Set<String>
}

/**
 * 公开对局拉取（T9 P4）：拉云端视图 → 映射本地实体 → IGNORE 落库。
 *
 * 失败静默——同玩好友只是锦上添花，拉不到就只显自己的局，调用方不关心错误、也不记 sync_log。
 *
 * 云视图 `arco_public_games` 已瘦身为 (play_at, game_uid, result)，不再随带昵称/头像 ⇒
 * 本地缺资料的 peer uid 逐个补拉 creator/home_info（与同步链路同一个网关实例、同一个 home_info 协议）。
 * 🔴 best-effort：单个失败静默跳过、不重试、不阻塞主流程；每轮最多 [profileFetchLimit] 个，
 *    超出的下一轮进这一页时仍缺，会接着补。
 *
 * 🔴 [poolUids] 是**账号池**（本机曾登录过的 uid，含已登出），不是「同玩排除表」：
 *    这里排除它们只为**不给本机账号伪造占位行**（私人数据归属），与同玩判定无关——
 *    同玩者展示在读路径按 play_at 同秒判，池内账号的同秒真实行照常算同玩者。
 */
class PeerRepository(
    private val gateway: CloudGateway,
    private val store: PeerStore,
    private val cloudEnabled: suspend (selfGameUid: String) -> Boolean = { true },
    private val homeInfo: suspend (gameUid: Long) -> CreatorHomeInfo? = { null },
) {
    /**
     * 资料补源统一走 [ProfileResolver]（2026-10-28）：这里只把 [PeerStore] 适配成 [ProfileCache]。
     * 🔴 参数保持旧语义（单批 + 串行），P1 只搬家不改并发/上限。
     */
    private val profileResolver = ProfileResolver(
        cache = object : ProfileCache {
            override suspend fun freshUids(staleBeforeMs: Long): Set<String> = store.knownProfileUids()
            override suspend fun saveProfiles(rows: List<ProfileEntity>) = store.saveProfiles(rows)
        },
        homeInfo = homeInfo,
    )

    /** @return true = 本轮云视图拉取成功（用于写补拉 TTL）；false = 被闸/失败，调用方自行决定是否重试。 */
    suspend fun fetchAndStore(
        selfGameUid: String,
        poolUids: Set<String>,
        fromSec: Long,
        toSec: Long,
        profileFetchLimit: Int = MAX_PEER_PROFILE_FETCHES,
    ): Boolean {
        // 「永不」= 彻底禁用云端（用户裁决）：同玩公开对局也是云端请求，必须一起被闸掉。
        if (!cloudEnabled(selfGameUid)) return false
        val result = gateway.fetchPublicGames(selfGameUid, fromSec, toSec)
        if (!result.ok) return false
        return storePublicRows(result, excludedUids = poolUids, profileFetchLimit)
    }

    /**
     * 定向拉取**单个** peer 的公开对局并落库（2026-11-14 P0-4，玩家信息对话框自愈）。
     *
     * 与 [fetchAndStore]（全窗口、全用户、含池内排除）的差异：
     * - 只拉 `game_uid = [peerUid]` 的行——「打开对话框看谁就查谁」，成本 ≈ 0；
     * - [fromSec] = 该 peer 本地 MAX(play_at) 水位 ⇒ 增量；null ⇒ 首拉最新 [limit] 局（降序，见
     *   `CloudGateway.fetchPeerGames` KDoc）；
     * - 🔴 池内排除**不在本方法**：调用方（[PeerDataCoordinator.ensurePeerFresh]）在入口已把
     *   本机账号整个 no-op 掉（他们的真实行不容占位行污染），这里不再二次过滤；
     * - 🔴 主键去重天然安全：水位增量可能重发水位当秒的行，落库 IGNORE 语义吃掉重复。
     *
     * @return true = 拉取成功（推进节流钟）；false = 被闸/失败，下次打开对话框重试。
     */
    suspend fun fetchPeerGames(
        selfGameUid: String,
        peerUid: String,
        fromSec: Long?,
        limit: Int,
    ): Boolean {
        if (!cloudEnabled(selfGameUid)) return false
        val result = gateway.fetchPeerGames(selfGameUid, peerUid, fromSec, limit)
        if (!result.ok) return false
        return storePublicRows(result, excludedUids = emptySet(), profileFetchLimit = MAX_PEER_PROFILE_FETCHES)
    }

    /**
     * 公开行落库的共用尾部：合理性闸 → 排除池内 → 落 matches 占位行 → 落资料 → 补源。
     * [fetchAndStore] 与 [fetchPeerGames] 共用（口径必须逐字一致，含 T25 的 syncedAt 单位语义）。
     */
    private suspend fun storePublicRows(
        result: PublicGamesResult,
        excludedUids: Set<String>,
        profileFetchLimit: Int,
    ): Boolean {
        // 单位口径与 syncedAt 纪律见 [fetchAndStore] 内注释：需要「该玩家最新数据时刻」一律用 playAt。
        // 🔴 单位**并不**全库统一（2026-10-29 静态审查更正，旧注释此处写的「秒，全库同口径」是错的）。
        //    `matches.syncedAt` 现有三个写入方、两种口径：
        //      · SyncOrchestrator 本人行 = startedMs（**毫秒**）
        //      · CloudDataMapper.matches 云恢复行 = nowMs（**毫秒**，rawKv="[]"）
        //      · 本行 peer 占位行 = nowSec（**秒**）
        //    🔴 已有消费者：ReplicaMatchRepairPolicy.isReplicaCopy 用 `minOf { syncedAt }` 判写入先后
        //       （SyncOrchestrator.repairReplicaMatches 喂 listMatchesForGame 的全集）。毫秒行 vs 秒行
        //       同框时 `self.min(ms) > other.min(sec)` **恒成立** ⇒ 「副本写入更晚」这道兜底判据失效，
        //       只剩逐行孪生一条腿支撑（真误删仍需 self 每行都孪生，但兜底没了就可能整账号删除）；
        //       且 300 行 / 31 天窗口下删掉的数据拉不回来。可达路径：某 uid 先以 peer 身份落了秒口径占位行、
        //       之后才进账号池（或 bind 时池不完整）⇒ 同一 gameUid 混出两种单位。
        //    本轮只做注释留痕，**行为修复属独立任务**（待办清单 T 项：统一口径 + 历史数据迁移）。
        //    🔴 在此期间：需要「该玩家最新数据时刻」一律用 `playAt`（epoch 秒，全库唯一可信时间轴，
        //       玩家信息对话框「最近战绩」就是这么取的），**不要**拿 `syncedAt` 跨本人/peer 直接比较或换算。
        val nowSec = System.currentTimeMillis() / 1000L
        val nowMs = System.currentTimeMillis()
        // 🔴 落库前的最后一道合理性闸（服务端 game_uid 绑定未全覆盖期间客户端自保）：
        //    恶意行可带未来 play_at / 畸形 uid，而「最近战绩」取该 uid 的 MAX(playAt)，
        //    一条未来行就能把它永久顶到「刚刚」。丢弃条数留痕，**不打 uid**。
        val plausible = result.rows.filter { isPlausiblePublicRow(it, nowSec) }
        val dropped = result.rows.size - plausible.size
        if (dropped > 0) ArcoLog.w(TAG, "公开行丢弃 $dropped 条（uid/时间不合理）")
        // 池内账号的行不落 peer 占位行（本机自己的战绩/资料另有真实行，占位行会污染分组）。
        // [fetchPeerGames]（定向单 uid）传 emptySet：池内排除已由协调器入口整单 no-op。
        val peers = plausible.filter { it.gameUid !in excludedUids }
        store.saveMatches(peers.map { publicRowToMatchEntity(it, nowSec) })
        val fromView = peers.mapNotNull { publicRowToProfile(it, nowMs) }
        store.saveProfiles(fromView)
        // 补源落库由 resolver 按批完成，这里不再二次写 store。
        fetchMissingProfiles(peers.map { it.gameUid }, fromView, profileFetchLimit)
        return true
    }

    private suspend fun fetchMissingProfiles(
        peerUids: List<String>,
        alreadyStored: List<ProfileEntity>,
        limit: Int,
    ): List<ProfileEntity> = profileResolver.resolve(
        uids = peerUids,
        limit = limit,
        batchSize = Int.MAX_VALUE,
        concurrency = 1,
        skip = alreadyStored.map { it.gameUid }.toSet(),
    )
}

// ------------------------------------------------------------------ 行 → 实体（纯函数，供单测）

/** 公开行落库前的合理性闸：gameUid 形状走全局唯一口径；play_at 必须是正数且不晚于 now+1h。 */
internal fun isPlausiblePublicRow(r: PublicGameRow, nowSec: Long): Boolean =
    r.gameUid.matches(ArcoConstants.GAME_UID_PATTERN) &&
        r.playAt > 0 && r.playAt <= nowSec + 3600

/** 公开视图不带 K/D/A，也不带 raw_kv；rawKv 列 NOT NULL ⇒ 空串，且 cloudSynced=true（本就来自云）。 */
internal fun publicRowToMatchEntity(r: PublicGameRow, nowSec: Long) = MatchEntity(
    gameUid = r.gameUid,
    playAt = r.playAt,
    kill = null,
    death = null,
    assist = null,
    // 🔴 2026-10-14 云侧精简（R10）：视图列 result(text) → result_raw(int)，
    //    展示文本经 LevelFieldMapping 在客户端还原（0=FINISHED/1/2/3 同官方 f2 兼容）。
    result = r.resultRaw?.let { raw ->
        LEVEL_FIELD_MAPPINGS[ArcoConstants.LEVEL_ID]?.let { mapping -> mapResult(raw, mapping) }
    },
    resultRaw = r.resultRaw,
    rawKv = "",
    schemaVersion = ArcoConstants.MAPPING_SCHEMA_VERSION,
    syncedAt = nowSec,
    cloudSynced = true,
)

/** 三样全空 ⇒ 这行没有任何可展示的资料，不建 profile 行。 */
internal fun publicRowToProfile(r: PublicGameRow, nowMs: Long): ProfileEntity? {
    if (r.nickname == null && r.avatarType == null && r.avatarThumbKey == null) return null
    return ProfileEntity(
        gameUid = r.gameUid,
        nickname = r.nickname,
        avatarType = r.avatarType,
        avatarFullKey = null,
        avatarThumbKey = r.avatarThumbKey,
        // 🔴 毫秒：与 SyncOrchestrator / LadderViewModel 写 fetchedAt 的口径统一（TTL 比较用）。
        fetchedAt = nowMs,
    )
}

/**
 * creator/home_info → peer 资料行：以**视图里的 uid 字符串**为主键（官方回显的 f1 不参与，
 * 免得回显缺失/不符时把资料挂到别的 uid 上）。🔴 full_key 一律不存——peer 用不到原图。
 *
 * 🔴 昵称为空（官方响应无 f4 的兜底分支 / 全空白串）⇒ 返回 null 不建行：这种残行没有任何可展示的资料，
 *    却会进 [PeerStore.knownProfileUids] 把该 uid 判成「已补过」⇒ 之后不再问 home_info
 *    （2026-10-19 起该判据还带 TTL 兜底：残行 `fetchedAt` 为空 ⇒ 永远算过期 ⇒ 仍会被重问）。
 */
internal fun homeInfoToProfile(uid: String, info: CreatorHomeInfo, nowMs: Long): ProfileEntity? {
    val nickname = info.nickname?.takeIf { it.isNotBlank() } ?: return null
    return ProfileEntity(
        gameUid = uid,
        nickname = nickname,
        avatarType = info.avatarType,
        avatarFullKey = null,
        avatarThumbKey = info.avatarThumbKey,
        fetchedAt = nowMs,
    )
}

/**
 * 🔴 W5b：同玩拉取的组件装配工厂，从 `:app` 提升为 expect（共享 records 屏 ViewModel 要在 desktop 侧可见）：
 *  • androidMain actual = 原 `:app` 接线逐行照搬（Room 落库 + 云通道判据 + 复用同步链路的 home_info）；
 *  • desktopMain actual = 占位（桌面同玩链路 W7 实装），只求可编译。
 */
expect fun createPeerRepository(context: Any? = null): PeerRepository
