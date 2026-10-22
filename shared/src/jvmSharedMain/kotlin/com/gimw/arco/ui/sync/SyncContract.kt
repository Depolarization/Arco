package com.gimw.arco.ui.sync

import androidx.compose.runtime.compositionLocalOf
import com.gimw.arco.data.cloud.CloudResultStore

data class CloudRestore(val restored: Int, val total: Int)

sealed interface SyncUiState {
    data class Idle(val lastSuccessAtMs: Long?) : SyncUiState
    data class Running(val cloud: CloudRestore? = null) : SyncUiState
    data class Success(
        val finishedAtMs: Long,
        val rowsInserted: Int,
        val rowsFetched: Int,
    ) : SyncUiState
    data class Failed(val kind: FailureKind, val lastSuccessAtMs: Long?) : SyncUiState
}

enum class FailureKind { Retryable, Format }

data class CloudLastUpload(
    val ok: Boolean,
    val atMs: Long,
    val uploadedMatches: Int,
    val message: String?,
    val code: Long? = null,
)

data class CloudStatus(
    val enabled: Boolean,
    val account: String?,
    val lastUpload: CloudLastUpload?,
)

val LocalSyncState = compositionLocalOf<SyncUiState> { error("LocalSyncState not provided") }

interface SyncActions {
    /** 米哈游层强制全量（下拉刷新 / 顶栏刷新图标）；**不会**顺带触发云端上行。 */
    fun syncNow()
}
val LocalSyncActions = compositionLocalOf<SyncActions> { error("LocalSyncActions not provided") }

val LocalCloudStatus = compositionLocalOf { CloudStatus(false, null, null) }
val LocalCloudRestoreAction = compositionLocalOf<() -> Unit> { error("LocalCloudRestoreAction not provided") }

/**
 * 「云端上行失败该不该弹 Snackbar、弹什么」——**纯决策**，与 Compose 无关，可单测。
 *
 * 🔴 用户 2026-10-17 裁决：云端失败必须用 Snackbar 呈现并带错误码。
 * 🔴 两种「按设置没走云端」的标识（[CloudResultStore.MSG_SKIPPED_NEVER] / [MSG_SKIPPED_NOT_DUE]）
 *    `ok` 也是 false，但它们**不是失败**，绝不能弹「同步失败」。
 */
sealed interface CloudFailureBanner {
    /**
     * @param atMs 这条失败记录**产生**的时刻（[CloudLastUpload.atMs]）——不是「现在」。
     *   🔴 2026-10-19 用户报「每次切到我的页都弹云同步失败」根因：`lastUpload` 是**持久化的旧记录**
     *      （AppGate 读 `CloudResultStore.snapshot(uid)`），失败态会跨会话重放。带上 atMs 后调用方
     *      才能区分「新失败」与「同一条旧失败的重放」。
     */
    data class Show(val message: String, val code: Long?, val atMs: Long) : CloudFailureBanner
    data object None : CloudFailureBanner
}

fun cloudFailureBanner(lastUpload: CloudLastUpload?): CloudFailureBanner {
    if (lastUpload == null) return CloudFailureBanner.None
    if (lastUpload.ok) return CloudFailureBanner.None
    val msg = lastUpload.message
    if (msg == CloudResultStore.MSG_SKIPPED_NEVER || msg == CloudResultStore.MSG_SKIPPED_NOT_DUE) {
        return CloudFailureBanner.None
    }
    return CloudFailureBanner.Show(message = msg ?: "", code = lastUpload.code, atMs = lastUpload.atMs)
}

/**
 * 「本次会话该不该为 [banner] 弹 Snackbar」——**纯决策**，可单测。
 *
 * 🔴 [lastAnnouncedAtMs] = 本次会话已经提示过的那条失败的 atMs（UI 用 `rememberSaveable` 持有）。
 *    语义只有两条：
 *    • 同样的 atMs ⇒ **同一次**失败，已提示过 ⇒ 不再刷屏（持久记录的失败会跨会话重放，必须挡住）；
 *    • atMs 不同 ⇒ 新的失败（或换了账号）⇒ 照常提示。
 * 🔴 2026-10-22（湖北 IP 事件残留 2）：新增 [sessionStartedAtMs] 闸 ——
 *    **只提示「本进程内新发生的失败」**。历史失败（尤其是切号切到的那个账号的旧失败）
 *    交给卡片内常驻状态行承载，不再弹 Snackbar：否则切号瞬间会闪一条
 *    「云端同步失败 · 50 分钟前」，用户观感就是「切号就报错」——正是原始客诉的形状。
 */
fun shouldAnnounceCloudFailure(
    banner: CloudFailureBanner,
    lastAnnouncedAtMs: Long?,
    sessionStartedAtMs: Long,
): Boolean {
    if (banner !is CloudFailureBanner.Show) return false
    if (banner.atMs < sessionStartedAtMs) return false
    return banner.atMs != lastAnnouncedAtMs
}

/** 本进程启动时刻：只有晚于它的失败才算「本次运行新发生的」。 */
val CLOUD_SESSION_STARTED_AT_MS: Long = System.currentTimeMillis()
