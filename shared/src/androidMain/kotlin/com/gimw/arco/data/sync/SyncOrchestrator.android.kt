package com.gimw.arco.data.sync

import android.content.Context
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
import com.gimw.arco.platform.appContextOf

// 🔴 单例引用属平台状态，只放 androidMain（照 ArcoDatabase 范式）；jvmSharedMain 零 android import。
@Volatile
private var instance: SyncOrchestrator? = null

actual fun createSyncOrchestrator(context: Any?): SyncOrchestrator {
    // 🔴 与 CredentialStore / DeviceIdProvider / CloudResultStore / KeepAlive 同范式：`Any?` 容错
    //    靠 appContextOf——传了用它的 applicationContext，没传用 ArcoApp 装 PlatformEnv 时记下的
    //    applicationContext（壳没装才 fail-fast）。
    // 🔴 2026-10-18 装机实测：原来这里是 `require(context is Context)`，而 W5d 把 GateViewModel 搬进
    //    jvmSharedMain 后 AppGate.kt 的 `SyncOrchestrator.get()` 是无参调用 ⇒ Android 冷启动必崩
    //    （release 包装机后才暴露：桌面端冒烟过，Android 端从没装过移植后的包）。
    val app = appContextOf(context)
    return instance ?: synchronized(SyncOrchestrator) {
        instance ?: create(app).also { instance = it }
    }
}

/** 组件装配：逐行照搬迁移前的 `SyncOrchestrator.create(app: Context)`，业务语义一字未改。 */
private fun create(app: Context): SyncOrchestrator {
    val deviceId = DeviceIdProvider(app)
    val auth = AuthManager(app, deviceId, CredentialStore(app), AuthHttp())
    val records = OwnRecordsClient(
        credentialProvider = { auth.ugcCallCredential() },
        deviceIdProvider = { deviceId.deviceId() },
    )
    // full/info 的 Cookie：bbs-api.miyoushe.com 该端点实测只认 V1 的
    // cookie_token+account_id（2026-10-10 cookie 子集对照：ltoken/ltuid 与 V2 系
    // 均内层 -100）。creatorCallCredential 的 cookie 正是这一对，由 stoken 派生缓存。
    val fullInfoClient = LevelFullInfoClient(
        cookieProvider = { auth.creatorCallCredential()?.cookie }
    )
    // 云通道判据 = 「Edge Function 可达 ∧ JWT 获取成功」，判定与票面缓存都在 CloudAccess（进程内共享）。
    // 本方法是同步单例创建、探测是 suspend ⇒ 这里一律装真网关：拿不到凭据时它一个请求都不发，
    // 直接按 Disabled 上报（旧 NoopCloudGateway 那条路会把上行谎报成成功，换库后不再存在）。
    CloudAccess.Shared.useCredentialSource(credentialSourceFromAuth(auth))
    val cloud: CloudGateway = CloudBaseGateway(CloudBaseHttpImpl())
    return SyncOrchestrator(
        auth, records, fullInfoClient, LocalRepository(app), cloud, CloudResultStore(app),
        SettingsPreferences(app),
    )
}
