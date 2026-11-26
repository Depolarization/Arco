package com.gimw.arco.data.auth

import android.content.Context
import android.content.SharedPreferences
import com.gimw.arco.platform.appContextOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.Locale

/**
 * 本机 device_id 生成与持久化。
 *
 * 红线：不硬编码任何真实设备号。首次调用时用 [SecureRandom] 在本机生成，
 * 之后从 SharedPreferences 读取，进程重启后必须返回同一个值。
 * 换取 ugc_token 与调用 ugc_gateway 必须复用同一个值（[deviceId] 是唯一入口）。
 *
 * 取值是本机随机十六进制串，长度与形态按官方常见 device_id 近似，未经实测确认能否被服务端
 * 严格校验；若服务端拒绝，属于协议差异，应由 [AuthHttp] 的错误码暴露而不是伪造成功。
 *
 * 为什么落盘用 `commit()` 而不是 `apply()`、锁为什么挂在 companion 而不是实例：
 * - 工程里存在多个 [DeviceIdProvider] 实例（各装配点自建，AuthManager / GateViewModel / RecordsViewModel 等），
 *   实例级 Mutex 跨实例不互斥；首次并发时两个实例都读到 null、各自生成并返回**不同的值**，
 *   磁盘只剩最后一个，直接违反「换取 token 与调用网关必须复用同一个持久化 device_id」。
 *   [PREFS_NAME] 本来就是同一个 prefs 文件，所以进程级（companion）锁才是正确的粒度。
 * - `apply()` 异步写盘、失败不可知，「持久化」会退化成尽力而为；写失败时内存里那个值
 *   下次冷启动就不存在了，届时会生成一个全新的 device_id。
 *
 * 🔴 W3b：本类是 [DeviceIdStore] 契约的 Android actual，逻辑与迁移前逐字一致；仅改类名并实现接口。
 *   调用点 `DeviceIdProvider(app)` 由文件末尾同名工厂函数承接。
 */
class AndroidDeviceIdStore(context: Context) : DeviceIdStore {

    companion object {
        private const val PREFS_NAME = "arco_device_identity"
        private const val KEY_DEVICE_ID = "device_id"
        private const val RANDOM_HEX_BYTES = 16

        /** 官方 x-rpc-client_type：米游社安卓客户端标识（取值未经实测确认能否被严格校验）。 */
        private const val CLIENT_TYPE_ANDROID = "2"

        /** 进程级锁：所有 [DeviceIdProvider] 实例共用，保证首次只生成一个 device_id。 */
        private val mutex = Mutex()
    }

    private val appContext = context.applicationContext

    /** 生成或读取本机 device_id，冷启动后返回同一个值。 */
    override suspend fun deviceId(): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val prefs = prefs()
            val existing = prefs.getString(KEY_DEVICE_ID, null)
            if (!existing.isNullOrBlank()) return@withLock existing
            val fresh = generateRandomId()
            val persisted = prefs.edit().putString(KEY_DEVICE_ID, fresh).commit()
            if (!persisted) {
                // 落盘失败时绝不返回「内存里有、磁盘上没有」的 device_id：那种值下次冷启动会变成
                // 另一个 id，比首次并发撕裂更隐蔽。宁可让调用方看到失败，也不使用未持久化的值。
                throw IllegalStateException("device_id 持久化失败：拒绝使用未落盘的瞬时值")
            }
            fresh
        }
    }

    /** 客户端类型标识，与 device_id 同属设备指纹，供 header 使用。 */
    override suspend fun clientType(): String = CLIENT_TYPE_ANDROID

    private fun prefs(): SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun generateRandomId(): String {
        val bytes = ByteArray(RANDOM_HEX_BYTES)
        SecureRandom().nextBytes(bytes)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        return sb.toString()
    }
}

/**
 * `DeviceIdProvider(app)` 调用点入口（AppGate / SyncOrchestrator）。类名 + 同名工厂函数并存，
 * `import com.gimw.arco.data.auth.DeviceIdProvider` 带入本顶层函数，解析到工厂返回 [DeviceIdStore]（实际 [AndroidDeviceIdStore]）。
 */
actual fun DeviceIdProvider(context: Any?): DeviceIdStore = AndroidDeviceIdStore(appContextOf(context))
