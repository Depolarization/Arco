package com.gimw.arco.ui.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gimw.arco.BuildConfig
import com.gimw.arco.R
import com.gimw.arco.data.update.UpdateMirror
import com.gimw.arco.ui.components.ArcoSnackbarHostBottom
import kotlinx.coroutines.launch

// F-C 项7：「没有浏览器」的反馈走 Snackbar，与关于页同口径（AboutScreen.kt）。
// 🔴 SnackbarHost 不能随弹窗卸载：onClose() 之后 showSnackbar 才刚开始挂起，提前 return 会让 host 与 scope 同帧销毁。
@Composable
fun UpdateDialogHost(state: UpdateUiState, onClose: () -> Unit) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val available = state as? UpdateUiState.Available

    Box(modifier = Modifier.fillMaxSize()) {
        if (available != null) {
            AlertDialog(
                onDismissRequest = onClose,
                title = { Text(stringResource(R.string.update_dialog_title)) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = stringResource(
                                R.string.update_dialog_versions,
                                BuildConfig.VERSION_NAME,
                                available.versionName,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val notes = available.releaseNotes
                        if (!notes.isNullOrBlank()) {
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = notes,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.update_dialog_source, available.source ?: "?"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (!openBrowser(context, UpdateMirror.RELEASES_URL)) {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.about_no_browser),
                                    duration = SnackbarDuration.Short,
                                )
                            }
                        }
                        onClose()
                    }) {
                        Text(stringResource(R.string.update_dialog_download))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onClose) {
                        Text(stringResource(R.string.update_dialog_later))
                    }
                },
            )
        }

        ArcoSnackbarHostBottom(snackbarHostState)
    }
}

/**
 * 手动检查的结果对话框（UpToDate / Failed），照 GIGI：结果不走 Snackbar，避免 4s 自动消失错过。
 * Available 不在此处理——由 UpdateDialogHost（AppGate 层）统一呈现。
 */
@Composable
fun UpdateResultDialog(state: UpdateUiState, onClose: () -> Unit) {
    when (state) {
        is UpdateUiState.UpToDate -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.update_result_title)) },
            text = {
                Text(stringResource(R.string.update_result_up_to_date, state.versionName))
            },
            confirmButton = {
                TextButton(onClick = onClose) { Text(stringResource(R.string.action_ok)) }
            },
        )
        is UpdateUiState.Failed -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.update_result_title)) },
            text = { Text(stringResource(R.string.update_result_failed)) },
            confirmButton = {
                TextButton(onClick = onClose) { Text(stringResource(R.string.action_ok)) }
            },
        )
        else -> Unit
    }
}

private fun openBrowser(context: Context, url: String): Boolean = try {
    context.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}
