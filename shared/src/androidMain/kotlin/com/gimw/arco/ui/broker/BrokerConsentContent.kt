package com.gimw.arco.ui.broker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.gimw.arco.sdk.BrokerKit
import com.gimw.arco.sdk.PendingConsent
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.screens.my.AccountCardRow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** 授权内容的宿主形态:拉起(同意后铸码回传)与扫码(同意后回填批准,消费方轮询取票)。 */
enum class BrokerConsentMode { PULL_UP, SCAN }

/**
 * 授权页与扫码入口**共用**的授权内容(2026-11-01 从 ConsentRoute 抽出):
 * 标题/说明/scope 卡/账号选择(复用我的页账号行)/同意按钮/撤销既有授权。
 *
 * 🔴 批准动作随 [mode] 分流,grant 始终在本组件内落库(与 TTL 复查/双击防线同一处):
 * - [BrokerConsentMode.PULL_UP]:grant → issueCode → [onDone](code) —— 消费方凭 Activity result 拿票。
 * - [BrokerConsentMode.SCAN]:grant → approvePending → [onDone](null) —— 消费方轮询 authorize 取票,
 *   **不在此铸码**(扫码同意后码未出,pending 仍可被轮询命中)。
 */
@Composable
fun BrokerConsentContent(
    context: android.content.Context,
    record: PendingConsent,
    appLabel: String?,
    accounts: List<BrokerKit.ConsentAccount>,
    mode: BrokerConsentMode,
    onDone: (code: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val grants = remember { runCatching { BrokerKit.grants(context) }.getOrNull() }
    var selectedUid by remember(record.requestId) {
        mutableStateOf(
            record.preferredUid
                ?: accounts.singleOrNull()?.uid
                ?: accounts.firstOrNull { it.isCurrent }?.uid,
        )
    }
    val scope = rememberCoroutineScope()
    var approving by remember(record.requestId) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(Res.string.broker_consent_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(Res.string.broker_consent_subtitle, appLabel ?: ""),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                record.scopes.forEach { scopeItem ->
                    Text(scopeLabel(scopeItem), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (accounts.isEmpty()) {
            Text(
                stringResource(Res.string.broker_consent_no_account),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (accounts.size > 1) {
            Text(
                stringResource(Res.string.broker_consent_pick_account),
                style = MaterialTheme.typography.titleSmall,
            )
            accounts.forEach { account ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AccountCardRow(
                        avatarType = account.avatarType,
                        avatarThumbKey = account.avatarThumbKey,
                        nickname = account.nickname,
                        uid = account.uid,
                        checked = account.uid == selectedUid,
                        onClickEnabled = true,
                        onClick = { selectedUid = account.uid },
                        // 对钩语义 = 选中要授权的账号；装饰性标记（行可点即表意），无独立朗读文本。
                        checkContentDescription = null,
                    )
                }
            }
        }

        Button(
            onClick = {
                val uid = selectedUid
                // 🔴 双击防线：挂起期间禁用，否则 grant 合并两次 + 铸两张码。
                if (uid == null || approving) return@Button
                approving = true
                scope.launch {
                    try {
                        val vault = BrokerKit.vault(context)
                        // 🔴 TTL 复查：授权页可能挂超过 5 分钟，pending 过期再铸码就是给死请求发票。
                        val fresh = vault.pendingOf(record.requestId)
                        if (fresh == null) {
                            onDismiss()
                            return@launch
                        }
                        // 先落 grant（顺序见 BrokerConsentActivity KDoc）；应用名快照随授权落库。
                        BrokerKit.grants(context).grant(record.callerPackage, uid, fresh.scopes, appLabel)
                        when (mode) {
                            BrokerConsentMode.PULL_UP -> {
                                val code = vault.issueCode(fresh, uid, fresh.scopes)
                                onDone(code)
                            }
                            BrokerConsentMode.SCAN -> {
                                vault.approvePending(fresh.requestId, uid)
                                onDone(null)
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        // 限额等 fail-closed 异常：回 CANCELED，消费方重走 authorize（进静默路径）。
                        onDismiss()
                    }
                }
            },
            enabled = selectedUid != null && accounts.isNotEmpty() && !approving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(Res.string.broker_consent_allow))
        }

        // 已有授权时的用户出口：当场撤销（与「我的」页管理卡同一条 revoke 链路）。
        if (grants != null && selectedUid != null) {
            val uid = selectedUid
            var existing by remember(uid) { mutableStateOf<com.gimw.arco.sdk.Grant?>(null) }
            LaunchedEffect(uid) {
                existing = uid?.let { grants.find(record.callerPackage, it) }
            }
            if (existing != null) {
                TextButton(
                    onClick = {
                        scope.launch {
                            grants.revoke(existing!!.id)
                            BrokerKit.vault(context).invalidateCodes(record.callerPackage, uid!!)
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(Res.string.broker_consent_revoke_existing))
                }
            }
        }
    }
}

@Composable
internal fun scopeLabel(scope: com.gimw.arco.sdk.Scope): String = when (scope) {
    // creator 在协议 v1 不发放（BrokerCore 全链路拒），列表里理论上不会出现；给 profile 文案兜底。
    com.gimw.arco.sdk.Scope.UGC -> stringResource(Res.string.broker_scope_ugc)
    com.gimw.arco.sdk.Scope.CLOUD -> stringResource(Res.string.broker_scope_cloud)
    com.gimw.arco.sdk.Scope.PROFILE -> stringResource(Res.string.broker_scope_profile)
    com.gimw.arco.sdk.Scope.CREATOR -> stringResource(Res.string.broker_scope_profile)
}
