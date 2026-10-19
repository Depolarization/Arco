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
import com.gimw.arco.platform.appContextOf
import kotlinx.coroutines.flow.first

// ------------------------------------------------------------------ Android 接线
// 🔴 W5b：本接线块由 :app 迁入 :shared/androidMain——它依赖的 SyncOrchestrator / CloudAccess /
//    CloudBaseGateway / ArcoDatabase / SettingsPreferences 都已在 shared，records 屏（jvmSharedMain）
//    也要能装配它。装配逻辑与迁移前逐行一致，仅 Context 来源改为 [appContextOf]（Any? 容错）。

private class RoomPeerStore(context: Context) : PeerStore {

    private val database = ArcoDatabase.getInstance(context)

    override suspend fun saveMatches(rows: List<MatchEntity>) {
        database.matchDao().insertAll(rows)
    }

    override suspend fun saveProfiles(rows: List<ProfileEntity>) {
        // 🔴 2026-10-19：必须走 upsertPeerProfiles（IGNORE 建行 + 刷新可变字段），不能用 insertIgnore。
        //    纯 insertIgnore 在行已存在时**什么都不改** ⇒ PeerRepository 补拉回来的新昵称/头像写不进去，
        //    天梯页（走 LocalRepository.insertPeerProfiles）能刷新、记录页却永远旧值。
        database.profileDao().upsertPeerProfiles(rows)
    }

    override suspend fun knownProfileUids(): Set<String> =
        database.profileDao().uidsWithData().toSet()
}

actual fun createPeerRepository(context: Any?): PeerRepository {
    val app = appContextOf(context)
    val settings = SettingsPreferences(app)
    val gateway: CloudGateway = CloudBaseGateway(CloudBaseHttpImpl())
    return PeerRepository(
        gateway,
        RoomPeerStore(app),
        // 判据 = 「云端备份」放行（spec §1.1 总闸，读路径含存量档位迁移）∧ 云通道可用（Edge Function 可达 ∧ 拿到 JWT）。
        // 🔴 [CloudAccess.probe] 自带缓存（正例到票面到期、负例 60s 冷却）⇒ 拉数据不会因为开关本身反复探测。
        cloudEnabled = { selfGameUid ->
            settings.cloudBackupEnabled(selfGameUid).first() &&
                CloudAccess.Shared.probe(selfGameUid)
        },
        // 复用同步链路的同一个网关实例（同一条 token 缓存、同一份节流预算），不另起一套鉴权。
        homeInfo = { uid -> SyncOrchestrator.get(app).fetchHomeInfo(uid) },
    )
}
