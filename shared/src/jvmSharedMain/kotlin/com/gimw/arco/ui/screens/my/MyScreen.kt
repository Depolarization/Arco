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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gimw.arco.data.settings.DEFAULT_CLOUD_SYNC_INTERVAL_DAYS
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.cloud.CloudResultStore
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.sync.CloudSyncInterval
import com.gimw.arco.domain.sync.shouldAllowManualCloudSync
import kotlinx.coroutines.flow.flowOf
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
import com.gimw.arco.ui.login.SyncAge
import com.gimw.arco.ui.login.syncAge
import com.gimw.arco.ui.sync.LocalCloudStatus
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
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
import com.gimw.arco.data.transfer.copyBackupForShare
import com.gimw.arco.data.transfer.rememberBackupExportPicker
import com.gimw.arco.data.transfer.rememberBackupImportPicker
import com.gimw.arco.data.transfer.rememberBackupShare
import com.gimw.arco.platform.ArcoRuntime
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val MyAccountAvatarSize = 48.dp

/** 上次云端同步时刻的展示格式（与赛季页同一口径：上海墙上时间）。 */
private val cloudSyncTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.US)

@Composable
fun MyScreen(
    onAbout: () -> Unit,
) {
    val accounts = LocalAccounts.current
    val actions = LocalAccountActions.current
    val current = accounts.firstOrNull { it.isCurrent }
    var logoutConfirmOpen by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    // 云端上行失败唯一 UI 出口:此前 LocalCloudStatus 全 UI 零消费⇒失败静默。
    // key=atMs ⇒ 同一次失败只弹一次,新的失败(新时刻)会再弹。
    val cloudStatus = LocalCloudStatus.current
    LaunchedEffect(cloudStatus.lastUpload?.atMs) {
        val up = cloudStatus.lastUpload ?: return@LaunchedEffect
        if (up.ok) return@LaunchedEffect
        // 跳过「按设置没走云端」的两种正常态,它们不是失败
        if (up.message == CloudResultStore.MSG_SKIPPED_NEVER ||
            up.message == CloudResultStore.MSG_SKIPPED_NOT_DUE) return@LaunchedEffect
        val text = if (up.code != null) {
            getString(Res.string.cloud_sync_failed_with_code, up.message ?: "", up.code)
        } else {
            getString(Res.string.cloud_sync_failed, up.message ?: "")
        }
        snackbarHostState.showSnackbar(text)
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
            // 🔴 2026-10-16 用户裁决：**暂时隐藏「奇域热度」卡片**（与奇域详情入口同批隐藏，
            //    均不在本版本更新内容内，未来可能再加回）。
            //    ⇒ 只注释掉这一处 item 调用；MyHeatCard()、data/heat/ 数据层、arity_heat 云表
            //       与 heat-sample.yml 每日采样 workflow **全部保留不删**。
            // 🔴 死代码纪律：后续任何「未使用符号」清理，**不得移除 MyHeatCard / data.heat /
            //    createHeatRepository / arco_level_heat / heat-sample.yml 相关内容**——
            //    隐藏 ≠ 废弃。恢复方法 = 取消下面两行注释。
            // item(key = "heat") {
            //     MyHeatCard()
            // }
            item(key = "data") {
                DataCard(snackbarHostState = snackbarHostState)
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
}

/**
 * 「云端同步」分区（规格 §8.5.2 落地）：四档频率 + 上次本地同步 / 上次云同步 + 立即同步。
 *
 * 🔴 这里控的**只有云端那一层**：米哈游网关拉战绩落本地不受它影响，
 * 所以选「永不」只是不再有云备份，App 照常能看战绩。
 */
@Composable
private fun CloudSyncCard(currentUid: String?) {
    val scope = rememberCoroutineScope()
    val prefs = remember { SettingsPreferences() }
    val syncActions = LocalSyncActions.current
    val syncState = LocalSyncState.current

    val storedIntervalDays by prefs.cloudSyncIntervalDays
        .collectAsStateWithLifecycle(initialValue = DEFAULT_CLOUD_SYNC_INTERVAL_DAYS)
    // 🔴 存量归一（用户 2026-10-17 裁决：20 天档下线、改为 1 天档）：
    //    老用户存着 20 ⇒ 不在 OPTIONS 里 ⇒ 不归一的话分段控件一个都不高亮，用户会以为设置坏了。
    val intervalDays = CloudSyncInterval.normalizeIntervalDays(storedIntervalDays)
    val lastCloudFlow = remember(currentUid, prefs) {
        currentUid?.let { prefs.lastCloudSyncAtMs(it) } ?: flowOf(null)
    }
    val lastCloudAtMs by lastCloudFlow.collectAsStateWithLifecycle(initialValue = null)

    // 行A：米哈游层本地落库成功时刻，只随本地同步推进；与行B（云上行）各自独立。
    // Running 期间状态机不携带时刻 ⇒ 留住上一个已知值，避免同步过程中这一行闪成「从未」。
    val lastLocalAtMs = remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(syncState) {
        val atMs = when (val s = syncState) {
            is SyncUiState.Idle -> s.lastSuccessAtMs
            is SyncUiState.Success -> s.finishedAtMs
            is SyncUiState.Failed -> s.lastSuccessAtMs
            is SyncUiState.Running -> null
        }
        if (atMs != null) lastLocalAtMs.value = atMs
    }

    SectionCard(title = stringResource(Res.string.my_section_cloud_sync)) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
        ) {
            Text(stringResource(Res.string.my_cloud_sync_title), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(Res.string.my_cloud_sync_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 四档等权平分；真机 360dp 宽若挤压，按计划降级为列表单选行。
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                val options = CloudSyncInterval.OPTIONS.map { it to cloudSyncIntervalLabel(it) }
                options.forEachIndexed { index, (days, labelRes) ->
                    SegmentedButton(
                        selected = intervalDays == days,
                        onClick = { scope.launch { prefs.setCloudSyncIntervalDays(days) } },
                        shape = SegmentedButtonDefaults.itemShape(index, options.size),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(labelRes))
                    }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = ArcoSpacing.xs))
        if (!CloudSyncInterval.isEnabled(intervalDays)) {
            // 用户裁决：「永不」= 彻底禁用，云端入口整体消失，只留一行说明。
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.my_cloud_sync_never_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            SyncTimeRow(Res.string.my_cloud_sync_last_local, lastLocalAtMs.value)
            SyncTimeRow(Res.string.my_cloud_sync_last_cloud, lastCloudAtMs)
            // 🔴 2026-10-17（用户报「立即同步出加载但无同步无报错」）：Failed 态此前在本卡零呈现 ⇒
            // 同步失败完全静默。补一行错误提示（文案复用既有 sync_failed_retry；时刻行保留上一已知值）。
            if (syncState is SyncUiState.Failed) {
                Text(
                    stringResource(Res.string.sync_failed_retry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = 4.dp),
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = ArcoSpacing.xs))
            val isSyncing = syncState is SyncUiState.Running
            // 限流判据取自 DataStore 持久化的 lastCloudSyncAtMs ⇒ 重启后仍为 disabled；
            // 满一个节流窗口或本轮同步成功写入时刻后才恢复可点。
            val canManualSync = shouldAllowManualCloudSync(
                intervalDays = intervalDays,
                lastCloudAtMs = lastCloudAtMs,
                nowMs = System.currentTimeMillis(),
            )
            val enabled = !isSyncing && canManualSync
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = enabled) { syncActions.syncCloudNow() }
                    .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.my_cloud_sync_now),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    modifier = Modifier.weight(1f),
                )
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/** 频率档位 → 文案键（用户 2026-10-17 裁决：1 / 3 / 7 / 永不；20 天已下线）。 */
private fun cloudSyncIntervalLabel(days: Int): StringResource = when (days) {
    CloudSyncInterval.ONE_DAY -> Res.string.my_cloud_sync_1d
    CloudSyncInterval.THREE_DAYS -> Res.string.my_cloud_sync_3d
    CloudSyncInterval.SEVEN_DAYS -> Res.string.my_cloud_sync_7d
    CloudSyncInterval.NEVER -> Res.string.my_cloud_sync_never
    else -> Res.string.my_cloud_sync_7d
}

/** 左标签、右时刻一行：时刻为空 ⇒ 走既有「从未」口径。 */
@Composable
private fun SyncTimeRow(labelRes: StringResource, atMs: Long?) {
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = ArcoSpacing.lg, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(labelRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            atMs?.let { millis ->
                ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), ArcoConstants.ZONE)
                    .format(cloudSyncTimeFormatter)
            } ?: stringResource(Res.string.my_cloud_sync_never_synced),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
private fun DataCard(snackbarHostState: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    val repo = remember { BackupRepository() }
    // 文件名在点击时定，回调里复用同一名：写出、缓存复制、分享三者对齐
    var backupFileName by remember { mutableStateOf("") }
    var pendingImport by remember { mutableStateOf<Pair<BackupPayload, BackupSummary>?>(null) }
    val share = rememberBackupShare()

    val exportLauncher = rememberBackupExportPicker { handle ->
        scope.launch {
            runCatching {
                val summary = repo.export(handle, ArcoRuntime.platform.versionName)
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
                .onSuccess { pendingImport = it }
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
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(stringResource(Res.string.my_import_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        Res.string.my_import_summary_body,
                        summary.accountCount,
                        summary.matchCount,
                        formatBackupDay(summary.earliestPlayAt),
                        formatBackupDay(summary.latestPlayAt),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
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
                TextButton(onClick = { pendingImport = null }) {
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isCurrent, onClick = onSwitch)
            // 2026-10-17 实测反馈「加了上次同步后略显拥挤」⇒ 行内上下留白 10 → 12dp
            .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArcoAvatar(account.avatarType, account.avatarThumbKey, size = MyAccountAvatarSize)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
            // 昵称 / UID / 上次同步 三行之间给 2dp 呼吸，避免文字贴在一起
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            account.nickname?.takeIf { it.isNotEmpty() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                stringResource(Res.string.account_uid, account.gameUid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 🔴 2026-10-17 用户裁决：**所有账号都显示**（原先 `if (!isCurrent)` 让当前账号永不显示，
            //    而「新增账号」正好会切成当前账号 ⇒ 表现为「新账号没有同步时间」）。
            //    从未同步过则显示「尚未同步」，不留空。
            val relative = when (val age = syncAge(System.currentTimeMillis(), account.lastSyncedAt)) {
                SyncAge.Never -> null
                SyncAge.JustNow -> stringResource(Res.string.account_last_sync_just_now)
                is SyncAge.Minutes -> stringResource(Res.string.account_last_sync_minutes, age.n)
                is SyncAge.Hours -> stringResource(Res.string.account_last_sync_hours, age.n)
                is SyncAge.Days -> stringResource(Res.string.account_last_sync_days, age.n)
            }
            Text(
                if (relative == null) stringResource(Res.string.account_last_sync_never)
                else stringResource(Res.string.account_last_sync, relative),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isCurrent) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = stringResource(Res.string.account_current),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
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
