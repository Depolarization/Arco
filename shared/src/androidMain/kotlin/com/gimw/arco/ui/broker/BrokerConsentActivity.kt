package com.gimw.arco.ui.broker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gimw.arco.sdk.BrokerContract
import com.gimw.arco.sdk.BrokerKit
import com.gimw.arco.sdk.PendingConsent
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.theme.ArcoTheme
import org.jetbrains.compose.resources.stringResource

/**
 * 中枢**授权页**(报告 §7.1;拉起形态):消费方经显式 Intent 拉起,用户完成「选账号 + 同意」。
 *
 * 信任锚只有两处,其余一律不信:
 * 1. `getCallingPackage()`(系统校验)必须与 vault 里 pending 记录的 callerPackage 一致;
 * 2. Intent extras 里**只信 requestId**——scopes/uid 全部回中枢内存里的 pending 读取
 *    (Intent extras 可被构造,但 requestId 只在真发起者的 pending 里存在)。
 *
 * 🔴 「同意」的动作序列 = 先落 grant、再铸码(顺序不可换):铸码后 grant 若缺席,
 * exchange 会如实回 Revoked——BrokerCoreTest 的 15 连失败就是这个契约的教训。
 * 批准动作本体在 [BrokerConsentContent](拉起/扫码两形态共用);本 Activity 只做宿主与回传。
 *
 * launchMode 保持 **standard**(不加 singleTask):startActivityForResult 的回传要求
 * 目标 Activity 在调用方任务栈内,singleTask 会让 resultCode 立即以 CANCELED 回送。
 */
class BrokerConsentActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requestId = intent?.getStringExtra(BrokerContract.KEY_REQUEST_ID)
        val caller = getCallingPackage()

        setContent {
            ArcoTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ConsentRoute(
                        context = this,
                        requestId = requestId,
                        callerPackage = caller,
                        onApproved = { code ->
                            setResult(RESULT_OK, Intent().putExtra(BrokerContract.KEY_CODE, code))
                            finish()
                        },
                        onDismiss = {
                            setResult(RESULT_CANCELED)
                            finish()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConsentRoute(
    context: android.content.Context,
    requestId: String?,
    callerPackage: String?,
    onApproved: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val vault = remember { runCatching { BrokerKit.vault(context) }.getOrNull() }
    var invalid by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingConsent?>(null) }
    var appLabel by remember { mutableStateOf<String?>(null) }
    var accounts by remember { mutableStateOf<List<BrokerKit.ConsentAccount>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(requestId, callerPackage) {
        loaded = false
        if (requestId == null || callerPackage == null || vault == null) {
            invalid = true; loaded = true; return@LaunchedEffect
        }
        val record = vault.pendingOf(requestId)
        if (record == null || record.callerPackage != callerPackage) {
            // 🔴 只说「请求无效」,绝不区分「过期」与「查无」——那是在替攻击者探测 vault。
            invalid = true; loaded = true; return@LaunchedEffect
        }
        pending = record
        appLabel = runCatching {
            val pm = context.packageManager
            pm.getApplicationInfo(callerPackage, 0).loadLabel(pm).toString()
        }.getOrNull() ?: callerPackage
        accounts = runCatching { BrokerKit.consentAccounts(context) }.getOrDefault(emptyList())
        loaded = true
    }

    when {
        !loaded -> Unit
        invalid -> InvalidRequestCard(onDismiss)
        else -> {
            val record = pending ?: return
            BrokerConsentContent(
                context = context,
                record = record,
                appLabel = appLabel,
                accounts = accounts,
                mode = BrokerConsentMode.PULL_UP,
                onDone = { code -> onApproved(code ?: "") },
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun InvalidRequestCard(onDismiss: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(Res.string.broker_consent_invalid), style = MaterialTheme.typography.titleMedium)
        Button(onClick = onDismiss) {
            Text(stringResource(Res.string.broker_consent_deny))
        }
    }
}
