package com.gimw.arco.ui.update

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
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.data.update.UpdateLink
import com.gimw.arco.data.update.UpdateMirror
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.ui.components.ArcoSnackbarHostBottom
import kotlinx.coroutines.launch

// R11-A：下载地址优先读 update.json 的 links（android 平台、url 非空），缺省回落发布页。
internal fun downloadUrlFor(links: List<UpdateLink>): String =
    links.firstOrNull { it.platform.equals("android", ignoreCase = true) && it.url.isNotBlank() }?.url
        ?: UpdateMirror.RELEASES_URL

// F-C 项7：「没有浏览器」的反馈走 Snackbar，与关于页同口径（AboutScreen.kt）。
// 🔴 SnackbarHost 不能随弹窗卸载：onClose() 之后 showSnackbar 才刚开始挂起，提前 return 会让 host 与 scope 同帧销毁。
@Composable
fun UpdateDialogHost(state: UpdateUiState, onClose: () -> Unit) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val available = state as? UpdateUiState.Available

    Box(modifier = Modifier.fillMaxSize()) {
        if (available != null) {
            // 🔴 2026-11-04：跳浏览器**不等于**已完成更新。
            //    `closeAfter` 由调用方决定：非强制 = 点完就关（用户已看到链接，体验顺）；
            //    强制 = **不关**——否则「点立即更新 → 跳浏览器 → 返回」就能回到旧版继续用，
            //    强制更新形同虚设（用户实测反馈的缺陷）。
            val openDownload: (closeAfter: Boolean) -> Unit = { closeAfter ->
                if (!ArcoRuntime.platform.openUrl(downloadUrlFor(available.links))) {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            // 🔴 W4：文案入 CMP 后，协程（非组合）上下文用 suspend 的 stringResourceCompat，
                            //    原「context.getString(整型 resid)」这条 Android 框架通路已随文案迁入 CMP 而消失。
                            getString(Res.string.about_no_browser),
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
                if (closeAfter) onClose()
            }
            if (available.force) {
                // R11 强制态（计划 §二）：单按钮、无「稍后」、onDismissRequest 空实现——
                // 返回键/遮罩都关不掉，是有意阻断，不是遗漏。
                // 🔴 2026-11-04：正文改为与普通弹窗**同一份 changelog**。旧实现只有一句固定文案
                //    「当前版本已停止服务」，用户既不知道改了什么、也无法判断影响（本次是段位口径变更，
                //    最需要说明），且该文案跨版本复用、信息量恒为零。
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text(stringResource(Res.string.update_force_title)) },
                    text = { UpdateNotes(available) },
                    confirmButton = {
                        TextButton(onClick = { openDownload(false) }) {
                            Text(stringResource(Res.string.update_force_action))
                        }
                    },
                )
            } else {
                AlertDialog(
                    onDismissRequest = onClose,
                    title = { Text(stringResource(Res.string.update_dialog_title)) },
                    text = { UpdateNotes(available) },
                    confirmButton = {
                        TextButton(onClick = { openDownload(true) }) {
                            Text(stringResource(Res.string.update_dialog_download))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = onClose) {
                            Text(stringResource(Res.string.update_dialog_later))
                        }
                    },
                )
            }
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
            title = { Text(stringResource(Res.string.update_result_title)) },
            text = {
                Text(stringResource(Res.string.update_result_up_to_date, state.versionName))
            },
            confirmButton = {
                TextButton(onClick = onClose) { Text(stringResource(Res.string.action_ok)) }
            },
        )
        is UpdateUiState.Failed -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(Res.string.update_result_title)) },
            // 🔴 T3-b：三种失败原因的正文必须分开（当前先复用同一条文案，将来按下面三个键分派）。
            //    标题沿用 update_result_title=「检查更新」，与「检查更新失败」等价口径；未授权改 strings.xml。
            text = {
                Text(
                    when (state.reason) {
                        // TODO(i18n) update_failed_network_body = 网络不可达，请检查网络后重试
                        UpdateFailReason.Network -> stringResource(Res.string.update_result_failed)
                        // TODO(i18n) update_failed_signature_body = 更新信息校验失败，请稍后重试或前往发布页下载
                        UpdateFailReason.Signature -> stringResource(Res.string.update_result_failed)
                        // TODO(i18n) update_failed_nosource_body = 暂时无法获取更新信息，请稍后重试
                        UpdateFailReason.NoSource -> stringResource(Res.string.update_result_failed)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = onClose) { Text(stringResource(Res.string.action_ok)) }
            },
        )
        else -> Unit
    }
}

/**
 * 更新说明：版本号 + 更新日志（changelog）。
 *
 * 🔴 强制 / 非强制**共用同一份**（2026-11-04 修复）：强制态曾只有一句固定文案
 *    「当前版本已停止服务，请更新至最新版本继续使用」，用户既不知道改了什么、也无法判断影响
 *    （本次 1.0.4 是段位口径变更，恰恰最需要说明）；且该文案跨版本复用、信息量恒为零。
 *    强制与否只应决定「能不能稍后」，不决定「给不给说明」。
 */
@Composable
private fun UpdateNotes(available: UpdateUiState.Available) {
    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        Text(
            text = stringResource(
                Res.string.update_dialog_versions,
                ArcoRuntime.platform.versionName,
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
        // 来源（jsDelivr / gh-proxy 等）不对用户展示（用户裁决 2026-10-13）——多源是内部实现细节。
    }
}
