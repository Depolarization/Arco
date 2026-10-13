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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.annotation.StringRes
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gimw.arco.data.settings.DEFAULT_CLOUD_SYNC_INTERVAL_DAYS
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.sync.CloudSyncInterval
import com.gimw.arco.domain.sync.shouldAllowManualCloudSync
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gimw.arco.R
import com.gimw.arco.ui.components.ArcoAvatar
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.login.ArcoAccount
import com.gimw.arco.ui.login.LocalAccountActions
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(ArcoSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        item(key = "accounts") {
            SectionCard(title = stringResource(R.string.my_section_account)) {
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
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val prefs = remember(context) { SettingsPreferences(context) }
            val boundaryHour by prefs.dayBoundaryHour.collectAsStateWithLifecycle(initialValue = 4)
            SectionCard(title = stringResource(R.string.my_section_general)) {
                Column(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
                ) {
                    Text(stringResource(R.string.my_boundary_title), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.my_boundary_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // R-05：toggle group 撑满可用宽度，两按钮等权平分。
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        val options = listOf(0 to R.string.my_boundary_0, 4 to R.string.my_boundary_4)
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
                            stringResource(R.string.my_ignore_finished_title),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            stringResource(R.string.my_ignore_finished_subtitle),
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
        item(key = "about") {
            AboutEntryRow(onAbout = onAbout)
        }
    }

    if (logoutConfirmOpen && current != null) {
        AlertDialog(
            onDismissRequest = { logoutConfirmOpen = false },
            title = { Text(stringResource(R.string.logout_confirm_title)) },
            text = { Text(stringResource(R.string.logout_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    logoutConfirmOpen = false
                    actions.logout(current.gameUid)
                }) {
                    Text(stringResource(R.string.logout_confirm_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { logoutConfirmOpen = false }) {
                    Text(stringResource(R.string.action_cancel))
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) { SettingsPreferences(context) }
    val syncActions = LocalSyncActions.current
    val syncState = LocalSyncState.current

    val intervalDays by prefs.cloudSyncIntervalDays
        .collectAsStateWithLifecycle(initialValue = DEFAULT_CLOUD_SYNC_INTERVAL_DAYS)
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

    SectionCard(title = stringResource(R.string.my_section_cloud_sync)) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
        ) {
            Text(stringResource(R.string.my_cloud_sync_title), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.my_cloud_sync_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 四档等权平分；真机 360dp 宽若挤压，按计划降级为列表单选行。
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                val options = listOf(
                    CloudSyncInterval.THREE_DAYS to R.string.my_cloud_sync_3d,
                    CloudSyncInterval.SEVEN_DAYS to R.string.my_cloud_sync_7d,
                    CloudSyncInterval.TWENTY_DAYS to R.string.my_cloud_sync_20d,
                    CloudSyncInterval.NEVER to R.string.my_cloud_sync_never,
                )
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
                    stringResource(R.string.my_cloud_sync_never_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            SyncTimeRow(R.string.my_cloud_sync_last_local, lastLocalAtMs.value)
            SyncTimeRow(R.string.my_cloud_sync_last_cloud, lastCloudAtMs)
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
                    stringResource(R.string.my_cloud_sync_now),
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

/** 左标签、右时刻一行：时刻为空 ⇒ 走既有「从未」口径。 */
@Composable
private fun SyncTimeRow(@StringRes labelRes: Int, atMs: Long?) {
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
            } ?: stringResource(R.string.my_cloud_sync_never_synced),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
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
            .padding(horizontal = ArcoSpacing.lg, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArcoAvatar(account.avatarType, account.avatarThumbKey, size = MyAccountAvatarSize)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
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
                stringResource(R.string.account_uid, account.gameUid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isCurrent) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = stringResource(R.string.account_current),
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
            stringResource(R.string.account_add),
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
            stringResource(R.string.account_menu_logout),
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
                stringResource(R.string.my_about_title),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}
