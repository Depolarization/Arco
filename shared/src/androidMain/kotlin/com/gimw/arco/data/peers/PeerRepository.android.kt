package com.gimw.arco.data.peers

import android.content.Context
import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.domain.sync.CloudSyncInterval
import kotlinx.coroutines.flow.first

// ------------------------------------------------------------------ Android 接线
// 🔴 W3c：PeerRepository 类 + 映射纯函数已迁 :shared(jvmSharedMain)；本接线块依赖 SyncOrchestrator
//    （org.json 解析链，暂留 :app）与 Context 建库/取设置，故随 SyncOrchestrator 一并留在 :app。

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
