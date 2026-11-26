package com.gimw.arco.ui.screens.my

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gimw.arco.sdk.Grant
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.stringResource

/**
 * 「我的」页**授权管理卡**（报告 §7.1）：列出全部 grant、逐条撤销。
 *
 * 平台注入靠 [com.gimw.arco.sdk.createBrokerAdmin]：Android 给真表，桌面给 null
 * （Windows 通道冻结 ⇒ 本卡整段不渲染，不是渲染一个「空的」）。
 * 数据流刻意朴素：进入组合拉一次、本地撤销后重拉——管理卡没有实时性要求，
 * 而轮询会为「没有人用的列表」付 Keystore 往返。
 */
@Composable
fun BrokerGrantsCard(grants: List<Grant>, onRevoke: (Grant) -> Unit) {
    // 🔴 2026-10-31 用户裁决：只显示「应用名 + 明文 UID」（UID 非隐私）；scope 串删除——
    // 用户对权限分级无感，分级只在授权页的请求说明里知情。
    // 空态由调用方（MyScreen）在 item 槽位级拦下：卡内 return 仍会留 spacedBy 间距。
    SectionCard(title = stringResource(Res.string.broker_section_grants)) {
        grants.forEach { grant ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    // 显示链（2026-11-01 用户裁决 D11）：授权时快照的应用名 → 包名兜底（旧格式行无快照）。
                    Text(
                        grant.labelSnapshot?.takeIf { it.isNotBlank() } ?: grant.callerPackage,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        stringResource(Res.string.account_uid, grant.gameUid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { onRevoke(grant) }) {
                    Text(stringResource(Res.string.broker_grant_revoke))
                }
            }
        }
    }
}
