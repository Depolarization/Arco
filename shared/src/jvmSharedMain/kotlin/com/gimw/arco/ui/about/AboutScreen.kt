package com.gimw.arco.ui.about

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.ArcoSnackbarHostBottom
import com.gimw.arco.ui.update.LocalUpdateActions
import com.gimw.arco.ui.update.LocalUpdateState
import com.gimw.arco.ui.update.UpdateResultDialog
import com.gimw.arco.ui.update.UpdateUiState
import com.gimw.arco.ui.update.isCheckFinished
import kotlinx.coroutines.launch

private const val ARCO_FEEDBACK_URL = "https://space.bilibili.com/560719483"

@Composable
fun AboutScreen(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val noBrowser = stringResource(Res.string.about_no_browser)
    val updateActions = LocalUpdateActions.current
    val updateState = LocalUpdateState.current

    // 手动检查的结果 → 对话框（照 GIGI checkRequested/pendingResult）：只有本组合体内出现过 Checking
    // （= 用户在关于页点过）才弹 UpToDate/Failed 结果窗；启动时的自动检查不经过 Checking→观察序列，保持静默。
    // Available 不在此列——由 AppGate 层的 UpdateDialogHost 统一呈现。
    var checkRequested by remember { mutableStateOf(false) }
    var pendingResult by remember { mutableStateOf<UpdateUiState?>(null) }
    LaunchedEffect(updateState) {
        when {
            updateState is UpdateUiState.Checking -> checkRequested = true
            checkRequested && updateState.isCheckFinished -> {
                pendingResult = updateState   // 先存引用再 consume，弹窗数据不会丢
                checkRequested = false
                when (updateState) {
                    is UpdateUiState.UpToDate -> updateActions.consumeUpToDate()
                    is UpdateUiState.Failed -> updateActions.consumeFailed()
                    else -> Unit
                }
            }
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
                        if (!ArcoRuntime.platform.openUrl(ARCO_FEEDBACK_URL)) {
                            scope.launch {
                                snackbarHostState.showSnackbar(noBrowser, duration = SnackbarDuration.Short)
                            }
                        }
                    }
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(Res.string.about_author),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(Res.string.about_dexphase),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = updateState !is UpdateUiState.Checking) { updateActions.checkUpdate() }
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(Res.string.about_check_update),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    // 零抖动：状态槽 Text 节点恒在（空串占位），行高行宽不变；结果经对话框交代。
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(Res.string.about_version_only, ArcoRuntime.platform.versionName),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (updateState is UpdateUiState.Checking) {
                                stringResource(Res.string.about_checking_update)
                            } else {
                                ""
                            },
                            modifier = Modifier.widthIn(min = 64.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }

            // ── 下载新版（2026-10-20 用户要求：提到两版并附下载直链）──
            //    应用内更新走 update.json；这里是**兜底直链**，供更新失败/打不开时手动下载。
            //    链接按实测速度排序（gh-proxy 满速 2.35MB/s > ghfast.top > ghproxy.net；官方直链国内常不通）。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Text(
                    stringResource(Res.string.about_download_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(Res.string.about_download_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(ArcoSpacing.md))
                listOf(
                    Res.string.about_download_android to "android",
                    Res.string.about_download_windows to "windows",
                ).forEach { (labelRes, platform) ->
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = ArcoSpacing.sm),
                    )
                    // 🔴 可点击标识 = 下划线 + 主色（用户要求「下划线+标色文本标识可点击」）。
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
                        ArcoConstants.UPDATE_DOWNLOAD_LINKS[platform].orEmpty().forEach { (label, url) ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                textDecoration = TextDecoration.Underline,
                                modifier = Modifier.clickable { ArcoRuntime.platform.openUrl(url) },
                            )
                        }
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
                        stringResource(Res.string.about_rank_note_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(Res.string.about_rank_note_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(Res.string.about_cloud_note_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(Res.string.about_cloud_note_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 云同步机制补充说明（用户 2026-10-19：把「云同步怎么触发、多账号会不会互相挤掉」讲清楚）。
            // 文案与本节其他说明同风格：titleMedium 标题 + bodySmall 正文，逐段一句话。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(Res.string.about_cloud_note_mechanism_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(Res.string.about_cloud_note_mechanism_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 端外天梯披露（方案 §2.5，用户点名）：分数是客户端自算自报，已结束赛季的榜**可能回溯变动**。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(Res.string.about_ladder_note_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(Res.string.about_ladder_note_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        ArcoSnackbarHostBottom(snackbarHostState)

        pendingResult?.let { state ->
            UpdateResultDialog(state = state, onClose = { pendingResult = null })
        }
    }
}
