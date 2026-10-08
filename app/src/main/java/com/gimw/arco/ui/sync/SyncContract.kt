package com.gimw.arco.ui.sync

import androidx.compose.runtime.compositionLocalOf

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
)

data class CloudStatus(
    val enabled: Boolean,
    val account: String?,
    val lastUpload: CloudLastUpload?,
)

val LocalSyncState = compositionLocalOf<SyncUiState> { error("LocalSyncState not provided") }

fun interface SyncActions { fun syncNow() }
val LocalSyncActions = compositionLocalOf<SyncActions> { error("LocalSyncActions not provided") }

val LocalCloudStatus = compositionLocalOf { CloudStatus(false, null, null) }
val LocalCloudRestoreAction = compositionLocalOf<() -> Unit> { error("LocalCloudRestoreAction not provided") }
