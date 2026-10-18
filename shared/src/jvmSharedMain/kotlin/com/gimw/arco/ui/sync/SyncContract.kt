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
    data class Show(val message: String, val code: Long?) : CloudFailureBanner
    data object None : CloudFailureBanner
}

fun cloudFailureBanner(lastUpload: CloudLastUpload?): CloudFailureBanner {
    if (lastUpload == null) return CloudFailureBanner.None
    if (lastUpload.ok) return CloudFailureBanner.None
    val msg = lastUpload.message
    if (msg == CloudResultStore.MSG_SKIPPED_NEVER || msg == CloudResultStore.MSG_SKIPPED_NOT_DUE) {
        return CloudFailureBanner.None
    }
    return CloudFailureBanner.Show(message = msg ?: "", code = lastUpload.code)
}
