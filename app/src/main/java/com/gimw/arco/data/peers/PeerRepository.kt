package com.gimw.arco.data.peers

import android.content.Context
import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.PublicGameRow
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.sync.CloudSyncInterval
import kotlinx.coroutines.flow.first

/** peer 数据的落库出口；拆出来才能在没有 Android/Room 的环境里单测。 */
interface PeerStore {
    suspend fun saveMatches(rows: List<MatchEntity>)
    suspend fun saveProfiles(rows: List<ProfileEntity>)
}

/**
 * 公开对局拉取（T9 P4）：拉云端视图 → 映射本地实体 → IGNORE 落库。
 *
 * 失败静默——同玩好友只是锦上添花，拉不到就只显自己的局，调用方不关心错误、也不记 sync_log。
 */
class PeerRepository(
    private val gateway: CloudGateway,
    private val store: PeerStore,
    private val cloudEnabled: suspend (selfGameUid: String) -> Boolean = { true },
) {
    suspend fun fetchAndStore(selfGameUid: String, fromSec: Long, toSec: Long) {
        // 「永不」= 彻底禁用云端（用户裁决）：同玩公开对局也是云端请求，必须一起被闸掉。
        if (!cloudEnabled(selfGameUid)) return
        val result = gateway.fetchPublicGames(selfGameUid, fromSec, toSec)
        if (!result.ok) return
        val peers = result.rows.filter { it.gameUid != selfGameUid }
        val now = System.currentTimeMillis() / 1000L
        store.saveMatches(peers.map { publicRowToMatchEntity(it, now) })
        store.saveProfiles(peers.mapNotNull { publicRowToProfile(it, now) })
    }
}

// ------------------------------------------------------------------ 行 → 实体（纯函数，供单测）

/** 公开视图不带 K/D/A，也不带 raw_kv；rawKv 列 NOT NULL ⇒ 空串，且 cloudSynced=true（本就来自云）。 */
internal fun publicRowToMatchEntity(r: PublicGameRow, nowSec: Long) = MatchEntity(
    gameUid = r.gameUid,
    levelId = ArcoConstants.LEVEL_ID,
    playAt = r.playAt,
    kill = null,
    death = null,
    assist = null,
    result = r.result,
    resultRaw = null,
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

// ------------------------------------------------------------------ Android 接线

private class RoomPeerStore(context: Context) : PeerStore {

    private val database = ArcoDatabase.getInstance(context)

    override suspend fun saveMatches(rows: List<MatchEntity>) {
        database.matchDao().insertAll(rows)
    }

    override suspend fun saveProfiles(rows: List<ProfileEntity>) {
        database.profileDao().insertIgnore(rows)
    }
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
    )
}
