// W7a：桌面端云上行结果存储 actual（照 Android `AndroidCloudResultStore` 语义，落点换成文件）。
// 非机密数据 ⇒ 用 java.util.Properties 明文落 `<filesDir>/cloud_result.properties`；
// key 组合 `$gameUid#$suffix`、`message?.take(120)` 截断、`at == 0L ⇒ null` 判定与 Android 逐字一致。
package com.gimw.arco.data.cloud

import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv
import java.io.File
import java.util.Properties

private const val RESULT_FILE = "cloud_result.properties"
private const val KEY_OK = "ok"
private const val KEY_AT = "at"
private const val KEY_UPLOADED = "uploaded"
private const val KEY_MSG = "msg"
private const val KEY_CODE = "code"

class DesktopCloudResultStore(private val file: File) : CloudResultStore {

    private val lock = Any()

    override fun recordSkipped(gameUid: String, reason: String) {
        record(gameUid, ok = false, uploadedMatches = 0, message = reason)
    }

    override fun record(gameUid: String, ok: Boolean, uploadedMatches: Int, message: String?, code: Long?) {
        synchronized(lock) {
            val props = load()
            props.setProperty(key(gameUid, KEY_OK), ok.toString())
            props.setProperty(key(gameUid, KEY_AT), System.currentTimeMillis().toString())
            props.setProperty(key(gameUid, KEY_UPLOADED), uploadedMatches.toString())
            val msg = message?.take(120)
            if (msg == null) props.remove(key(gameUid, KEY_MSG)) else props.setProperty(key(gameUid, KEY_MSG), msg)
            if (code == null) props.remove(key(gameUid, KEY_CODE)) else props.setProperty(key(gameUid, KEY_CODE), code.toString())
            file.parentFile?.mkdirs()
            file.outputStream().use { props.store(it, "arco cloud result") }
        }
        CloudResultEvents.notifyChanged()
    }

    override fun snapshot(gameUid: String): CloudResultStore.LastUpload? {
        synchronized(lock) {
            val props = load()
            val at = props.getProperty(key(gameUid, KEY_AT), "0").toLongOrNull() ?: 0L
            if (at == 0L) return null
            return CloudResultStore.LastUpload(
                ok = props.getProperty(key(gameUid, KEY_OK), "false").toBoolean(),
                atMs = at,
                uploadedMatches = props.getProperty(key(gameUid, KEY_UPLOADED), "0").toIntOrNull() ?: 0,
                message = props.getProperty(key(gameUid, KEY_MSG), null),
                code = props.getProperty(key(gameUid, KEY_CODE), null)?.toLongOrNull(),
            )
        }
    }

    private fun load(): Properties = Properties().apply {
        if (file.exists()) file.inputStream().use { load(it) }
    }

    private fun key(gameUid: String, suffix: String): String = "$gameUid#$suffix"
}

/** 桌面端工厂 actual：忽略 `context`，装 PlatformEnv 后用 filesDir 定位结果文件。 */
actual fun CloudResultStore(context: Any?): CloudResultStore {
    ArcoRuntime.install(DesktopPlatformEnv())
    return DesktopCloudResultStore(File(ArcoRuntime.platform.filesDirPath(), RESULT_FILE))
}
