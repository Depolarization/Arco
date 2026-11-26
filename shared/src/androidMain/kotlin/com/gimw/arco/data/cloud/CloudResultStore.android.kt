package com.gimw.arco.data.cloud

import android.content.Context
import android.content.SharedPreferences
import com.gimw.arco.platform.appContextOf

/**
 * [CloudResultStore] 的 Android 实现（SharedPreferences，不做 Room 迁移）。
 *
 * 🔴 W3c：逻辑与迁移前**逐字一致**——同 PREFS_NAME、同 key 组合（`$gameUid#$suffix`）、
 * 同 `apply()` 语义、同 `message?.take(120)` 截断、同 `at == 0L ⇒ null` 判定；仅改类名并实现接口。
 * 调用点 `CloudResultStore(app)` 由文件末尾同名工厂函数承接。
 */
class AndroidCloudResultStore(context: Context) : CloudResultStore {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun recordSkipped(gameUid: String, reason: String) {
        record(gameUid, ok = false, uploadedMatches = 0, message = reason)
    }

    override fun record(gameUid: String, ok: Boolean, uploadedMatches: Int, message: String?, code: Long?) {
        prefs.edit()
            .putBoolean(key(gameUid, KEY_OK), ok)
            .putLong(key(gameUid, KEY_AT), System.currentTimeMillis())
            .putInt(key(gameUid, KEY_UPLOADED), uploadedMatches)
            .putString(key(gameUid, KEY_MSG), message?.take(120))
            .putString(key(gameUid, KEY_CODE), code?.toString())
            .apply()
        // apply() 已同步更新内存副本 ⇒ 监听方此刻 snapshot 必定读到新值。
        CloudResultEvents.notifyChanged()
    }

    override fun snapshot(gameUid: String): CloudResultStore.LastUpload? {
        val at = prefs.getLong(key(gameUid, KEY_AT), 0L)
        if (at == 0L) return null
        return CloudResultStore.LastUpload(
            ok = prefs.getBoolean(key(gameUid, KEY_OK), false),
            atMs = at,
            uploadedMatches = prefs.getInt(key(gameUid, KEY_UPLOADED), 0),
            message = prefs.getString(key(gameUid, KEY_MSG), null),
            code = prefs.getString(key(gameUid, KEY_CODE), null)?.toLongOrNull(),
        )
    }

    private fun key(gameUid: String, suffix: String): String = "$gameUid#$suffix"

    private companion object {
        private const val PREFS_NAME = "arco_cloud_result"
        private const val KEY_OK = "ok"
        private const val KEY_AT = "at"
        private const val KEY_UPLOADED = "uploaded"
        private const val KEY_MSG = "msg"
        private const val KEY_CODE = "code"
    }
}

/**
 * `CloudResultStore(app)` 调用点入口（AppGate / SyncOrchestrator 均禁改或按 Context 构造）。
 * 接口 + 同名工厂函数并存 ⇒ `import com.gimw.arco.data.cloud.CloudResultStore` 同时带入接口与本函数，
 * `CloudResultStore(context)` 解析到此工厂（接口无构造器）。先例：W3b `CredentialStore(context)`。
 */
actual fun CloudResultStore(context: Any?): CloudResultStore = AndroidCloudResultStore(appContextOf(context))
