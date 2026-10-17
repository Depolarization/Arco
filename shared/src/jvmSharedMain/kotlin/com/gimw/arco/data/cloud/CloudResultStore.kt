package com.gimw.arco.data.cloud

/**
 * 最近一次云上行结果的存储契约（W3c 平台边界，照 W3b `CredentialStore` 先例）。
 *
 * 🔴 用途：修复「best-effort 吞错、UI 只显本地同步成功」的误导——云端成败独立呈现。
 * 按 gameUid 分区；消息只允许存我们自己的固定标识/脱敏异常消息，绝不放响应原文。
 *
 * 落盘仍是 Android `SharedPreferences`（不做 Room 迁移）：具体读写在 androidMain 的
 * [com.gimw.arco.data.cloud.AndroidCloudResultStore]，逐字沿用迁移前逻辑；调用点
 * `CloudResultStore(app)` 由 androidMain 同名工厂函数承接。共享层只见接口，零 Android 依赖。
 */
interface CloudResultStore {

    data class LastUpload(
        val ok: Boolean,
        val atMs: Long,
        val uploadedMatches: Int,
        val message: String?,
        val code: Long? = null,
    )

    /**
     * 本轮**按用户设置没有走云端**（选了「永不」，或还没到设定的间隔）。
     *
     * 🔴 既不是成功也不是失败：`ok = false` 且消息固定为下面两个标识之一，
     * UI 不得把它显示成同步成功（My 页云同步行只展示时刻，不消费这些标识）。
     */
    fun recordSkipped(gameUid: String, reason: String)

    fun record(gameUid: String, ok: Boolean, uploadedMatches: Int, message: String?, code: Long? = null)

    fun snapshot(gameUid: String): LastUpload?

    companion object {
        /** 用户选了「永不」⇒ 本轮未走云端。 */
        const val MSG_SKIPPED_NEVER = "skipped_never"

        /** 未到设定的同步间隔 ⇒ 本轮未走云端。 */
        const val MSG_SKIPPED_NOT_DUE = "skipped_not_due"
    }
}

/**
 * 🔴 W5d：`CloudResultStore(app)` 工厂提升为 expect（照 W5b `CredentialStore` 先例）——
 * AppGate 迁入 jvmSharedMain 后要读「最近一次云上行结果」，androidMain 的同名工厂对共享源集不可见。
 *  • androidMain actual：传 Context 就用它，否则回退已装 application Context（落盘仍是原 SharedPreferences，逐字不变）；
 *  • desktopMain actual：占位，真实现留 W7。
 */
expect fun CloudResultStore(context: Any? = null): CloudResultStore
