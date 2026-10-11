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

    /**
     * 本轮**按用户设置没有走云端**（选了「永不」，或还没到设定的间隔）。
     *
     * 🔴 既不是成功也不是失败：`ok = false` 且消息固定为下面两个标识之一，
     * UI 不得把它显示成同步成功（My 页云同步行只展示时刻，不消费这些标识）。
     */
    fun recordSkipped(gameUid: String, reason: String) {
        record(gameUid, ok = false, uploadedMatches = 0, message = reason)
    }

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

    companion object {
        /** 用户选了「永不」⇒ 本轮未走云端。 */
        const val MSG_SKIPPED_NEVER = "skipped_never"

        /** 未到设定的同步间隔 ⇒ 本轮未走云端。 */
        const val MSG_SKIPPED_NOT_DUE = "skipped_not_due"

        private const val PREFS_NAME = "arco_cloud_result"
        private const val KEY_OK = "ok"
        private const val KEY_AT = "at"
        private const val KEY_UPLOADED = "uploaded"
        private const val KEY_MSG = "msg"
    }
}
