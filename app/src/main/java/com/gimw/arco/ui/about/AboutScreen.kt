package com.gimw.arco.ui.about

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gimw.arco.BuildConfig
import com.gimw.arco.R
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.ArcoSnackbarHostBottom
import com.gimw.arco.ui.update.LocalUpdateActions
import com.gimw.arco.ui.update.LocalUpdateState
import com.gimw.arco.ui.update.UpdateUiState
import kotlinx.coroutines.launch

private const val ARCO_FEEDBACK_URL = "https://space.bilibili.com/560719483"

@Composable
fun AboutScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val noBrowser = stringResource(R.string.about_no_browser)
    val upToDate = stringResource(R.string.update_up_to_date)
    val checkFailed = stringResource(R.string.about_check_update_failed)
    val updateActions = LocalUpdateActions.current
    val updateState = LocalUpdateState.current

    // 手动检查的结果 → Snackbar。先 consume 再 show，避免状态残留导致重复弹。
    LaunchedEffect(updateState) {
        when (updateState) {
            is UpdateUiState.UpToDate -> {
                updateActions.consumeUpToDate()
                snackbarHostState.showSnackbar(upToDate, duration = SnackbarDuration.Short)
            }
            is UpdateUiState.Failed -> {
                updateActions.consumeFailed()
                snackbarHostState.showSnackbar(checkFailed, duration = SnackbarDuration.Short)
            }
            else -> Unit
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 无外层 padding / 行间距：行波纹与屏幕同宽，内容自 padding（全宽 clickable）
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (!openBrowser(context, ARCO_FEEDBACK_URL)) {
                            scope.launch {
                                snackbarHostState.showSnackbar(noBrowser, duration = SnackbarDuration.Short)
                            }
                        }
                    }
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(R.string.about_author),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.about_dexphase),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { updateActions.checkUpdate() }
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(R.string.about_check_update),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.about_version_only, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 检查期间给一行文字回执，填掉「点击 → 结果」之间的空窗（不引入进度圈）。
                    if (updateState is UpdateUiState.Checking) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.about_checking_update),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 段位推算说明（§11 文案约束）：推算性质 / 官方留存约 30 天 / 「最高」的口径，缺一不可。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(R.string.about_rank_note_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.about_rank_note_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        ArcoSnackbarHostBottom(snackbarHostState)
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
