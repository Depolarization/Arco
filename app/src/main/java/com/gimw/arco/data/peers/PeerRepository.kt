package com.gimw.arco.data.peers

import android.content.Context
import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.PublicGameRow
import com.gimw.arco.data.gateway.CreatorHomeInfo
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import com.gimw.arco.domain.model.mapResult
import com.gimw.arco.domain.sync.CloudSyncInterval
import kotlinx.coroutines.flow.first

/** 每轮补源的家数上限：一页 peer 通常远少于此，超出留到下一轮（不做突发请求）。 */
private const val MAX_PEER_PROFILE_FETCHES = 20

/** peer 数据的落库出口；拆出来才能在没有 Android/Room 的环境里单测。 */
interface PeerStore {
    suspend fun saveMatches(rows: List<MatchEntity>)
    suspend fun saveProfiles(rows: List<ProfileEntity>)

    /** 本地已有资料的 uid 集合：补源只打「还没有资料」的那些，不重复要 home_info。 */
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
        val now = System.currentTimeMillis() / 1000L
        store.saveMatches(peers.map { publicRowToMatchEntity(it, now) })
        val fromView = peers.mapNotNull { publicRowToProfile(it, now) }
        store.saveProfiles(fromView)
        val filled = fetchMissingProfiles(peers.map { it.gameUid }, fromView, now)
        if (filled.isNotEmpty()) store.saveProfiles(filled)
    }

    private suspend fun fetchMissingProfiles(
        peerUids: List<String>,
        alreadyStored: List<ProfileEntity>,
        nowSec: Long,
    ): List<ProfileEntity> {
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
            homeInfoToProfile(uid, info, nowSec)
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
internal fun publicRowToProfile(r: PublicGameRow, nowSec: Long): ProfileEntity? {
    if (r.nickname == null && r.avatarType == null && r.avatarThumbKey == null) return null
    return ProfileEntity(
        gameUid = r.gameUid,
        nickname = r.nickname,
        avatarType = r.avatarType,
        avatarFullKey = null,
        avatarThumbKey = r.avatarThumbKey,
        fetchedAt = nowSec,
    )
}

/**
 * creator/home_info → peer 资料行：以**视图里的 uid 字符串**为主键（官方回显的 f1 不参与，
 * 免得回显缺失/不符时把资料挂到别的 uid 上）。🔴 full_key 一律不存——peer 用不到原图。
 *
 * 🔴 昵称为空（官方响应无 f4 的兜底分支）⇒ 返回 null 不建行：这种残行没有任何可展示的资料，
 *    却会进 [PeerStore.knownProfileUids] 把该 uid 判成「已补过」⇒ 之后永远不再问 home_info。
 */
internal fun homeInfoToProfile(uid: String, info: CreatorHomeInfo, nowSec: Long): ProfileEntity? {
    if (info.nickname == null) return null
    return ProfileEntity(
        gameUid = uid,
        nickname = info.nickname,
        avatarType = info.avatarType,
        avatarFullKey = null,
        avatarThumbKey = info.avatarThumbKey,
        fetchedAt = nowSec,
    )
}

// ------------------------------------------------------------------ Android 接线

private class RoomPeerStore(context: Context) : PeerStore {

    private val database = ArcoDatabase.getInstance(context)

    override suspend fun saveMatches(rows: List<MatchEntity>) {
        database.matchDao().insertAll(rows)
    }

    override suspend fun saveProfiles(rows: List<ProfileEntity>) {
        database.profileDao().insertIgnore(rows)
    }

    override suspend fun knownProfileUids(): Set<String> =
        database.profileDao().uidsWithData().toSet()
}

fun createPeerRepository(context: Context): PeerRepository {
    val app = context.applicationContext
    val settings = SettingsPreferences(app)
    val gateway: CloudGateway = CloudBaseGateway(CloudBaseHttpImpl())
    return PeerRepository(
        gateway,
        RoomPeerStore(app),
        // 判据 = 用户档位放行 ∧ 云通道可用（Edge Function 可达 ∧ 拿到 JWT）。
        // 🔴 [CloudAccess.probe] 自带缓存（正例到票面到期、负例 60s 冷却）⇒ 拉数据不会因为开关本身反复探测。
        cloudEnabled = { selfGameUid ->
            CloudSyncInterval.isEnabled(settings.cloudSyncIntervalDays.first()) &&
                CloudAccess.Shared.probe(selfGameUid)
        },
        // 复用同步链路的同一个网关实例（同一条 token 缓存、同一份节流预算），不另起一套鉴权。
        homeInfo = { uid -> SyncOrchestrator.get(app).fetchHomeInfo(uid) },
    )
}
