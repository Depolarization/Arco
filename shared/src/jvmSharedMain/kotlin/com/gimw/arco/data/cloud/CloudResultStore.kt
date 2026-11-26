package com.gimw.arco.data.cloud

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 进程内的「回执已变更」信号。
 *
 * 🔴 为什么需要：[CloudResultStore] 的落盘实现在两平台都是**被动读**（SharedPreferences / Properties），
 *    AppGate 若只在组合时 `snapshot()` 一次，后台上行成功/失败不会让「我的」页的云状态行更新；
 *    反过来，用户在页面上看到的就是一条永不消失的旧失败。
 * 🔴 单进程内用全局计数器即可：回执写入方（SyncOrchestrator）与读取方（AppGate）都在同一进程。
 */
object CloudResultEvents {
    private val _changes = MutableStateFlow(0L)
    val changes: Flow<Long> = _changes

    fun notifyChanged() {
        _changes.value += 1L
    }
}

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
    ) {
        /**
         * T5-UI：这条记录若是**真失败**，返回失败发生时刻（epoch 毫秒）；成功/按设置跳过 ⇒ null。
         *
         * 「写」在两平台实现里已天然成立：`record()` 落笔时就把 `atMs = System.currentTimeMillis()`
         * 写进存储（Android SharedPreferences / Desktop properties 均如此），
         * 所以失败记录的 `atMs` 就是失败发生时刻，无需新增存储字段。
         * 「读」= 本属性 + [failReason]；UI 消费见 MyScreen 警告行与 Snackbar。
         */
        val failedAtMs: Long?
            get() = if (!ok && !isSkippedBySetting) atMs else null

        /** T11-a：失败原因分类；非失败记录 ⇒ null。判据见 [classifyFailure]。 */
        val failReason: FailReason?
            get() = failedAtMs?.let { classifyFailure(message) }

        /** 「按设置没走云端」两种标识不是失败（[MSG_SKIPPED_NEVER] / [MSG_SKIPPED_NOT_DUE]）。 */
        private val isSkippedBySetting: Boolean
            get() = message == MSG_SKIPPED_NEVER || message == MSG_SKIPPED_NOT_DUE
    }

    /**
     * 上行失败原因分类（T11-a）：UI 与日志据此区分「网络不可达 / 凭据失效 / 服务端异常 / 其他」，
     * 不再让用户把陈旧的网络失败读成登录失效。
     *
     * 🔴 分类依据**现有的** [CloudException] 子类型文案（单一事实源，不新造一套）；
     *    `Disabled`（未登录/未启用）不是失败，永远不该进来这里。
     */
    enum class FailReason { Network, Credentials, Server, Other }

    /**
     * 本轮**按用户设置没有走云端**（选了「永不」，或还没到设定的间隔）。
     *
     * 🔴 既不是成功也不是失败：`ok = false` 且消息固定为下面两个标识之一，
     * UI 不得把它显示成同步成功（My 页云同步行只展示时刻，不消费这些标识）。
     */
    fun recordSkipped(gameUid: String, reason: String)

    fun record(gameUid: String, ok: Boolean, uploadedMatches: Int, message: String?, code: Long? = null)

    fun snapshot(gameUid: String): LastUpload?

    /**
     * 可观察回执：先发一次当前快照，之后每次 [record] / [recordSkipped] 都重新读盘并只在内容变化时发射。
     *
     * 默认实现依赖 [CloudResultEvents]（两平台落盘实现都会在写完后发信号）⇒ 平台实现不必各自接监听器。
     * UI 侧据此把「后台上行结果」实时反映到云状态行，而不是靠 AppGate 的偶然重组刷新快照。
     */
    fun observe(gameUid: String): Flow<LastUpload?> =
        CloudResultEvents.changes.map { snapshot(gameUid) }.distinctUntilChanged()

    companion object {
        /** 用户选了「永不」⇒ 本轮未走云端。 */
        const val MSG_SKIPPED_NEVER = "skipped_never"

        /** 未到设定的同步间隔 ⇒ 本轮未走云端。 */
        const val MSG_SKIPPED_NOT_DUE = "skipped_not_due"

        /**
         * 从存储的 message（= [CloudException] 的固定文案）反推分类。
         * 文案一律从异常类**现取**（Transport 无 status = 网络不可达；带「（HTTP …）」= 服务端应答），
         * 避免在本文件复制中文字面量。
         */
        fun classifyFailure(message: String?): FailReason = when {
            message == CloudException.InvalidCredentials(null).message ||
                message == CloudException.Unauthorized.message ||
                // v9 预检判死：本质同样是「重扫才有解」，归凭据类。
                message == CloudException.GameLoginDead.message -> FailReason.Credentials
            // v9 Transport 文案按「谁承压」分化：null = 网络侧；带状态码模板 = 服务端侧。
            message == CloudException.Transport(null).message -> FailReason.Network
            message == CloudException.Transport(0).message -> FailReason.Server
            // v9 update_required 等新文案 → Other（message 原样透传展示）。
            else -> FailReason.Other
        }
    }
}

/**
 * T5-UI：把失败时刻格式化成中文相对时间（「刚刚 / N 分钟前 / N 小时前 / N 天前」）。
 * [failedAtMs] 为空或晚于当下 ⇒ null（调用方不渲染时间后缀）。
 * // TODO(i18n) relative_time_just_now = 刚刚
 * // TODO(i18n) relative_time_minutes_ago = %1$d 分钟前
 * // TODO(i18n) relative_time_hours_ago = %1$d 小时前
 * // TODO(i18n) relative_time_days_ago = %1$d 天前
 */
fun formatFailedAgo(failedAtMs: Long?, nowMs: Long = System.currentTimeMillis()): String? {
    if (failedAtMs == null || failedAtMs <= 0L || failedAtMs > nowMs) return null
    val delta = nowMs - failedAtMs
    return when {
        delta < 60_000L -> "刚刚"
        delta < 3_600_000L -> "${delta / 60_000L} 分钟前"
        delta < 86_400_000L -> "${delta / 3_600_000L} 小时前"
        else -> "${delta / 86_400_000L} 天前"
    }
}

/**
 * 🔴 W5d：`CloudResultStore(app)` 工厂提升为 expect（照 W5b `CredentialStore` 先例）——
 * AppGate 迁入 jvmSharedMain 后要读「最近一次云上行结果」，androidMain 的同名工厂对共享源集不可见。
 *  • androidMain actual：传 Context 就用它，否则回退已装 application Context（落盘仍是原 SharedPreferences，逐字不变）；
 *  • desktopMain actual：占位，真实现留 W7。
 */
expect fun CloudResultStore(context: Any? = null): CloudResultStore
