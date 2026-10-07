// 「我的」页 · 分区① 账号管理 + 分区② 数据同步 + 分区③ 赛季（规格 §8.4 / §8.4.0 / §8.4.1）。
// 分区④（偏好）/ 分区⑤（关于）属后续里程碑，本文件不做。
// 🔴 语义硬规则：切换账号点选即切、无二次确认（可逆，本地数据按 gameUid 分区全保留）；
// 登出只删凭据、必须保留本地战绩 ⇒ 二次确认文案写死 logout_confirm_message；
// 「登出」与「删除账号数据」不得同入口。
// 🔴 W-24：昵称未取到时隐藏该行文字，不写「未知用户 / 加载中…」（§8.4.1 禁止）。
package com.gimw.arco.ui.screens.my

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gimw.arco.R
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.window.seasonCoversToday
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.ui.components.ArcoAvatar
import com.gimw.arco.ui.login.ArcoAccount
import com.gimw.arco.ui.login.LocalAccountActions
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
import java.time.LocalDate

@Composable
fun MyScreen(onManageSeasons: () -> Unit) {
    val accounts = LocalAccounts.current
    val actions = LocalAccountActions.current
    val current = accounts.firstOrNull { it.isCurrent }
    val others = accounts.filterNot { it.isCurrent }
    var logoutTarget by remember { mutableStateOf<ArcoAccount?>(null) }

    // 分区③ 只要「数量 + 当前赛季名」，就地轻量收集，不为它单独建页级 ViewModel
    val context = LocalContext.current
    val seasons = remember(context) { LocalRepository(context.applicationContext).observeSeasons() }
        .collectAsStateWithLifecycle(initialValue = emptyList()).value

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                stringResource(R.string.my_section_account),
                style = MaterialTheme.typography.titleMedium,
            )
        }

        if (current != null) {
            item {
                CurrentAccountCard(current)
            }
        }

        items(others, key = { it.gameUid }) { account ->
            OtherAccountRow(
                account = account,
                onSwitch = { actions.switchAccount(account.gameUid) },
                onAskLogout = { logoutTarget = account },
            )
        }

        item {
            OutlinedButton(
                onClick = { actions.addAccount() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.PersonAdd, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.account_add))
            }
        }

        item {
            Spacer(Modifier.padding(top = 8.dp))
            Text(
                stringResource(R.string.my_section_sync),
                style = MaterialTheme.typography.titleMedium,
            )
        }

        item {
            SyncSection()
        }

        item {
            Spacer(Modifier.padding(top = 8.dp))
            Text(
                stringResource(R.string.my_section_season),
                style = MaterialTheme.typography.titleMedium,
            )
        }

        item {
            SeasonSection(seasons = seasons, onManageSeasons = onManageSeasons)
        }
    }

    val target = logoutTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { logoutTarget = null },
            title = { Text(stringResource(R.string.logout_confirm_title)) },
            text = { Text(stringResource(R.string.logout_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    actions.logout(target.gameUid)
                    logoutTarget = null
                }) {
                    Text(stringResource(R.string.logout_confirm_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { logoutTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun CurrentAccountCard(account: ArcoAccount) {
    Card(shape = RoundedCornerShape(12.dp)) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArcoAvatar(account.avatarType, account.avatarThumbKey, size = 56.dp)
            Column {
                account.nickname?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    stringResource(R.string.account_uid, account.gameUid),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.account_current),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

// 其余账号（含 loggedIn=false）：点选一律 switchAccount；未登录账号的重登由 GateViewModel 负责。
@Composable
private fun OtherAccountRow(
    account: ArcoAccount,
    onSwitch: () -> Unit,
    onAskLogout: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSwitch)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArcoAvatar(account.avatarType, account.avatarThumbKey, size = 40.dp)
        Column(modifier = Modifier.weight(1f)) {
            account.nickname?.takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge)
            }
            Text(
                stringResource(R.string.account_uid, account.gameUid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = null)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.account_menu_logout),
                            textAlign = TextAlign.Start,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onAskLogout()
                    },
                )
            }
        }
    }
}

@Composable
private fun SyncSection() {
    val state = LocalSyncState.current
    val actions = LocalSyncActions.current
    Card(shape = RoundedCornerShape(12.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (state) {
                is SyncUiState.Idle -> {
                    if (state.lastSuccessAtMs == null) {
                        Text(
                            stringResource(R.string.sync_status_never),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Text(
                            stringResource(
                                R.string.sync_last_time_format,
                                formatSyncTime(state.lastSuccessAtMs),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                is SyncUiState.Running -> {
                    Text(
                        stringResource(R.string.sync_running),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                is SyncUiState.Success -> {
                    Text(
                        stringResource(
                            R.string.sync_success_format,
                            state.rowsInserted,
                            state.rowsFetched,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(
                            R.string.sync_last_time_format,
                            formatSyncTime(state.finishedAtMs),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is SyncUiState.Failed -> {
                    Text(
                        stringResource(
                            when (state.kind) {
                                com.gimw.arco.ui.sync.FailureKind.Retryable -> R.string.sync_failed_retry
                                com.gimw.arco.ui.sync.FailureKind.Format -> R.string.sync_failed_format
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    state.lastSuccessAtMs?.let {
                        Text(
                            stringResource(R.string.sync_last_time_format, formatSyncTime(it)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            androidx.compose.material3.Button(
                onClick = { actions.syncNow() },
                modifier = Modifier.fillMaxWidth(),
                enabled = state !is SyncUiState.Running,
            ) {
                Text(stringResource(R.string.sync_button))
            }
        }
    }
}

@Composable
private fun SeasonSection(seasons: List<SeasonEntity>, onManageSeasons: () -> Unit) {
    // §7.2 规则 1 的同一个判据：wholeStart ≤ 今天 ≤ wholeEnd（天粒度）
    val currentSeason = seasons.firstOrNull {
        seasonCoversToday(it.wholeStart, it.wholeEnd, LocalDate.now(ArcoConstants.ZONE))
    }
    Card(shape = RoundedCornerShape(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onManageSeasons)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.season_captured_count, seasons.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    currentSeason?.let { stringResource(R.string.season_current_name, it.name) }
                        ?: stringResource(R.string.season_current_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.season_manage),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun formatSyncTime(ms: Long): String =
    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ArcoConstants.ZONE)
        .format(java.time.Instant.ofEpochMilli(ms))
