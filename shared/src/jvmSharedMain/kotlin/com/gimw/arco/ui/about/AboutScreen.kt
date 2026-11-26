package com.gimw.arco.ui.about

import androidx.compose.foundation.text.ClickableText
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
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

            // ── 应用介绍：定位 + 双版本 + 下载去处（2026-10-20 用户要求）──
            //    🔴 指向 **release 页**而不是直链：硬编码直链会让「不能检查更新的旧版」拿不到新地址，
            //       逐级升级链条断裂；release 页任何版本都能自己找到最新包。
            //    🔴 只给「GitHub Releases 页面」加下划线+主色，且必须让整段**自然流动换行**：
            //       曾用 Row 并列三个 Text，各自独立折行 ⇒ 链接文字被拦腰折断、后半段被挤成右侧窄列（真机复现）。
            //       正解 = 单个 AnnotatedString + ClickableText，链接只是段中一段样式。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Text(
                    text = stringResource(Res.string.about_intro_a),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(ArcoSpacing.xs))
                val introMuted = MaterialTheme.colorScheme.onSurfaceVariant
                val introLink = MaterialTheme.colorScheme.primary
                val introA = stringResource(Res.string.about_intro_platforms_a)
                val introLinkText = stringResource(Res.string.about_intro_download_link)
                val introB = stringResource(Res.string.about_intro_platforms_b)
                val (introText, linkRange) = remember(introA, introLinkText, introB, introMuted, introLink) {
                    val b = AnnotatedString.Builder()
                    b.withStyle(SpanStyle(color = introMuted)) { b.append(introA) }
                    val linkStart = b.length
                    b.withStyle(SpanStyle(color = introLink, textDecoration = TextDecoration.Underline)) {
                        b.append(introLinkText)
                    }
                    val linkEnd = b.length
                    b.withStyle(SpanStyle(color = introMuted)) { b.append(introB) }
                    b.toAnnotatedString() to (linkStart until linkEnd)
                }
                ClickableText(
                    text = introText,
                    style = MaterialTheme.typography.bodySmall,
                    onClick = { offset ->
                        if (offset in linkRange) {
                            ArcoRuntime.platform.openUrl(ArcoConstants.ARCO_RELEASES_URL)
                        }
                    },
                )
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

            // 战绩记录范围（2026-11-04 用户要求）：game_records 真实上限 = 300 条/关卡，
            // 30 天只是外层约束；段位说明的「局限」指向本节。对用户只讲能取到多少，不讲接口细节。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(Res.string.about_records_note_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(Res.string.about_records_note_body),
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

            // 网络要求（2026-10-22 用户批准 D1/D2，待办 T12）：本次客诉的唯一自助入口。
            // 玩家实测解法 = 确认网络（必要时开代理）→ 首页下拉刷新同步一次；文案与客服口径一致。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(Res.string.about_cloud_note_network_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(Res.string.about_cloud_note_network_body),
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

            // 热度数据说明（2026-11-03 用户裁决）：卡片内只放动态摘要，所有常量说明统一落在这里。
            // 三段分别承担：官方口径 / 趋势是本地采样且缺口不补 / 记录起点。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md),
            ) {
                Column {
                    Text(
                        stringResource(Res.string.about_heat_note_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(Res.string.about_heat_note_body),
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
