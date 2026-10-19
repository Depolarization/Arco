// W7a：桌面端同玩装配 actual，逐项对齐 `PeerRepository.android` 的接线（Room 落库 + 云通道判据 + 复用同步链路 home_info）。
// 与 Android 唯一差异 = 无 Context：各工厂走桌面 actual（忽略入参），库句柄取桌面 ArcoDatabase 单例。
package com.gimw.arco.data.peers

import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.local.arcoDatabaseInstance
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv
import kotlinx.coroutines.flow.first

private class DesktopPeerStore : PeerStore {

    private val database = arcoDatabaseInstance(null)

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
    ArcoRuntime.install(DesktopPlatformEnv())
    val settings = SettingsPreferences(null)
    val gateway: CloudGateway = CloudBaseGateway(CloudBaseHttpImpl())
    return PeerRepository(
        gateway,
        DesktopPeerStore(),
        // 判据 = 「云端备份」放行（spec §1.1 总闸，读路径含存量档位迁移）∧ 云通道可用（CloudAccess.probe 自带缓存）。
        cloudEnabled = { selfGameUid ->
            settings.cloudBackupEnabled(selfGameUid).first() &&
                CloudAccess.Shared.probe(selfGameUid)
        },
        // 复用同步链路的同一个网关实例（同一条 token 缓存、同一份节流预算）。
        homeInfo = { uid -> SyncOrchestrator.get(null).fetchHomeInfo(uid) },
    )
}
