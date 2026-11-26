package com.gimw.arco.sdk

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 消费方 SDK 的 **Android 传输层**（报告 §6.1 消费方 AAR 的 androidMain 薄翻译层）。
 * 平台无关的状态机在 [ConsumerCore]；本文件只做 ContentResolver ↔ Map 的翻译。
 *
 * 🔴 authority 抢注防御（静态审查发现 g 的修复）：Arco 缺席时，本机任意应用可声明同名
 * authority + 同名 permission（此时签名权限定义不存在，谁都能自授）投喂**自洽的伪造凭据包**。
 * 所以每次调用前先 `resolveContentProvider` 解出真实提供方：包名必须是中枢、签名必须与**本应用**
 * 同源（同 keystore 立约前提复用）——比对不过一律按「中枢缺席」返回 null，绝不把响应交给内核。
 */
class ContentProviderBrokerTransport(private val context: Context) : BrokerTransport {

    override suspend fun call(method: String, request: Map<String, String>): Map<String, String>? =
        withContext(Dispatchers.IO) {
            val authority = BrokerContract.AUTHORITY_OFFICIAL
            if (!isGenuineBrokerProvider(authority)) return@withContext null
            val uri: Uri = Uri.parse("content://" + authority)
            val response = try {
                context.contentResolver.call(uri, method, null, request.toBundle())
            } catch (e: IllegalArgumentException) {
                // authority 不存在（没装 Arco）。
                null
            } catch (e: SecurityException) {
                // 权限被拒（不同签名）——对消费方与「缺席」同路：只能提示装/启动正式 Arco。
                null
            } catch (e: IllegalStateException) {
                null
            }?.toProtocolMap() ?: return@withContext null

            // 响应协议版本必须回显一致（ok=1 而版本不对 = 有人在中间说不认识的话）。
            if (response[BrokerContract.KEY_OK] == "1" &&
                response[BrokerContract.KEY_VERSION] != BrokerContract.PROTOCOL_VERSION
            ) {
                null
            } else {
                response
            }
        }

    /** authority 的真实提供方必须是中枢包名 + 与本应用同一签名。任何一步拿不到 ⇒ false（默认拒）。 */
    private fun isGenuineBrokerProvider(authority: String): Boolean {
        return try {
            val pm = context.packageManager
            val provider = pm.resolveContentProvider(authority, 0) ?: return false
            if (provider.packageName != BrokerContract.BROKER_PACKAGE) return false
            // 与中枢侧同口径：checkSignatures 不受包可见性过滤（消费方清单只 declares <queries>
            // 到中枢，反向不可见），也绕开 ByteArray 引用相等的坑。
            pm.checkSignatures(context.packageName, provider.packageName) ==
                android.content.pm.PackageManager.SIGNATURE_MATCH
        } catch (e: Exception) {
            false
        }
    }
}

/** 消费方发给授权页的一行输入。除 requestId 外全部是**展示用**的副本；授权页以中枢内存里的 pending 为准。 */
data class BrokerConsentInput(
    val requestId: String,
    val scopes: List<Scope>,
    val preferredUid: String?,
)

/**
 * 拉起中枢授权页的 ActivityResult 契约：入 [BrokerConsentInput]，出一次性 code
 * （用户拒绝/关闭/授权页缺席 ⇒ null）。显式 `setClassName` 防隐式劫持（报告 §4.2）。
 *
 * 🔴 用 [ActivityResultContract] 而不是裸 `startActivityForResult`：消费方宿主可能是
 * Compose 的 `rememberLauncherForActivityResult`，契约形态是两边共同的最低公共面。
 */
class BrokerConsentContract : ActivityResultContract<BrokerConsentInput, String?>() {

    override fun createIntent(context: Context, input: BrokerConsentInput): Intent =
        Intent().apply {
            setClassName(BrokerContract.BROKER_PACKAGE, BrokerContract.CONSENT_ACTIVITY)
            putExtra(BrokerContract.KEY_REQUEST_ID, input.requestId)
            putExtra(BrokerContract.KEY_SCOPES, input.scopes.joinToString(",") { it.wire })
            input.preferredUid?.let { putExtra(BrokerContract.KEY_UID, it) }
        }

    override fun parseResult(resultCode: Int, intent: Intent?): String? {
        if (resultCode != Activity.RESULT_OK) return null
        return intent?.getStringExtra(BrokerContract.KEY_CODE)
    }
}
