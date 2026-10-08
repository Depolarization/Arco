package com.gimw.arco.ui.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.gimw.arco.R
import com.gimw.arco.data.update.UpdateMirror
import com.gimw.arco.data.update.UpdateLink

@Composable
fun UpdateDialogHost(state: UpdateUiState, onClose: () -> Unit) {
    val available = state as? UpdateUiState.Available ?: return
    val context = LocalContext.current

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
                        openBrowser(context, UpdateMirror.RELEASES_URL)
                        onClose()
                    }) {
                        Text(stringResource(R.string.update_download_page))
                    }
                } else {
                    androidLinks.forEach { link ->
                        TextButton(onClick = {
                            openBrowser(context, link.url)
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

private fun openBrowser(context: Context, url: String): Boolean = try {
    context.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
    true
} catch (_: ActivityNotFoundException) {
    Toast.makeText(context, R.string.about_no_browser, Toast.LENGTH_SHORT).show()
    false
}
