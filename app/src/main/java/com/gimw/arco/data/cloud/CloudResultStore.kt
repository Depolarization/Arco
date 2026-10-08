package com.gimw.arco.data.cloud

import android.content.Context

/**
 * 最近一次云上行结果（SharedPreferences，不做 Room 迁移）。
 *
 * 🔴 用途：修复「best-effort 吞错、UI 只显本地同步成功」的误导——云端成败独立呈现。
 * 按 gameUid 分区；消息只允许存我们自己的固定标识/脱敏异常消息，绝不放响应原文。
 */
class CloudResultStore(context: Context) {

    data class LastUpload(
        val ok: Boolean,
        val atMs: Long,
        val uploadedMatches: Int,
        val message: String?,
    )

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun record(gameUid: String, ok: Boolean, uploadedMatches: Int, message: String?) {
        prefs.edit()
            .putBoolean(key(gameUid, KEY_OK), ok)
            .putLong(key(gameUid, KEY_AT), System.currentTimeMillis())
            .putInt(key(gameUid, KEY_UPLOADED), uploadedMatches)
            .putString(key(gameUid, KEY_MSG), message?.take(120))
            .apply()
    }

    fun snapshot(gameUid: String): LastUpload? {
        val at = prefs.getLong(key(gameUid, KEY_AT), 0L)
        if (at == 0L) return null
        return LastUpload(
            ok = prefs.getBoolean(key(gameUid, KEY_OK), false),
            atMs = at,
            uploadedMatches = prefs.getInt(key(gameUid, KEY_UPLOADED), 0),
            message = prefs.getString(key(gameUid, KEY_MSG), null),
        )
    }

    private fun key(gameUid: String, suffix: String): String = "$gameUid#$suffix"

    private companion object {
        const val PREFS_NAME = "arco_cloud_result"
        const val KEY_OK = "ok"
        const val KEY_AT = "at"
        const val KEY_UPLOADED = "uploaded"
        const val KEY_MSG = "msg"
    }
}
