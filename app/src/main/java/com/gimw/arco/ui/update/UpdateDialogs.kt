package com.gimw.arco.ui.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.gimw.arco.R
import com.gimw.arco.data.update.UpdateMirror
import com.gimw.arco.data.update.UpdateLink
import com.gimw.arco.ui.components.ArcoSpacing
import kotlinx.coroutines.launch

// F-C 项7：「没有浏览器」的反馈走 Snackbar，与关于页同口径（AboutScreen.kt:45-122）。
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
                        val notes = available.releaseNotes
                        if (!notes.isNullOrBlank()) {
                            Text(
                                text = notes,
                                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                },
                confirmButton = {
                    Column(horizontalAlignment = Alignment.End) {
                        val androidLinks = available.links.filter {
                            it.platform.equals("android", ignoreCase = true) && it.url.isNotBlank()
                        }
                        if (androidLinks.isEmpty()) {
                            TextButton(onClick = {
                                if (!openBrowser(context, UpdateMirror.RELEASES_URL)) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.about_no_browser),
                                        )
                                    }
                                }
                                onClose()
                            }) {
                                Text(stringResource(R.string.update_download_page))
                            }
                        } else {
                            androidLinks.forEach { link ->
                                TextButton(onClick = {
                                    if (!openBrowser(context, link.url)) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.about_no_browser),
                                            )
                                        }
                                    }
                                    onClose()
                                }) {
                                    Text(link.label.ifBlank { stringResource(R.string.update_default_link) })
                                }
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onClose) {
                        Text(stringResource(R.string.update_close))
                    }
                },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(ArcoSpacing.lg),
        )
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
