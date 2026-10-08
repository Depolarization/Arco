package com.gimw.arco.debug

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import androidx.test.runner.AndroidJUnitRunner
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.StoredCredential
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/**
 * Debug 取证 instrumentation（参照 GIGI DebugCredentialInjector，适配 Arco 凭据模型）。
 *
 * 用途：debug 共存包（com.gimw.arco.debug）与正式包之间转移登录态——
 * 凭据以**目标包自己的 Keystore** 加密落盘，不共享/不迁移密钥：
 * 1. 旧包 `-e action export`：调用旧包自己的 CredentialStore.load() 解密，写 JSON 到
 *    旧包 cacheDir/arco_cred.json（敏感字段 Base64），root 取出；
 * 2. 新包安装后 root 把 JSON 放进新包 cacheDir，`-e action import`：
 *    构造 StoredCredential 调 CredentialStore.save()，由新包 Keystore 自行生成密钥。
 *
 * `-e clear 1`：清除目标包凭据。
 * 🔴 不打印任何凭据内容，回报仅含状态/长度；业务异常折算为 error 结果，不让 instrument 崩。
 * 注入路径在工作线程 finish()（MonitoringInstrumentation 强制主线程校验）。
 */
class DebugCredentialInjector : AndroidJUnitRunner() {

    private var injectMode = false

    override fun onCreate(args: Bundle?) {
        super.onCreate(args)
        val clear = args?.getString(EXTRA_CLEAR)
        val action = args?.getString(EXTRA_ACTION)
        if (clear == null && action == null) return
        injectMode = true
        val appContext = targetContext!!.applicationContext
        val thread = HandlerThread("debug-credential-injector").apply { start() }
        val done = java.util.concurrent.CountDownLatch(1)
        Handler(thread.looper).post {
            try {
                inject(appContext, clear, action)
            } finally {
                done.countDown()
                thread.quitSafely()
            }
        }
        done.await()
    }

    private fun inject(appContext: Context, clear: String?, action: String?) {
        if (clear == "1") {
            runBlocking { CredentialStore(appContext).clear() }
            finish(
                Activity.RESULT_OK,
                Bundle().apply { putString(RESULT_STATUS, "cleared") },
            )
            return
        }
        when (action) {
            "export" -> exportCredential(appContext)
            "import" -> importCredential(appContext)
            else -> finish(
                Activity.RESULT_OK,
                Bundle().apply { putString(RESULT_STATUS, "unknown action") },
            )
        }
    }

    private fun exportCredential(appContext: Context) {
        val bundle = Bundle()
        try {
            val store = CredentialStore(appContext)
            val data = runBlocking {
                val activeKey = store.activeAccountKey()
                activeKey?.let { store.load(it) }
            }
            if (data == null) {
                bundle.putString(RESULT_STATUS, "not_logged_in")
            } else {
                val json = JSONObject()
                    .put("uid", data.gameUid.b64())
                    .put("stoken", data.stoken.b64())
                    .put("loginToken", data.loginToken.b64())
                    .put("ugc", data.ugcToken.b64())
                    .put("ugcExp", data.ugcTokenExpireAt)
                    .put("stExp", data.stokenExpireAt)
                    .put("upd", data.updatedAt)
                    .put("cookie", data.cookieString.b64())
                    .put("aid", data.accountId.b64())
                    .put("sck", data.stokenCookie.b64())
                    .put("region", data.region.b64())
                val out = File(appContext.cacheDir, CRED_FILE)
                out.writeText(json.toString())
                bundle.putString(RESULT_STATUS, "exported")
                bundle.putString(RESULT_PATH, out.absolutePath)
                bundle.putInt(RESULT_LENGTH, json.toString().length)
            }
        } catch (t: Throwable) {
            bundle.putString(RESULT_STATUS, "error: ${t.javaClass.simpleName}: ${t.message}")
        }
        finish(Activity.RESULT_OK, bundle)
    }

    private fun importCredential(appContext: Context) {
        val bundle = Bundle()
        try {
            val source = File(appContext.cacheDir, CRED_FILE)
            if (!source.exists()) {
                bundle.putString(RESULT_STATUS, "missing $CRED_FILE in cacheDir")
                finish(Activity.RESULT_OK, bundle)
                return
            }
            val json = JSONObject(source.readText())
            val uid = json.optString("uid").unb64()
            val stoken = json.optString("stoken").unb64()
            val loginToken = json.optString("loginToken").unb64()
            val ugc = json.optString("ugc").unb64()
            val ugcExp = json.optLong("ugcExp")
            val stExp = json.optLong("stExp")
            val upd = json.optLong("upd")
            val cookie = json.optString("cookie").unb64()
            val aid = json.optString("aid").unb64()
            val sck = json.optString("sck").unb64()
            val region = json.optString("region").unb64()

            val store = CredentialStore(appContext)
            val accountKey = store.accountKeyFor(uid, aid, cookie, loginToken)
            val credential = StoredCredential(
                accountKey = accountKey,
                gameUid = uid,
                stoken = stoken,
                loginToken = loginToken,
                ugcToken = ugc,
                ugcTokenExpireAt = ugcExp,
                stokenExpireAt = stExp,
                updatedAt = upd,
                cookieString = cookie,
                accountId = aid,
                updatedAtElapsedRealtime = 0L,
                stokenCookie = sck,
                region = region,
            )
            runBlocking {
                val saved = store.save(credential)
                check(saved) { "CredentialStore.save 失败" }
                store.setActiveAccount(accountKey)
            }
            bundle.putString(RESULT_STATUS, "imported")
            bundle.putString(RESULT_UID_MASKED, StoredCredential.maskUid(uid))
        } catch (t: Throwable) {
            bundle.putString(RESULT_STATUS, "error: ${t.javaClass.simpleName}: ${t.message}")
        }
        finish(Activity.RESULT_OK, bundle)
    }

    override fun onStart() {
        if (injectMode) return
        super.onStart()
    }

    private companion object {
        const val EXTRA_ACTION = "action"
        const val EXTRA_CLEAR = "clear"
        const val CRED_FILE = "arco_cred.json"
        const val RESULT_STATUS = "status"
        const val RESULT_PATH = "path"
        const val RESULT_LENGTH = "length"
        const val RESULT_UID_MASKED = "uid_masked"
    }
}

/** 敏感串 → Base64（null 序列化成空串，读取侧空串还原为 null）。 */
private fun String?.b64(): String =
    if (this == null) "" else Base64.encodeToString(this.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

private fun String.unb64(): String? =
    if (isEmpty()) null else String(Base64.decode(this, Base64.NO_WRAP), Charsets.UTF_8)
