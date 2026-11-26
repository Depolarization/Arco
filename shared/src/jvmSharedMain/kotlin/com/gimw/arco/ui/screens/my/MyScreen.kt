package com.gimw.arco.ui.screens.my

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.data.cloud.formatFailedAgo
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gimw.arco.ui.components.ArcoAvatar
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.ArcoSnackbarHostBottom
import com.gimw.arco.ui.login.ArcoAccount
import com.gimw.arco.ui.login.LocalAccountActions
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.sync.CLOUD_SESSION_STARTED_AT_MS
import com.gimw.arco.ui.sync.CloudFailureBanner
import com.gimw.arco.ui.sync.LocalCloudStatus
import com.gimw.arco.ui.sync.cloudFailureBanner
import com.gimw.arco.ui.sync.shouldAnnounceCloudFailure
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
import java.util.Locale
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.gimw.arco.data.transfer.BACKUP_MIME
import com.gimw.arco.data.transfer.BackupPayload
import com.gimw.arco.data.transfer.BackupRepository
import com.gimw.arco.data.transfer.BackupSummary
import com.gimw.arco.data.transfer.checkImportAccountMatch
import com.gimw.arco.data.transfer.copyBackupForShare
import com.gimw.arco.data.transfer.rememberBackupExportPicker
import com.gimw.arco.data.transfer.rememberBackupImportPicker
import com.gimw.arco.data.transfer.rememberBackupShare
import com.gimw.arco.data.transfer.selectImportAccounts
import com.gimw.arco.platform.ArcoRuntime
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import com.gimw.arco.sdk.createBrokerAdmin
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val MyAccountAvatarSize = 48.dp

@Composable
fun MyScreen(
    onAbout: () -> Unit,
) {
    val accounts = LocalAccounts.current
    val actions = LocalAccountActions.current
    val current = accounts.firstOrNull { it.isCurrent }
    var logoutConfirmOpen by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    // 头像下载工具：弹层保存动作的 Snackbar 要在弹层关闭后发出（见 AvatarToolSheet.hostScope 注释），
    // 故用页面级 scope 而非弹层自己的 rememberCoroutineScope。
    val scope = rememberCoroutineScope()
    var avatarToolOpen by remember { mutableStateOf(false) }
    var avatarSheetUid by remember { mutableStateOf<String?>(null) }
    // 登录SDK授权管理（报告 §7.1）：Android 真表 / 桌面 null（Windows 通道冻结）。
    // grants 在页面级加载：空 ⇒ item 槽位整个不加（卡内 return 仍会留 spacedBy 的 12dp 间距）。
    val brokerAdmin = remember { createBrokerAdmin() }
    var brokerGrants by remember { mutableStateOf<List<com.gimw.arco.sdk.Grant>?>(null) }
    var brokerReloadTick by remember { mutableStateOf(0) }
    LaunchedEffect(brokerAdmin, brokerReloadTick) {
        brokerGrants = brokerAdmin?.grants()
    }

    // 云端上行失败唯一 UI 出口:此前 LocalCloudStatus 全 UI 零消费⇒失败静默。
    // 判定逻辑抽在纯函数 cloudFailureBanner()(可单测,不依赖真实失败)。
    //
    // 🔴 2026-10-19 用户真机复测:「每次切到我的页都弹云端同步失败,网络却是好的」。
    //   根因:lastUpload 是 CloudResultStore.snapshot(uid) 的**持久化旧记录**,失败态跨会话重放,
    //   与本次同步是否成功无关;文案「云端同步失败:云同步失败」还是两层模板套壳,零信息量。
    //   修法:记住「本次会话已提示过的失败 atMs」,同一条失败(同 atMs)只弹一次;
    //   真失败(新 atMs)或换账号仍照常提示。失败态本身改由卡片内常驻状态行承载(见 CloudSyncCard)。
    val cloudStatus = LocalCloudStatus.current
    var lastAnnouncedAtMs by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(cloudStatus.lastUpload?.atMs) {
        val banner = cloudFailureBanner(cloudStatus.lastUpload)
        if (!shouldAnnounceCloudFailure(banner, lastAnnouncedAtMs, CLOUD_SESSION_STARTED_AT_MS)) {
            return@LaunchedEffect
        }
        lastAnnouncedAtMs = (banner as CloudFailureBanner.Show).atMs
        val base = if (banner.code != null) {
            getString(Res.string.cloud_sync_failed_with_code, banner.message, banner.code)
        } else {
            getString(Res.string.cloud_sync_failed, banner.message)
        }
        // T5-UI：带**失败发生时刻**（相对时间），历史失败不被读成当前故障。
        // TODO(i18n) cloud_sync_failed_suffix_at = %1$s · %2$s 前缀拼接改走模板，不再手工 " · "
        val ago = formatFailedAgo(banner.atMs)
        snackbarHostState.showSnackbar(if (ago != null) "$base · $ago" else base)
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
        ) {
            item(key = "accounts") {
                SectionCard(title = stringResource(Res.string.my_section_account)) {
                    accounts.forEach { account ->
                        AccountRow(
                            account = account,
                            isCurrent = account.isCurrent,
                            onSwitch = { actions.switchAccount(account.gameUid) },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = ArcoSpacing.xs))
                    AddAccountRow(onClick = { actions.addAccount() })
                    if (current != null) {
                        LogoutRow(onClick = { logoutConfirmOpen = true })
                    }
                }
            }
            if (brokerAdmin != null && !brokerGrants.isNullOrEmpty()) {
                item(key = "broker_grants") {
                    val admin = brokerAdmin!!
                    BrokerGrantsCard(brokerGrants!!) { grant ->
                        scope.launch {
                            admin.revoke(grant.id)
                            brokerReloadTick++
                        }
                    }
                }
            }
            item(key = "general") {
                val scope = rememberCoroutineScope()
                // 🔴 W5e：平台上下文撤出共享 UI（门槛⑤），设置页工厂走 W5b 的 Any? 容错无参形态（AppGate 先例）。
                val prefs = remember { SettingsPreferences() }
                val boundaryHour by prefs.dayBoundaryHour.collectAsStateWithLifecycle(initialValue = 4)
                SectionCard(title = stringResource(Res.string.my_section_general)) {
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
                    ) {
                        Text(stringResource(Res.string.my_boundary_title), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(Res.string.my_boundary_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // R-05：toggle group 撑满可用宽度，两按钮等权平分。
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        ) {
                            val options = listOf(0 to Res.string.my_boundary_0, 4 to Res.string.my_boundary_4)
                            options.forEachIndexed { index, (hour, labelRes) ->
                                SegmentedButton(
                                    selected = boundaryHour == hour,
                                    onClick = { scope.launch { prefs.setDayBoundaryHour(hour) } },
                                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(labelRes))
                                }
                            }
                        }
                    }
                    // R-06：「忽略完成对局」纯可见性开关；整行点击切换，Switch 自身不接收点击。
                    HorizontalDivider(modifier = Modifier.padding(vertical = ArcoSpacing.xs))
                    val ignoreFinished by prefs.ignoreFinished
                        .collectAsStateWithLifecycle(initialValue = true)
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { scope.launch { prefs.setIgnoreFinished(!ignoreFinished) } }
                            .semantics {
                                role = Role.Switch
                                toggleableState = if (ignoreFinished) ToggleableState.On else ToggleableState.Off
                            }
                            .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(Res.string.my_ignore_finished_title),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                stringResource(Res.string.my_ignore_finished_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = ignoreFinished, onCheckedChange = null)
                    }
                }
            }
            item(key = "cloud_sync") {
                CloudSyncCard(currentUid = current?.gameUid)
            }
            // 🔴 2026-11-03：奇域热度卡片**迁往游玩页**（见 HomeScreen 的 `item(key="heat")`）。
            //    理由：热度是关卡数据，与「我的」页的账号/设置语境不符；游玩页顶部就有时间区间
            //    选择器，热度趋势的横轴要与它对齐 ⇒ 放那里语义连贯。
            //    实现（MyHeatCard / data.heat / arco_level_heat / heat-sample.yml）**一行未删**，
            //    只是消费方换成了 HomeScreen 经 `LocalHeatCard` 注入。
            item(key = "data") {
                DataCard(snackbarHostState = snackbarHostState, currentUid = current?.gameUid)
            }
            // 头像下载工具（「工具」分区，2026-10-25）：数据管理之后、关于之前。
            item(key = "tools") {
                ToolsCard(onAvatarDownload = {
                    // 决策⑤：未登录时卡片照常显示，点击 Snackbar 提示（不隐藏入口）。
                    // 判据 = 没有任一「凭据可用」的账号（loggedIn=false 的 Keystore 坏账号同样查不了）。
                    if (accounts.none { it.loggedIn }) {
                        // 🔴 W4：非组合上下文用 suspend 的 getString，不在组合期预取。
                        scope.launch {
                            snackbarHostState.showSnackbar(getString(Res.string.avatar_need_login))
                        }
                    } else {
                        avatarToolOpen = true
                    }
                })
            }
            item(key = "about") {
                AboutEntryRow(onAbout = onAbout)
            }
        }

        ArcoSnackbarHostBottom(snackbarHostState)
    }

    if (logoutConfirmOpen && current != null) {
        AlertDialog(
            onDismissRequest = { logoutConfirmOpen = false },
            title = { Text(stringResource(Res.string.logout_confirm_title)) },
            text = { Text(stringResource(Res.string.logout_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    logoutConfirmOpen = false
                    actions.logout(current.gameUid)
                }) {
                    Text(stringResource(Res.string.logout_confirm_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { logoutConfirmOpen = false }) {
                    Text(stringResource(Res.string.action_cancel))
                }
            },
        )
    }

    // 头像下载工具：UID 对话框 → 预览弹层两段式（提交即关对话框开弹层）。
    if (avatarToolOpen) {
        AvatarUidDialog(
            onSubmit = { uid ->
                avatarToolOpen = false
                avatarSheetUid = uid
            },
            onClose = { avatarToolOpen = false },
        )
    }
    avatarSheetUid?.let { uid ->
        AvatarToolSheet(
            uid = uid,
            hostScope = scope,
            snackbarHostState = snackbarHostState,
            onDismiss = { avatarSheetUid = null },
        )
    }
}

/**
 * 「云端同步」分区（spec §1.4 重写后）：**只剩一个控件**——「云端备份」开关。
 *
 * 🔴 已删除（spec §1.1「频率概念彻底消失」）：四档分段控件、「立即同步」按钮、1h 手动节流置灰、
 *    「永不」分支提示行。手动出口只剩首页下拉刷新 / 顶栏刷新（走 `SyncActions.syncNow`）。
 *
 * 🔴 本控件只控**云端那一层**：米哈游网关拉战绩落本地不受它影响，
 *    所以关掉备份只是数据不再上云、App 照常能看战绩。
 *
 * 🔴 开关本体即可见性总闸（`SettingsPreferences.cloudBackupEnabled`）；其下方的端外天梯「参与端外天梯」开关
 *    （spec §2.5：备份关 ⇒ 参与强制关且置灰；关备份时补一次下榜 RPC）同属本分区。
 */
@Composable
private fun CloudSyncCard(currentUid: String?) {
    // 🔴 2026-10-19：两个开关**按账号独立**（唯一会随账号不同的设置项）。没有当前账号就不渲染本卡。
    val uid = currentUid ?: return
    val scope = rememberCoroutineScope()
    val prefs = remember { SettingsPreferences() }
    val syncState = LocalSyncState.current

    // 🔴 初值取「本进程上次读到的该账号值」，而不是常量 true —— 否则切号时 flow 重新订阅会先渲染
    //    「开」再跳到真实值，用户看到的就是「开关重新选中」。
    val backupEnabled by prefs.cloudBackupEnabled(uid).collectAsStateWithLifecycle(
        initialValue = prefs.cachedCloudBackupEnabled(uid) ?: true,
    )
    // 上榜开关（spec §2.5）：本地偏好只如实反映「用户选了什么」，与备份的合取在这里做——
    // 备份关 ⇒ 有效值恒为 false 且开关置灰（持久层刻意不揉成一个值，见 SettingsPreferences.ladderVisible）。
    val ladderVisible by prefs.ladderVisible(uid).collectAsStateWithLifecycle(
        initialValue = prefs.cachedLadderVisible(uid) ?: true,
    )
    val ladderEffective = backupEnabled && ladderVisible

    // 🔴 2026-10-19 用户真机复测（bug）：关掉「云端备份」再打开，「参与端外天梯」界面显示为开，
    //    但玩家自己那一行**从榜单里消失了**（实测云侧 `arco_ladder_scores.visible` 停在 0）。
    //    根因：云侧可见性只在**用户亲手拨那个开关**时才写；关备份时被强制下榜（写 0），
    //          再开备份时 `ladderVisible` 偏好仍是 true ⇒ 界面直接显示「开」，**没人把 1 写回去**，
    //          于是「界面说在榜、云端说不在榜」的裂缝会一直留着。
    //    修法：把「云侧应该是什么」收敛成**有效值**这一个来源——有效值一变就发布一次；
    //          `LaunchedEffect` 在首次进入本页时也会跑一次 ⇒ 顺带把历史上已经裂开的状态自愈。
    //    🔴 幂等：服务端是 `UPDATE ... SET visible = $1`，重复发同一个值无副作用。
    // 🔴 2026-10-19 用户指令（Windows 复测后）：**控制状态之前先比对目标值与当前值，相同则不动**。
    //    上一版发布点挂在 `ladderEffective`（由两个偏好 `collectAsStateWithLifecycle(initialValue = true)`
    //    派生）上：切号让本卡片重新求值时，开关会先拿到**常量初值 true**，于是「目标值」是个假值，
    //    真去发了一次 RPC（把别人的上榜状态覆盖成 1/0），回来再纠正 ⇒ 用户看到的就是「重新选中」。
    //    修法：**不再用 UI 状态派生值去发布**，直接收集两路偏好的 `combine`——它的首帧就是真实值，
    //    不存在「常量初值」这一层。跨组合/跨账号的重复去重由 `SyncOrchestrator.setLadderVisibility`
    //    内部的「已成功发布值」缓存兜底（只缓存成功值，失败仍会重试）。
    // 🔴 2026-10-19 修正（串味）：这里必须 `LaunchedEffect(uid)` 而不是 `(Unit)`。
    //    用 Unit 时切号不会重启收集，闭包里捕获的是**旧账号**的 uid ⇒ 旧账号的开关值会被发布到
    //    **当前活跃账号**头上（`setLadderVisibility` 内部按活跃账号取 uid）= 账号数据串味。
    //    另外把 uid 显式传给发布函数，由它再校验一次「仍是我这个账号」才写。
    LaunchedEffect(uid) {
        // 🔴 先与云端对账（跨端一致），再开始发布；否则旧值会先被推上去覆盖另一端的选择。
        SyncOrchestrator.get().reconcileLadderVisibility(uid)
        combine(prefs.cloudBackupEnabled(uid), prefs.ladderVisible(uid)) { backup, ladder -> backup && ladder }
            .collect { effective -> SyncOrchestrator.get().setLadderVisibility(uid, effective) }
    }

    SectionCard(title = stringResource(Res.string.my_section_cloud_sync)) {
        // 🔴 本卡片的高度必须稳定：任何**按条件出现/消失**的内容一律放在卡片最底部，
        //   且**不许用固定高度占位**（会让卡片凭空变高，用户已明确否掉）；防抖在源头做（见下方发布比对闸）。
        // 「云端备份」总闸：整行点击切换，Switch 自身不接收点击（照「忽略完成对局」行范式）。
        // 🔴 下榜 RPC **不写在这里**：它跟着 `ladderEffective` 的变化走（见上面的 LaunchedEffect），
        //    否则「关备份下榜 / 开备份回榜」只有前半段有实现——那正是本次 bug 的来源。
        Row(
            Modifier.fillMaxWidth()
                .clickable {
                    scope.launch { prefs.setCloudBackupEnabled(uid, !backupEnabled) }
                }
                .semantics {
                    role = Role.Switch
                    toggleableState = if (backupEnabled) ToggleableState.On else ToggleableState.Off
                }
                .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.my_cloud_backup_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(
                        if (backupEnabled) Res.string.my_cloud_backup_on_summary
                        else Res.string.my_cloud_backup_off_summary,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = backupEnabled, onCheckedChange = null)
        }

        // 「参与端外天梯」开关（spec §2.5）：云端备份关 ⇒ 强制显示关且置灰不可点；备份开 ⇒ 可点。
        HorizontalDivider(modifier = Modifier.padding(vertical = ArcoSpacing.xs))
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = backupEnabled) {
                    // 只写「用户选了什么」；云侧发布统一由 ladderEffective 的 LaunchedEffect 做。
                    scope.launch { prefs.setLadderVisible(uid, !ladderVisible) }
                }
                .semantics {
                    role = Role.Switch
                    toggleableState = if (ladderEffective) ToggleableState.On else ToggleableState.Off
                }
                .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val muted = !backupEnabled
            // 🔴 2026-10-19 用户真机复测：置灰时**只有标题变淡、描述没变**，读起来像「标题禁用、描述有效」。
            //    标题与描述必须同一档透明度，整行才像一个不可用的整体。
            val mutedAlpha = 0.38f
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.my_ladder_visible_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (muted) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = mutedAlpha)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    stringResource(
                        if (muted) Res.string.my_ladder_blocked_summary
                        else Res.string.my_ladder_visible_summary,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (muted) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = mutedAlpha)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Switch(checked = ladderEffective, onCheckedChange = null, enabled = backupEnabled)
        }

        // 🔴 同步状态行（本卡片最后一行）：
        //   两条失败来源（本机同步 Failed / 云端上行持久化失败）**合并成一条**，只渲染一次 sync_failed_retry，
        //   避免同时出现两行重复文案；cloudBanner.message 非空时沿用既有括号拼接补在行末（不新增字符串资源）。
        //   🔴 2026-10-19 用户复测返工：**不许**用「固定最小高度占位」来防位移 ——
        //      上一版给了一个常驻 `heightIn(min=28.dp)` 的空盒子，结果卡片底部凭空多出 ~36dp 空白，
        //      被用户判为「距底被错误加大」。改为**只在失败时渲染**，恢复原有内边距。
        //      防抖动改在**源头**做：见下方「发布可见性前先比对目标值与上次已发值」。
        // 🔴 备份关闭时不得再展示云端上行失败：该行现在紧跟「参与端外天梯」开关，
        //    用户会把一句「同步失败」读成天梯开关出错（原始客诉即此观感）。
        val cloudBanner = cloudFailureBanner(
            LocalCloudStatus.current.lastUpload.takeIf { backupEnabled },
        )
        val syncFailed = syncState is SyncUiState.Failed
        val cloudFailed = cloudBanner is CloudFailureBanner.Show
        if (syncFailed || cloudFailed) {
            val shower = cloudBanner as? CloudFailureBanner.Show
            val detail = shower?.message?.takeIf { it.isNotBlank() }
            val code = shower?.code
            val head = stringResource(Res.string.sync_failed_retry)
            // T5-UI：云端失败时行尾追加「· <相对时间>」（= 上次同步失败时刻），
            // 陈旧失败不被读成当前故障。纯本地 Failed（无云端记录）不带时间后缀。
            // TODO(i18n) sync_last_failed_at = 上次同步失败 · %1$s
            val ago = shower?.let { formatFailedAgo(it.atMs) }
            Text(
                buildString {
                    append(head)
                    if (detail != null) {
                        append("（")
                        append(detail)
                        if (code != null) append(" #").append(code)
                        append("）")
                    }
                    if (ago != null) {
                        append(" · ")
                        append(ago)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (syncFailed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = 4.dp),
            )
        }
    }
}

/** BackupRepository.export 在本机空库时抛 IOException(此文案)，UI 据此走「无数据」友好文案。 */
private const val BACKUP_NO_DATA_MESSAGE = "本地无数据可导出"

private val backupStampFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
private val backupDayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

/** playAt 沿用工程既有口径为 epoch **秒**（见 domain/time/GameDay.kt），故格式化前 ×1000。 */
private fun formatBackupDay(epochSecond: Long?): String =
    epochSecond?.let { backupDayFormat.format(Date(it * 1000)) } ?: "—"

/**
 * 「数据管理」分区（R4 §6.4）：导出/导入直连仓库层 BackupRepository（签名冻结）。
 * 合并后无需手工刷新——三表都经 Room Flow 发射，首页 / 段位 / 逐局记录自动更新。
 *
 * 🔴 W5e：SAF 选择器、导出写入/导入读取、cacheDir+授权 provider 复制与 ACTION_SEND 分享全部走
 * [com.gimw.arco.data.transfer.BackupFileIo] 契约；三条既有行为（空库友好文案、复制后分享、
 * 复制失败回退直接分享所选句柄）逐字保留，仅平台实现搬到 androidMain。
 */
@Composable
private fun DataCard(
    snackbarHostState: SnackbarHostState,
    // 🔴 2026-10-31 工单 B6：导入账号闸的判据口径 = MyScreen 里喂给 CloudSyncCard 的同一个 current。
    currentUid: String?,
) {
    val scope = rememberCoroutineScope()
    val repo = remember { BackupRepository() }
    // 🔴 2026-10-23：导入账号对应性闸用 —— 账号列表只来自凭据，与「库里有哪些 uid」是两件事。
    val accounts = LocalAccounts.current
    // 文件名在点击时定，回调里复用同一名：写出、缓存复制、分享三者对齐
    var backupFileName by remember { mutableStateOf("") }
    var pendingImport by remember { mutableStateOf<Pair<BackupPayload, BackupSummary>?>(null) }
    // 🔴 2026-10-31 B6 收口：一份多账号备份里被剔除的其它 uid，在确认框里点名，
    //    免得用户把「只导了当前号」读成「我的另一个号数据没了」。
    var pendingImportIgnored by remember { mutableStateOf<List<String>>(emptyList()) }
    val share = rememberBackupShare()

    val exportLauncher = rememberBackupExportPicker { handle ->
        scope.launch {
            runCatching {
                // 🔴 2026-10-25 审计 C1：只导出本机已登录账号——
                //    同玩者缓存行不进备份，否则自产备份会被「未登录 uid 拒绝导入」闸整文件拒绝。
                //    （2026-10-31 B6 后导入闸收窄为「只认当前登录账号」，导出集合保持「已登录全集」不变。）
                val summary = repo.export(
                    handle,
                    ArcoRuntime.platform.versionName,
                    accounts.mapTo(mutableSetOf()) { it.gameUid },
                )
                summary to copyBackupForShare(handle, backupFileName)
            }.onSuccess { (summary, cacheHandle) ->
                // 🔴 W4：文案入 CMP ⇒ 非组合的协程上下文用 suspend 的 compose.resources.getString。
                // W7c 归属裁定：桌面没有 FileProvider+ACTION_SEND ⇒ 导出成功后的动作按平台门控——
                //   Android 仍「分享」(FileProvider)，桌面「打开所在文件夹」(Desktop.open 父目录)。Android 行为逐字不变。
                val actionLabelRes =
                    if (ArcoRuntime.platform.platformName == "windows") Res.string.my_open_folder
                    else Res.string.my_share
                val actionLabel = getString(actionLabelRes)
                // 🔴 带 actionLabel 时 M3 的 duration 默认值 = Indefinite（永不自动消失），必须显式传 Long。
                val result = snackbarHostState.showSnackbar(
                    message = getString(
                        Res.string.my_export_success,
                        summary.accountCount,
                        summary.matchCount,
                    ),
                    actionLabel = actionLabel,
                    withDismissAction = false,
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) share(cacheHandle ?: handle, actionLabel)
            }.onFailure { e ->
                snackbarHostState.showSnackbar(
                    if (e is IOException && e.message == BACKUP_NO_DATA_MESSAGE) {
                        getString(Res.string.my_export_no_data)
                    } else {
                        getString(Res.string.my_export_failed, e.message ?: e.javaClass.simpleName)
                    },
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    val importLauncher = rememberBackupImportPicker { handle ->
        scope.launch {
            runCatching { repo.inspect(handle) }
                .onSuccess { inspected ->
                    val (payload, summary) = inspected
                    // 🔴 2026-10-31 用户裁决（工单 B6）：账号闸口径从「备份 uid ∈ 本机凭据集合」
                    //    收窄为「只认当前登录账号」——多账号机器上前者等于没闸，
                    //    伪造备份只要挂上本机任一号就能骗本人导入、再经下次同步上行到云并扩散。
                    //    未登录（currentUid == null）一律拒绝。判据与 CloudSyncCard 同一个 current。
                    // 🔴 同日的可用性收口（与 2026-10-23「命中即整文件拒绝」的旧口径不同）：
                    //    导出恒把**全部已登录账号**打进一份文件（审计 C1 的既定行为），所以「文件里
                    //    有别的号」是自产备份的常态而非攻击特征——整文件拒绝会让用户在任何一个号上
                    //    都导不回自己的备份（等于废掉备份功能）。改为：**只留当前账号的条目、其余丢弃**，
                    //    并在确认框里点名告知被丢的 uid。安全性质不变（落库的仍只有当前登录 uid）。
                    val uidSet = payload.accounts.mapTo(mutableSetOf()) { it.profile.gameUid }
                    val selection = selectImportAccounts(payload, summary, currentUid)
                    if (selection.accounts.isEmpty()) {
                        // 走到这里 = 文件里没有当前账号的任何数据：未登录 ⇒ 提示扫码登录；
                        // 本机有凭据但不是当前账号 ⇒ 提示切号。
                        val gate = checkImportAccountMatch(uidSet, currentUid, accounts.mapTo(mutableSetOf()) { it.gameUid })
                        // 🔴 两桶都非空时**先说切号**：needSwitch 里的号本机有凭据，切过去就能导，
                        //    是唯一可执行的路径；先报「请扫码登录」会把这条路藏起来（派单审查 A3）。
                        val message = if (gate.needSwitchUids.isNotEmpty()) {
                            getString(Res.string.my_import_need_switch, gate.needSwitchUids.joinToString("、"))
                        } else {
                            getString(Res.string.my_import_need_login, gate.needLoginUids.joinToString("、"))
                        }
                        snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
                        return@onSuccess
                    }
                    pendingImport = payload.copy(accounts = selection.accounts) to selection.summary
                    pendingImportIgnored = selection.ignoredUids
                }
                .onFailure { e ->
                    snackbarHostState.showSnackbar(
                        getString(Res.string.my_import_failed, e.message ?: e.javaClass.simpleName),
                        duration = SnackbarDuration.Short,
                    )
                }
        }
    }

    SectionCard(title = stringResource(Res.string.my_section_data)) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
        ) {
            OutlinedButton(
                onClick = {
                    val fileName = "arco-backup-${backupStampFormat.format(Date())}.arco"
                    backupFileName = fileName
                    exportLauncher(fileName)
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(Res.string.my_export_action)) }
            OutlinedButton(
                onClick = { importLauncher(arrayOf(BACKUP_MIME, "*/*")) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(Res.string.my_import_action)) }
        }
    }

    pendingImport?.let { (payload, summary) ->
        // 🔴 2026-10-31 B6 收口：账号闸只放行「当前登录账号」的条目，同文件其余账号被 selectImportAccounts 丢弃；
        //    丢弃必须点名，否则用户会以为另一个号的数据丢了。
        val ignored = pendingImportIgnored
        fun dismiss() {
            pendingImport = null
            pendingImportIgnored = emptyList()
        }
        AlertDialog(
            onDismissRequest = { dismiss() },
            title = { Text(stringResource(Res.string.my_import_confirm_title)) },
            text = {
                // 🔴 2026-10-31 工单 F2（导入侧）：确认框补两件事——摘要点名 uid（局数/时间跨度原本就有），
                //    以及明示「导入后这批数据会被推上该账号云端」，让用户知道自己正在吞什么、会扩散到哪。
                Column(verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm)) {
                    Text(
                        stringResource(
                            Res.string.my_import_summary_body,
                            // 账号闸已保证只会导入 currentUid 名下的条目 ⇒ uid 直接取 currentUid（与判据同源，不另算）。
                            currentUid ?: "—",
                            summary.matchCount,
                            formatBackupDay(summary.earliestPlayAt),
                            formatBackupDay(summary.latestPlayAt),
                        ),
                    )
                    if (ignored.isNotEmpty()) {
                        Text(
                            stringResource(Res.string.my_import_ignored_notice, ignored.joinToString("、")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        stringResource(Res.string.my_import_upload_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    dismiss()
                    scope.launch {
                        runCatching { repo.merge(payload) }
                            .onSuccess { merged ->
                                snackbarHostState.showSnackbar(
                                    getString(
                                        Res.string.my_import_success,
                                        merged.insertedMatches,
                                        merged.insertedProfiles,
                                    ),
                                    duration = SnackbarDuration.Short,
                                )
                            }
                            .onFailure { e ->
                                snackbarHostState.showSnackbar(
                                    getString(Res.string.my_import_failed, e.message ?: e.javaClass.simpleName),
                                    duration = SnackbarDuration.Short,
                                )
                            }
                    }
                }) { Text(stringResource(Res.string.my_import_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { dismiss() }) {
                    Text(stringResource(Res.string.my_import_cancel))
                }
            },
        )
    }
}

// 🔴 W5e：原 internal 放开为 public —— MyHeatCard（按裁决留在 :app）跨模块同包调用它，
// internal 跨模块不可见（W5a 坑 1 五度再现）。
@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(ArcoShapes.card),
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = 8.dp),
            )
            content()
        }
    }
}

@Composable
private fun AccountRow(
    account: ArcoAccount,
    isCurrent: Boolean,
    onSwitch: () -> Unit,
) {
    // 🔴 T1-c（2026-10-22）：`loggedIn=false` = 密文在盘上但这次读不出来（Keystore 密钥丢失/损坏）。
    //    这类账号**必须留在列表里**（数据层已保证），并且要一眼看出来是「要重登」而不是正常账号。
    //    点击照旧走 switchAccount ⇒ AppGate 会置 reactivateUid 引导重新扫码，**绝不删密文**。
    //    文案复用既有 login_expired_notice（「登录已失效，请重新扫码」），不新增用户可见文案。
    val needsRelogin = !account.loggedIn
    // 2026-10-31：行视觉抽到 [AccountCardRow]（与登录SDK授权页共用同一来源），本函数只保留语义。
    AccountCardRow(
        avatarType = account.avatarType,
        avatarThumbKey = account.avatarThumbKey,
        nickname = account.nickname,
        uid = account.gameUid,
        checked = isCurrent && !needsRelogin,
        onClickEnabled = !isCurrent || needsRelogin,
        onClick = onSwitch,
        checkContentDescription = stringResource(Res.string.account_current),
        nicknameDimmed = needsRelogin,
        footer = if (needsRelogin) {
            {
                Text(
                    stringResource(Res.string.login_expired_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        } else null,
    )
}

@Composable
private fun AddAccountRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(Res.string.account_add),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun LogoutRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.Logout,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
        )
        Text(
            stringResource(Res.string.account_menu_logout),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun AboutEntryRow(onAbout: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onAbout),
        shape = RoundedCornerShape(ArcoShapes.card),
    ) {
        Column(modifier = Modifier.padding(ArcoSpacing.lg)) {
            Text(
                stringResource(Res.string.my_about_title),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}
