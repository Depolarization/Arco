// 头像下载 · 预览弹层（照 GIGI CardCoverSheet 蓝本：toggle + 保存按钮 + 预览区三态）。
//
// 布局约束（蓝本注释照搬）：ModalBottomSheet 半屏时只有内容上部落在屏内，
// 所以「toggle + 保存」留在固定块，预览区在下。
//
// 两条通道（§4）：千星奇域 = 既有 creator/home_info + avatarFullKey 拼官方 CDN（零新增数据层）；
// 大世界 = 赛事域 WorldAvatarClient。单通道不兜底：查不到就出「未找到」，不引入 Enka。
//
// 🔴 预览不用 RemoteAvatarImage：它的三态兜底会把加载失败显示成占位图，
//    工具必须区分「查到/查不到」⇒ 字节现取 + decodeImageBytes 本地解码。
package com.gimw.arco.ui.screens.my

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gimw.arco.data.avatar.WorldAvatarClient
import com.gimw.arco.data.avatar.WorldAvatarOutcome
import com.gimw.arco.data.avatar.downloadAvatarImageBytes
import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdProvider
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.album.AVATAR_FILE_PREFIX
import com.gimw.arco.ui.album.avatarFileExt
import com.gimw.arco.ui.album.avatarSaveBaseName
import com.gimw.arco.ui.album.decodeImageBytes
import com.gimw.arco.ui.album.openAlbumFolder
import com.gimw.arco.ui.album.saveImageBytesToAlbum
import com.gimw.arco.ui.components.ArcoSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val AvatarPreviewSize = 160.dp

/** 预览通道。默认千星奇域（用户裁决④）。 */
internal enum class AvatarTab(val notFoundRes: org.jetbrains.compose.resources.StringResource) {
    Qixing(Res.string.avatar_not_found_qixing),
    World(Res.string.avatar_not_found_world),
}

/** 弹层加载态：加载中 / 未找到（含一切失败，按通道出文案+重试）/ 预览就绪。 */
private sealed interface AvatarLoadState {
    data object Loading : AvatarLoadState
    data object NotFound : AvatarLoadState
    data class Preview(
        val nickname: String?,
        val imageBytes: ByteArray,
        val bitmap: ImageBitmap,
    ) : AvatarLoadState
}

/**
 * @param hostScope **弹层宿主**（MyScreen）的协程作用域。保存动作的 Snackbar 必须在弹层
 *   关闭**之后**显示（ModalBottomSheet 是独立窗口层，宿主 snackbar 会被它整个盖住 —— GIGI
 *   蓝本同款结论）；而弹层一关，本 composable 连同它的 rememberCoroutineScope 一起离开组合，
 *   用弹层自己的 scope 发 Snackbar 会被取消 ⇒ 必须借用宿主 scope。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AvatarToolSheet(
    uid: String,
    hostScope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(AvatarTab.Qixing) }
    var attempt by remember { mutableStateOf(0) }
    // 🔴 2026-10-26：按 tab 缓存终态（Preview/NotFound）——同一查询里已加载过的通道切回来
    //    不再转圈、不再重发请求；重试（attempt+1）先移除当前 tab 的缓存以强制重载；
    //    被取消的加载不写缓存。作用域挂在 uid 上：换人/关弹层再查 = 新查询，缓存整体作废。
    var states by remember(uid) { mutableStateOf<Map<AvatarTab, AvatarLoadState>>(emptyMap()) }
    val state = states[tab] ?: AvatarLoadState.Loading

    // 构造范式照 GateViewModel（多实例共存是既有设计，recordCache 会校验活跃键）。
    val http = remember { AuthHttp() }
    val worldClient = remember {
        val auth = AuthManager(
            deviceIdProvider = DeviceIdProvider(),
            credentialStore = CredentialStore(),
            http = AuthHttp(),
        )
        WorldAvatarClient(credential = { auth.creatorCallCredential() }, http = http)
    }

    // 切 tab / 点重试（attempt+1）都触发本效应；缓存命中时直接返回，不进 Loading。
    LaunchedEffect(uid, tab, attempt) {
        if (states[tab] != null) return@LaunchedEffect
        // 🔴 非数字 uid 走 NotFound、不抛 NumberFormatException：「我的」页入口的 uid 已由
        //    AvatarUidDialog 校验过 9 位数字，但记录页/天梯页把库里·云端的 gameUid 直接递进来，
        //    调用方无法保证都可转 Long ⇒ 自校验，最坏只渲染「找不到」。
        val numericUid = uid.toLongOrNull()
        if (numericUid == null) {
            states = states + (tab to AvatarLoadState.NotFound)
            return@LaunchedEffect
        }
        val result = when (tab) {
            AvatarTab.Qixing -> loadQixingAvatar(numericUid, http)
            AvatarTab.World -> mapWorldOutcome(worldClient.fetchAvatar(numericUid))
        }
        // tab 已切走 ⇒ 本协程被取消，走不到这里 ⇒ 被中断的查询不会留下「半截」缓存。
        states = states + (tab to result)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArcoSpacing.lg)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val preview = state as? AvatarLoadState.Preview
                Text(
                    text = preview?.nickname?.takeIf { it.isNotBlank() }
                        ?: stringResource(Res.string.avatar_title_fallback),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(Res.string.records_close),
                    )
                }
            }

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                AvatarTab.entries.forEachIndexed { index, current ->
                    SegmentedButton(
                        selected = tab == current,
                        onClick = { tab = current },
                        shape = SegmentedButtonDefaults.itemShape(index, AvatarTab.entries.size),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            stringResource(
                                if (current == AvatarTab.Qixing) Res.string.avatar_tab_qixing
                                else Res.string.avatar_tab_world
                            )
                        )
                    }
                }
            }

            Button(
                onClick = { saveCurrent(state, uid, hostScope, snackbarHostState, onDismiss) },
                enabled = state is AvatarLoadState.Preview,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            ) {
                Text(stringResource(Res.string.avatar_action_save))
            }

            // 三态预览区（在固定块之下；头像预览不需要滚动）
            when (val current = state) {
                AvatarLoadState.Loading -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
                ) {
                    CircularProgressIndicator()
                    Text(
                        stringResource(Res.string.avatar_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                AvatarLoadState.NotFound -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
                ) {
                    // 单通道不兜底（用户裁决②）：官方查不到（渠道服/未建档/网络失败）统一这句。
                    Text(
                        stringResource(tab.notFoundRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = {
                        states = states - tab
                        attempt += 1
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.padding(end = ArcoSpacing.sm),
                        )
                        Text(stringResource(Res.string.home_action_retry))
                    }
                }

                is AvatarLoadState.Preview -> Box(
                    modifier = Modifier
                        .padding(vertical = 24.dp)
                        .size(AvatarPreviewSize)
                        .clip(CircleShape),
                ) {
                    Image(
                        bitmap = current.bitmap,
                        contentDescription = current.nickname
                            ?: stringResource(Res.string.avatar_title_fallback),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(AvatarPreviewSize),
                    )
                }
            }
        }
    }
}

/** 千星通道：既有 home_info（借同步链路同一客户端）→ avatarFullKey 拼官方 CDN 原图（公开无鉴权）。 */
private suspend fun loadQixingAvatar(uid: Long, http: AuthHttp): AvatarLoadState = try {
    val info = SyncOrchestrator.get().fetchHomeInfo(uid)
    val key = info.avatarFullKey?.takeIf { it.isNotBlank() }
    if (key != null) {
        val bytes = downloadAvatarImageBytes(http, "${ArcoConstants.AVATAR_CDN}/$key")
        val bitmap = decodeImageBytes(bytes) ?: return AvatarLoadState.NotFound
        AvatarLoadState.Preview(info.nickname, bytes, bitmap)
    } else {
        // 🔴 默认男/女/占位头没有 CDN key（用户 2026-10-28 裁决：应允许下载）——
        //    按 §8.4.1 同款映射取**内置占位图**字节（commonMain composeResources，双端同源），
        //    落盘 = 该 PNG 原字节，不做二次编码。
        val resPath = when (info.avatarType) {
            900001 -> "drawable/avatar_placeholder_male.png"
            900002 -> "drawable/avatar_placeholder_female.png"
            else -> "drawable/avatar_placeholder_default.png"
        }
        val bytes = Res.readBytes(resPath)
        val bitmap = decodeImageBytes(bytes) ?: return AvatarLoadState.NotFound
        AvatarLoadState.Preview(info.nickname, bytes, bitmap)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    AvatarLoadState.NotFound
}

/** 大世界通道结果 → 弹层态（NotLoggedIn 理论上到不了这里：入口有登录闸；防御性归入未找到）。 */
private fun mapWorldOutcome(outcome: WorldAvatarOutcome): AvatarLoadState = when (outcome) {
    is WorldAvatarOutcome.Success -> {
        val bitmap = decodeImageBytes(outcome.imageBytes)
            ?: return AvatarLoadState.NotFound
        AvatarLoadState.Preview(outcome.nickname, outcome.imageBytes, bitmap)
    }
    else -> AvatarLoadState.NotFound
}

/**
 * 保存当前预览：先关弹层再发 Snackbar（宿主 snackbar 会被弹层窗口盖住，GIGI 蓝本同款处理），
 * 协程跑在 [hostScope] 里，弹层关闭后仍存活。桌面成功提示带「打开所在文件夹」动作。
 */
private fun saveCurrent(
    state: AvatarLoadState,
    uid: String,
    hostScope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
) {
    val preview = state as? AvatarLoadState.Preview ?: return
    hostScope.launch {
        runCatching {
            saveImageBytesToAlbum(
                preview.imageBytes,
                avatarSaveBaseName(AVATAR_FILE_PREFIX, uid),
                avatarFileExt(preview.imageBytes),
            )
        }.onSuccess { handle ->
            onDismiss()
            if (ArcoRuntime.platform.platformName == "windows") {
                // 带 actionLabel 时 M3 默认 duration=Indefinite，必须显式传 Long（DataCard 同款坑）。
                val result = snackbarHostState.showSnackbar(
                    message = getString(Res.string.avatar_saved_folder),
                    actionLabel = getString(Res.string.my_open_folder),
                    withDismissAction = false,
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed && !openAlbumFolder(handle)) {
                    snackbarHostState.showSnackbar(getString(Res.string.my_open_folder_failed))
                }
            } else {
                snackbarHostState.showSnackbar(
                    getString(Res.string.avatar_saved_album),
                    duration = SnackbarDuration.Short,
                )
            }
        }.onFailure {
            onDismiss()
            snackbarHostState.showSnackbar(
                getString(Res.string.toast_save_failed),
                duration = SnackbarDuration.Short,
            )
        }
    }
}
