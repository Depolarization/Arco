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
    ) : UpdateUiState
}

data class UpdateUiActions(
    val checkUpdate: () -> Unit,
    val consumeUpToDate: () -> Unit,
    val consumeFailed: () -> Unit,
)

val LocalUpdateState = compositionLocalOf<UpdateUiState> { UpdateUiState.Idle }
val LocalUpdateActions = compositionLocalOf<UpdateUiActions> { error("UpdateUiActions 未提供") }
