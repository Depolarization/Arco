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
        // 🔴 强制态（R11）：弹窗不可关闭、单按钮「立即更新」；背后界面不可用。
        //   正式包由服务端 force=false 服务 ⇒ 普通「有更新」弹窗（可稍后）。
        val force: Boolean = false,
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
