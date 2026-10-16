// W7a：桌面端设备指纹 actual。device_id 落 `<filesDir>/device_id` 文本文件。
// 🔴 生成规则与 androidMain `AndroidDeviceIdStore` 逐字一致（SecureRandom 16 字节 → 小写十六进制 32 字符），
//    否则 `ugc_token` 与 `device_id` 强绑定会失效；落盘失败绝不返回未持久化值（同 Android commit 语义）。
package com.gimw.arco.data.auth

import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv
import java.io.File
import java.security.SecureRandom
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val DEVICE_ID_FILE = "device_id"
private const val RANDOM_HEX_BYTES = 16

/** 与 Android 同为米游社客户端标识（桌面登录流程与 Android 一致，裁决④）。 */
private const val CLIENT_TYPE = "2"

/**
 * 🔴 纯函数：字节 → 小写十六进制串。与 `AndroidDeviceIdStore.generateRandomId` 的格式化体逐字一致，
 * 供桌面单测用固定字节数组对照断言「生成规则一致」（SecureRandom 本身不可控，不能比随机输出）。
 */
internal fun deviceIdHex(bytes: ByteArray): String {
    val sb = StringBuilder(bytes.size * 2)
    for (b in bytes) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
    return sb.toString()
}

class DesktopDeviceIdStore(private val file: File) : DeviceIdStore {

    // 进程级锁：所有实例共用，保证首次并发只生成一个 device_id（照 Android companion 锁粒度）。
    private companion object {
        val mutex = Mutex()

        fun randomId(): String {
            val bytes = ByteArray(RANDOM_HEX_BYTES)
            SecureRandom().nextBytes(bytes)
            return deviceIdHex(bytes)
        }
    }

    override suspend fun deviceId(): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (file.exists()) {
                val existing = file.readText().trim()
                if (existing.isNotBlank()) return@withLock existing
            }
            val fresh = randomId()
            file.parentFile?.mkdirs()
            // 落盘失败 ⇒ 抛，绝不返回「内存里有、磁盘上没有」的瞬时值（同 Android 拒绝未持久化值）。
            runCatching { file.writeText(fresh) }
                .onFailure { throw IllegalStateException("device_id 持久化失败：拒绝使用未落盘的瞬时值", it) }
            fresh
        }
    }

    override suspend fun clientType(): String = CLIENT_TYPE
}

/** 桌面端工厂 actual：忽略 `context`（无平台句柄），确保 PlatformEnv 已装后用其 filesDir 定位文件。 */
actual fun DeviceIdProvider(context: Any?): DeviceIdStore {
    ArcoRuntime.install(DesktopPlatformEnv())
    return DesktopDeviceIdStore(File(ArcoRuntime.platform.filesDirPath(), DEVICE_ID_FILE))
}
