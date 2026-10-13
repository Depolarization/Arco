package com.gimw.arco.ui.update

import androidx.compose.runtime.compositionLocalOf
import com.gimw.arco.data.update.UpdateLink

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object Failed : UpdateUiState
    data class UpToDate(val versionName: String) : UpdateUiState
    data class Available(
        val versionName: String,
        val releaseNotes: String?,
        val links: List<UpdateLink>,
        val source: String? = null,
    ) : UpdateUiState
}

/** 检查已到终态、需要用结果对话框向用户交代（Idle / Checking 不算）。 */
val UpdateUiState.isCheckFinished: Boolean
    get() = this is UpdateUiState.UpToDate || this is UpdateUiState.Available || this is UpdateUiState.Failed

data class UpdateUiActions(
    val checkUpdate: () -> Unit,
    val consumeUpToDate: () -> Unit,
    val consumeFailed: () -> Unit,
)

val LocalUpdateState = compositionLocalOf<UpdateUiState> { UpdateUiState.Idle }
val LocalUpdateActions = compositionLocalOf<UpdateUiActions> { error("UpdateUiActions 未提供") }
