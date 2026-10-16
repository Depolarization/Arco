// W7a：桌面端同步编排器 actual。逐项对齐 `SyncOrchestrator.android` 的装配顺序与语义（业务逻辑零改动）：
//   DesktopPlatformEnv + CredentialStore(DPAPI) + DeviceIdProvider(文件) + LocalRepository(桌面 Room)
//   + CloudGateway(CloudBaseGateway/HttpImpl) + CloudResultStore(桌面) + SettingsPreferences(桌面)。
// 桌面忽略 `context`，改为在装配最早确保 PlatformEnv 已装（各桌面 Any? 工厂内部亦幂等 install，首个胜出）。
package com.gimw.arco.data.sync

import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdProvider
import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.CloudResultStore
import com.gimw.arco.data.cloud.credentialSourceFromAuth
import com.gimw.arco.data.gateway.LevelFullInfoClient
import com.gimw.arco.data.gateway.OwnRecordsClient
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv

// 🔴 单例引用属平台状态，只放 desktopMain（照 androidMain 范式）；jvmSharedMain 零 android import。
@Volatile
private var instance: SyncOrchestrator? = null

actual fun createSyncOrchestrator(context: Any?): SyncOrchestrator {
    ArcoRuntime.install(DesktopPlatformEnv())
    return instance ?: synchronized(SyncOrchestrator) {
        instance ?: create().also { instance = it }
    }
}

/** 组件装配：与 androidMain `create(app)` 逐行同构，仅去掉 Context、各工厂走桌面 actual（忽略入参）。 */
private fun create(): SyncOrchestrator {
    val deviceId = DeviceIdProvider(null)
    val auth = AuthManager(null, deviceId, CredentialStore(null), AuthHttp())
    val records = OwnRecordsClient(
        credentialProvider = { auth.ugcCallCredential() },
        deviceIdProvider = { deviceId.deviceId() },
    )
    // full/info 的 Cookie 与 Android 同源（creatorCallCredential 的 cookie = cookie_token + account_id）。
    val fullInfoClient = LevelFullInfoClient(
        cookieProvider = { auth.creatorCallCredential()?.cookie },
    )
    // 云通道判据 = 「Edge Function 可达 ∧ JWT 获取成功」，判定与票面缓存都在 CloudAccess（进程内共享）。
    CloudAccess.Shared.useCredentialSource(credentialSourceFromAuth(auth))
    val cloud: CloudGateway = CloudBaseGateway(CloudBaseHttpImpl())
    return SyncOrchestrator(
        auth, records, fullInfoClient, LocalRepository(null), cloud, CloudResultStore(null),
        SettingsPreferences(null),
    )
}
