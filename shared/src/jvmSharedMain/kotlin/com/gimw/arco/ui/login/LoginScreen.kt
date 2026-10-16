// 扫码登录页（规格 §8.2）：全屏 Scaffold，非弹窗。
// R-07：二维码可保存到相册（Pictures/Arco/二维码，强制 PNG），保存/刷新两个等宽 OutlinedButton；
// R-08：登录成功后 VM 静默删除已保存二维码；
// F2 项3.1：下方说明行只留状态文字（「仅限国服（官服）原神账号」尾句删除）；
// F2 项3.2：刷新按钮去左侧图标、文本走 action_regenerate（值已改「刷新」）；
// F2 项3.4：二维码上方两文本互换——顶栏=login_title「Arco」、卡上方=login_qr_title「扫码登录」，key 不变。
// 与 GIGI LoginScreen 的刻意差异：无服务器/角色选择器、无多角色文案。

package com.gimw.arco.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.ArcoSnackbarHost
import kotlinx.coroutines.launch
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.platform.ArcoRuntime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    addAccount: Boolean,
    expired: Boolean = false,
    onCancel: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val saving by viewModel.qrSaving.collectAsStateWithLifecycle()

    // 保存二维码的反馈走本页 Scaffold 的 Snackbar；stringResource 是 @Composable，
    // 🔴 W4：协程里改用 suspend 的 compose.resources.getString（原经 Android 侧资源入口取串的通路已随迁入 CMP 消失）。
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // W7c：桌面「存手机相册」无对等语义 ⇒ 隐藏该动作（见下方操作组）。Android platformName="android"。
    val isDesktop = ArcoRuntime.platform.platformName == "windows"

    // 首登墙没有上一级，不接管返回键（保持系统默认=退出应用）；叠加层返回=取消添加
    OnSystemBack(enabled = addAccount) { onCancel?.invoke() }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        stringResource(
                            // F2 项3.4：非加号态顶栏显示「Arco」（原为「扫码登录」，两文本互换）
                            if (addAccount) Res.string.account_add else Res.string.login_title
                        )
                    )
                },
                navigationIcon = {
                    if (addAccount) {
                        IconButton(onClick = { onCancel?.invoke() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.action_back),
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { ArcoSnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(ArcoSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.xl),
        ) {
            if (!addAccount) {
                Text(
                    // F2 项3.4：与顶栏互换，卡上方显示「扫码登录」
                    stringResource(Res.string.login_qr_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
            }

            if (expired) {
                Text(
                    stringResource(Res.string.login_expired_notice),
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
                    // 🔴 码面上限（仅桌面）：桌面窗口拉宽时这卡会随 fillMaxWidth 变成巨大方块，
                    //    把二维码撑到超出视口（必须上下滚动才能完整显示，手机也没法一次扫全）⇒ 锁定最大边长。
                    //    🔴 只在桌面加此约束：Android 竖屏本就窄，走原 `fillMaxWidth().aspectRatio()` 逐字不变、零回归。
                    .then(if (isDesktop) Modifier.widthIn(max = QR_FACE_MAX_DP) else Modifier)
                    .fillMaxWidth()
                    .aspectRatio(1f),
                shape = RoundedCornerShape(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(ArcoSpacing.lg),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        qr != null -> QrFace(qr, viewModel)
                        // 失败态卡面只报原因（范围说明走按钮下方那一行）
                        failed != null -> Text(
                            stringResource(failed.messageRes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        // Checking / Finalizing / LoggedIn（终态一闪）都占位转圈
                        else -> CircularProgressIndicator()
                    }
                }
            }

            // 操作组：两个等宽 OutlinedButton 横向并列（spacedBy 12dp）。
            Row(
                horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
                modifier = Modifier.fillMaxWidth(),
            ) {
                // 左：保存到相册；保存中转 18dp 进度环。
                // 🔴 W7c 归属裁定：「存手机相册」是 MediaStore 语义，桌面无对等物 ⇒ 桌面**隐藏**该动作
                //   （QrAlbum.desktop 的 save/delete no-op 实现保留以维持 expect/actual 契约可编译）。
                //   Android 侧 isDesktop=false，按钮与行为逐字不变。
                if (!isDesktop) OutlinedButton(
                    enabled = qr != null && !saving,
                    onClick = {
                        scope.launch {
                            val message = when (val outcome = viewModel.saveQrToAlbum()) {
                                is QrSaveOutcome.Success ->
                                    getString(
                                        Res.string.toast_saved_to_album_path,
                                        outcome.albumPath,
                                    )
                                is QrSaveOutcome.Failure -> outcome.message
                            }
                            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(Res.string.login_qr_save))
                }

                // 右：刷新二维码（F2 项3.2：删左侧图标，仅文本「刷新」），enabled 规则与现状一致
                OutlinedButton(
                    onClick = viewModel::retry,
                    modifier = Modifier.weight(1f),
                    // 二维码待扫 / 失败（含过期）态都允许点；已扫待确认、Checking/Finalizing 时禁用。
                    enabled = (qr != null && !qr.scanned) || failed != null,
                ) {
                    Text(stringResource(Res.string.action_regenerate))
                }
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

/**
 * 码面最大边长（dp，**仅桌面生效**）：锁死二维码在宽窗口下的可扫尺寸。
 * 🔴 原实现只用 `fillMaxWidth() + aspectRatio(1f)` ⇒ **窗口越宽，码面方块越大**；
 *    桌面窗口一拉宽就把二维码撑到溢出视口（需上下滚动才能看全、手机扫不全）。
 *    本常量只在桌面（[isDesktop]）通过 `widthIn` 施加；Android 不加此约束、二维码尺寸逐字不变。
 */
private val QR_FACE_MAX_DP = 320.dp

/** 码面：位图铺满方形内容区；已扫描时盖半透明 surface 蒙层，明示「已扫、等手机确认」。 */
@Composable
private fun QrFace(qr: LoginUiState.Qr, viewModel: LoginViewModel) {
    // 位图按 payload 缓存：换码才重编码，scanned 翻转不重复跑 ZXing
    val bitmap = remember(qr.qrPayload) { viewModel.qrImage(qr.qrPayload) }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(Res.string.login_qr_image_desc),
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
                    verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(Res.string.login_qr_scanned_badge),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(Res.string.login_qr_scanned_confirm),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 按钮下方唯一说明行：状态文字（F2 项3.1：「仅限国服…」尾句已删，本行只剩状态本身）。 */
@Composable
private fun statusBlockText(state: LoginUiState): String {
    val status = when (state) {
        LoginUiState.Checking -> stringResource(Res.string.login_status_generating)
        is LoginUiState.Qr -> stringResource(
            if (state.scanned) Res.string.login_status_scanned else Res.string.login_status_waiting
        )
        LoginUiState.Finalizing -> stringResource(Res.string.login_status_finalizing)
        is LoginUiState.LoggedIn -> stringResource(Res.string.login_status_success)
        is LoginUiState.Failed -> stringResource(state.messageRes)
    }
    return status
}
