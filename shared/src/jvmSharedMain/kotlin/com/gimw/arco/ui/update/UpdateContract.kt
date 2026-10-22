package com.gimw.arco.ui.update

import androidx.compose.runtime.compositionLocalOf
import com.gimw.arco.data.update.UpdateLink

/**
 * 检查更新失败的原因（T3-b）：三态对应 [com.gimw.arco.data.update.UpdateResult] 的三个失败分支，
 * 呈现层据此给不同正文 —— 把网络故障说成「没有更新源」是假话，反之也一样。
 */
enum class UpdateFailReason { Network, Signature, NoSource }

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Failed(val reason: UpdateFailReason) : UpdateUiState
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
