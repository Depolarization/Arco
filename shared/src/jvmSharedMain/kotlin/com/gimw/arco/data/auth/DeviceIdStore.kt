package com.gimw.arco.data.auth

/**
 * 本机设备指纹契约（W3b 平台边界）。
 *
 * - androidMain `AndroidDeviceIdStore` = 迁移前逐字逻辑（SecureRandom 16B 十六进制、SharedPreferences
 *   `arco_device_identity/device_id`、commit 落盘失败即拒绝使用未持久化值、进程级锁、client_type="2"），
 *   由同名工厂函数 [com.gimw.arco.data.auth.DeviceIdProvider] 承接调用点 `DeviceIdProvider(app)`。
 * - 桌面端 device_id 文件实现由 W7 提供；共享层（AuthManager/QrLoginSession）只按接口注入，desktop 无实现亦可编译。
 *
 * 语义红线：device_id 首次生成后跨进程重启必须复用同一个值（换 ugc_token 与调 ugc_gateway 共用）。
 */
interface DeviceIdStore {

    /** 生成或读取本机 device_id，冷启动后返回同一个值；落盘失败抛 [IllegalStateException]。 */
    suspend fun deviceId(): String

    /** 客户端类型标识（与 device_id 同属设备指纹），Android 为 "2"。 */
    suspend fun clientType(): String
}

/**
 * 🔴 W5d：`DeviceIdProvider(app)` 工厂提升为 expect（照 W5b `CredentialStore` 先例）。
 * AppGate 迁入 jvmSharedMain 后必须能在共享侧构造 AuthManager，而 androidMain 的同名工厂对共享源集不可见。
 *  • androidMain actual：传 Context 就用它（SyncOrchestrator 既有 `DeviceIdProvider(app)` 零改动），否则回退已装 application Context；
 *  • desktopMain actual：占位，真实现（device_id 文件）留 W7。
 */
expect fun DeviceIdProvider(context: Any? = null): DeviceIdStore
