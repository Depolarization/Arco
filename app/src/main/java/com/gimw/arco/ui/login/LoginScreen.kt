// 扫码登录页（规格 §8.2 的 M0 版）：全屏 Scaffold，非弹窗。
// 与 GIGI LoginScreen 的刻意差异：无「保存二维码」、无服务器/角色选择器、无多角色文案——
// M0 只做 UI 与状态机，二维码由 DemoLoginGateway 定时推进。

package com.gimw.arco.ui.login

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gimw.arco.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    addAccount: Boolean,
    expired: Boolean = false,
    onCancel: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // 首登墙没有上一级，不接管返回键（保持系统默认=退出应用）；叠加层返回=取消添加
    BackHandler(enabled = addAccount) { onCancel?.invoke() }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (addAccount) R.string.account_add else R.string.login_qr_title
                        )
                    )
                },
                navigationIcon = {
                    if (addAccount) {
                        IconButton(onClick = { onCancel?.invoke() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                    }
                },
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (!addAccount) {
                Text(
                    stringResource(R.string.login_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
            }

            if (expired) {
                Text(
                    stringResource(R.string.login_expired_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val qr = state as? LoginUiState.Qr
            val failed = state as? LoginUiState.Failed

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                shape = RoundedCornerShape(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        qr != null -> QrFace(qr, viewModel)
                        // 失败态卡面只报原因（范围说明走按钮下方那一行）
                        failed != null -> Text(
                            stringResource(R.string.login_status_failed, failed.message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        // Checking / Finalizing / LoggedIn（终态一闪）都占位转圈
                        else -> CircularProgressIndicator()
                    }
                }
            }

            OutlinedButton(
                onClick = viewModel::retry,
                modifier = Modifier.fillMaxWidth(),
                enabled = qr != null && !qr.scanned,
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_regenerate))
            }

            Text(
                statusBlockText(state),
                style = MaterialTheme.typography.bodySmall,
                color = if (state is LoginUiState.Failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 码面：位图铺满方形内容区；已扫描时盖半透明 surface 蒙层，明示「已扫、等手机确认」。 */
@Composable
private fun QrFace(qr: LoginUiState.Qr, viewModel: LoginViewModel) {
    // 位图按 payload 缓存：换码才重编码，scanned 翻转不重复跑 ZXing
    val bitmap = remember(qr.qrPayload) { viewModel.encodeQrBitmap(qr.qrPayload) }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.login_qr_image_desc),
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Fit,
        )
        if (qr.scanned) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(R.string.login_qr_scanned_badge),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.login_qr_scanned_confirm),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 按钮下方唯一说明行：状态文字 + 「。」+ 支持范围（失败态只报原因，不再追加范围说明）。 */
@Composable
private fun statusBlockText(state: LoginUiState): String {
    val status = when (state) {
        LoginUiState.Checking -> stringResource(R.string.login_status_generating)
        is LoginUiState.Qr -> stringResource(
            if (state.scanned) R.string.login_status_scanned else R.string.login_status_waiting
        )
        LoginUiState.Finalizing -> stringResource(R.string.login_status_finalizing)
        is LoginUiState.LoggedIn -> stringResource(R.string.login_status_success)
        is LoginUiState.Failed -> stringResource(R.string.login_status_failed, state.message)
    }
    return if (state is LoginUiState.Failed) {
        status
    } else {
        status + "。" + stringResource(R.string.login_servers_supported)
    }
}
