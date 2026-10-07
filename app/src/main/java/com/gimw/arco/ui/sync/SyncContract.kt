package com.gimw.arco.ui.sync

import androidx.compose.runtime.compositionLocalOf

sealed interface SyncUiState {
    data class Idle(val lastSuccessAtMs: Long?) : SyncUiState
    data object Running : SyncUiState
    data class Success(
        val finishedAtMs: Long,
        val rowsInserted: Int,
        val rowsFetched: Int,
    ) : SyncUiState
    data class Failed(val kind: FailureKind, val lastSuccessAtMs: Long?) : SyncUiState
}

enum class FailureKind { Retryable, Format }

val LocalSyncState = compositionLocalOf<SyncUiState> { error("LocalSyncState not provided") }

fun interface SyncActions { fun syncNow() }
val LocalSyncActions = compositionLocalOf<SyncActions> { error("LocalSyncActions not provided") }
