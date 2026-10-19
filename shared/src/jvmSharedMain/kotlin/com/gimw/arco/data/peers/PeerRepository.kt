package com.gimw.arco.data.peers

import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.PublicGameRow
import com.gimw.arco.data.gateway.CreatorHomeInfo
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import com.gimw.arco.domain.model.mapResult

/** 每轮补源的家数上限：一页 peer 通常远少于此，超出留到下一轮（不做突发请求）。 */
private const val MAX_PEER_PROFILE_FETCHES = 20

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
 * 🔴 best-effort：单个失败静默跳过、不重试、不阻塞主流程；每轮最多 [MAX_PEER_PROFILE_FETCHES] 个，
 *    超出的下一轮进这一页时仍缺，会接着补。
 */
class PeerRepository(
    private val gateway: CloudGateway,
    private val store: PeerStore,
    private val cloudEnabled: suspend (selfGameUid: String) -> Boolean = { true },
    private val homeInfo: suspend (gameUid: Long) -> CreatorHomeInfo? = { null },
) {
    suspend fun fetchAndStore(selfGameUid: String, selfUids: Set<String>, fromSec: Long, toSec: Long) {
        // 「永不」= 彻底禁用云端（用户裁决）：同玩公开对局也是云端请求，必须一起被闸掉。
        if (!cloudEnabled(selfGameUid)) return
        val result = gateway.fetchPublicGames(selfGameUid, fromSec, toSec)
        if (!result.ok) return
        // 🔴 R11：排除本机全部凭据账号（不止当前账号）——本机其他账号的同秒行不是「同玩」。
        val peers = result.rows.filter { it.gameUid !in selfUids }
        // 🔴 单位分家（2026-10-19）：match 表 `syncedAt` 口径是**秒**（全库同口径，别一起改）；
        //    profiles `fetchedAt` 口径是**毫秒**（TTL 比较要用毫秒，此前这里写秒 ⇒ 混用）。
        val nowSec = System.currentTimeMillis() / 1000L
        val nowMs = System.currentTimeMillis()
        store.saveMatches(peers.map { publicRowToMatchEntity(it, nowSec) })
        val fromView = peers.mapNotNull { publicRowToProfile(it, nowMs) }
        store.saveProfiles(fromView)
        val filled = fetchMissingProfiles(peers.map { it.gameUid }, fromView, nowMs)
        if (filled.isNotEmpty()) store.saveProfiles(filled)
    }

    private suspend fun fetchMissingProfiles(
        peerUids: List<String>,
        alreadyStored: List<ProfileEntity>,
        nowMs: Long,
    ): List<ProfileEntity> {
        // 🔴 known = 「新鲜且有昵称」的 uid + 本轮视图刚建出来的行 ⇒ 已过 TTL 的人**不在** known 里，
        //    会重新问 home_info；问回来的资料由 store 侧覆盖可变字段（avatarFullKey 不动）。
        val known = store.knownProfileUids() + alreadyStored.map { it.gameUid }
        val targets = peerUids.distinct().filterNot { it in known }.take(MAX_PEER_PROFILE_FETCHES)
        return targets.mapNotNull { uid ->
            val numericUid = uid.toLongOrNull() ?: return@mapNotNull null
            val info = try {
                homeInfo(numericUid)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return@mapNotNull null
            homeInfoToProfile(uid, info, nowMs)
        }
    }
}

// ------------------------------------------------------------------ 行 → 实体（纯函数，供单测）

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
 * 🔴 昵称为空（官方响应无 f4 的兜底分支）⇒ 返回 null 不建行：这种残行没有任何可展示的资料，
 *    却会进 [PeerStore.knownProfileUids] 把该 uid 判成「已补过」⇒ 之后不再问 home_info
 *    （2026-10-19 起该判据还带 TTL 兜底：残行 `fetchedAt` 为空 ⇒ 永远算过期 ⇒ 仍会被重问）。
 */
internal fun homeInfoToProfile(uid: String, info: CreatorHomeInfo, nowMs: Long): ProfileEntity? {
    if (info.nickname == null) return null
    return ProfileEntity(
        gameUid = uid,
        nickname = info.nickname,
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
