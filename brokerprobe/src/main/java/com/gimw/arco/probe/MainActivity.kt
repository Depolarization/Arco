package com.gimw.arco.probe

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.security.SecureRandom

/**
 * 独立消费方探针（登录SDK P1 冒烟测试，报告 §9 的「跨应用真实联调」工具）。
 *
 * 用途：在真机上以「未登录的独立应用」身份走完
 * `ping → listAccounts → authorize(+拉起授权页) → exchange → acquire(三种 scope) → revoke`
 * 全链路，与已登录的中枢（正式包 Arco）构成未登录-已登录双态交叉验证。
 *
 * 结果双通道：屏上 TextView + logcat（tag=ArcoProbe），两者同文，方便 adb 与肉眼各自取证。
 * 零依赖：UI 用代码搭（无 XML/res），并发用 Handler+Thread（不引协程库）。
 */
class MainActivity : Activity() {

    private lateinit var logView: TextView
    private val ui = Handler(Looper.getMainLooper())

    // 会话内状态（内存即可：probe 不代表任何真实产品，重装即清零）
    private var lastNonce: String? = null
    private var grantedUid: String? = null
    private val random = SecureRandom()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        fun button(text: String, onClick: () -> Unit) {
            root.addView(Button(this).apply {
                this.text = text
                setOnClickListener { onClick() }
            })
        }
        button("① Ping 中枢") { async { stepPing() } }
        button("② 账号列表(明文 UID)") { async { stepList() } }
        button("③ 授权 ugc+cloud+profile") { async { stepAuthorize("ugc,cloud,profile") } }
        button("④ 取票 ugc") { async { stepAcquire("ugc") } }
        button("⑤ 取票 cloud") { async { stepAcquire("cloud") } }
        button("⑥ 取票 profile") { async { stepAcquire("profile") } }
        button("⑦ 撤销(本应用全部)") { async { stepRevoke() } }
        button("⑧ 授权二维码(存相册)") { async { stepQrAuthorize() } }

        logView = TextView(this).apply {
            textSize = 13f
            setVerticalScrollbarThumbDrawable(null)
        }
        val scroller = ScrollView(this).apply { addView(logView) }
        root.addView(scroller, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))
        setContentView(root)
        log("probe 就绪。先确认已安装正式包 Arco(中枢)，再从①开始。")
    }

    // ---------------------------------------------------------------- 骨架

    /** 全部协议步骤放后台线程（ContentResolver.call 是 binder 同步调用），结果回 UI 线程。 */
    private fun async(step: () -> Unit) {
        Thread {
            try {
                step()
            } catch (e: Exception) {
                log("✗ 异常: ${e.javaClass.simpleName}: ${e.message}")
            }
        }.start()
    }

    private fun log(line: String) {
        Log.i(TAG, line)
        ui.post {
            logView.append(line + "\n")
            // 滚到底（用 post 延迟一帧，等 append 生效）
            (logView.parent as? ScrollView)?.post { (logView.parent as? ScrollView)?.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun call(method: String, request: Map<String, String>): Map<String, String>? {
        val bundle = android.os.Bundle()
        request.forEach { (k, v) -> bundle.putString(k, v) }
        return try {
            val response = contentResolver.call(Uri.parse(Protocol.AUTHORITY), method, null, bundle)
            if (response == null) {
                log("中枢返回 null（$method）⇒ 中枢缺席或未导出")
                null
            } else {
                val map = LinkedHashMap<String, String>()
                for (key in response.keySet()) {
                    val value = response.getString(key) ?: continue
                    map[key] = value
                }
                map
            }
        } catch (e: SecurityException) {
            log("✗ SecurityException（$method）：signature 权限未授予——确认 probe 与 Arco 同 keystore 签名")
            null
        } catch (e: IllegalArgumentException) {
            log("✗ IllegalArgumentException（$method）：authority 不存在——未装正式包 Arco")
            null
        }
    }

    private fun fail(response: Map<String, String>): Boolean {
        if (response[Protocol.KEY_OK] == "1") return false
        log("✗ ${response[Protocol.KEY_ERR]}: ${response[Protocol.KEY_MSG]}")
        return true
    }

    private fun freshNonce(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        val nonce = bytes.joinToString("") { "%02x".format(it) }
        lastNonce = nonce
        return nonce
    }

    // ---------------------------------------------------------------- 步骤

    private fun stepPing() {
        val r = call(Protocol.METHOD_PING, mapOf(Protocol.KEY_VERSION to Protocol.PROTOCOL_VERSION)) ?: return
        if (fail(r)) return
        log("✓ ping ok, 协议版本=${r[Protocol.KEY_VERSION]}")
    }

    private fun stepList() {
        val r = call(Protocol.METHOD_LIST_ACCOUNTS, mapOf(Protocol.KEY_VERSION to Protocol.PROTOCOL_VERSION)) ?: return
        if (fail(r)) return
        val raw = r[Protocol.KEY_ACCOUNTS].orEmpty()
        val accounts = if (raw.isEmpty()) emptyList() else raw.split('|')
        log("✓ 账号 ${accounts.size} 条（complete=${r[Protocol.KEY_ACCOUNTS_COMPLETE]}）：")
        // 2026-10-31 起线格式为明文 uid（原掩码裁决作废）；无违规可查。
        accounts.forEach { log("   · $it") }
    }

    private fun stepAuthorize(scopes: String) {
        val request = mutableMapOf(
            Protocol.KEY_VERSION to Protocol.PROTOCOL_VERSION,
            Protocol.KEY_NONCE to freshNonce(),
            Protocol.KEY_SCOPES to scopes,
        )
        grantedUid?.let { request[Protocol.KEY_UID] = it }
        val r = call(Protocol.METHOD_AUTHORIZE, request) ?: return
        if (fail(r)) return

        if (r[Protocol.KEY_NEEDS_CONSENT] == "1") {
            val requestId = r[Protocol.KEY_REQUEST_ID]
            if (requestId.isNullOrEmpty()) {
                log("🔴 协议违规：needs_consent=1 但没有 request_id（死路）")
                return
            }
            log("→ 需要用户同意，拉起中枢授权页（request=${requestId.take(10)}…）")
            val intent = Intent().apply {
                setClassName(Protocol.BROKER_PACKAGE, Protocol.CONSENT_ACTIVITY)
                putExtra(Protocol.KEY_REQUEST_ID, requestId)
                putExtra(Protocol.KEY_SCOPES, scopes)
                grantedUid?.let { putExtra(Protocol.KEY_UID, it) }
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_CONSENT)
        } else {
            // 已有覆盖 grant ⇒ 静默铸码。
            val code = r[Protocol.KEY_CODE]
            if (code.isNullOrEmpty()) {
                log("🔴 协议违规：静默路径没有 code")
                return
            }
            log("✓ 静默铸码成功（已有授权，未打扰用户），uid=${r[Protocol.KEY_UID]}")
            doExchange(code)
        }
    }

    private fun doExchange(code: String) {
        val nonce = lastNonce
        if (nonce.isNullOrEmpty()) {
            log("✗ 内部错误：nonce 丢失")
            return
        }
        val r = call(Protocol.METHOD_EXCHANGE, mapOf(
            Protocol.KEY_VERSION to Protocol.PROTOCOL_VERSION,
            Protocol.KEY_CODE to code,
            Protocol.KEY_NONCE to nonce,
        )) ?: return
        if (fail(r)) return
        grantedUid = r[Protocol.KEY_UID]
        log("✓ 兑换成功：uid=$grantedUid grant=${r[Protocol.KEY_GRANT_ID]} scopes=${r[Protocol.KEY_SCOPES]}")
        log("   （exchange 只回元数据，票据一律走 acquire——契约核心）")
    }

    private fun stepAcquire(scope: String) {
        val uid = grantedUid
        if (uid.isNullOrEmpty()) {
            log("✗ 还没有授权账号，请先执行③")
            return
        }
        val r = call(Protocol.METHOD_ACQUIRE, mapOf(
            Protocol.KEY_VERSION to Protocol.PROTOCOL_VERSION,
            Protocol.KEY_UID to uid,
            Protocol.KEY_SCOPES to scope,
        )) ?: return
        if (fail(r)) return
        // 🔴 红线自证：凭据明文不进日志，只打形状。
        val token = r[Protocol.KEY_TOKEN]
        log("✓ 取票[$scope] ok: uid=${r[Protocol.KEY_UID]} kind=${r[Protocol.KEY_TOKEN_KIND]} " +
            "token=${if (token.isNullOrEmpty()) "无" else "已设(${token.length}位)"} " +
            "region=${r[Protocol.KEY_REGION]} device=${if (r[Protocol.KEY_DEVICE_ID].isNullOrEmpty()) "无" else "已设"} " +
            "expiresAt=${r[Protocol.KEY_EXPIRES_AT_MS]}")
        if (scope == "ugc" && (r[Protocol.KEY_REGION].isNullOrEmpty() || r[Protocol.KEY_DEVICE_ID].isNullOrEmpty())) {
            log("🔴 契约违规：ugc 四元组缺 region/device_id（拿去打官方必是 -1000433）")
        }
        if (r.keys.any { it.contains("stoken", ignoreCase = true) }) {
            log("🔴 红线违规：凭据包里出现了 stoken 家族字段！")
        }
    }

    private fun stepRevoke() {
        val r = call(Protocol.METHOD_REVOKE, mapOf(Protocol.KEY_VERSION to Protocol.PROTOCOL_VERSION)) ?: return
        if (fail(r)) return
        log("✓ 撤销完成（revoked=${r["revoked"]}），后续 acquire 应当被拒")
        grantedUid = null
    }

    // ---------------------------------------------------------------- 形态 B:授权二维码(存相册)+轮询

    /** 授权二维码内容:前缀+nonce(与中枢 ScanContentRouter 的格式约定逐字一致)。 */
    private fun qrContent(nonce: String): String = "arco-broker:v1?n=$nonce"

    /**
     * 形态 B:authorize(needs_consent)→ 把 nonce 画成二维码存入公共相册 → 轮询 authorize
     * (同 nonce 幂等;中枢侧被扫码同意后,轮询直接拿到 code)→ 兑换。轮询上限 = pending TTL(5min)。
     */
    private fun stepQrAuthorize() {
        val nonce = freshNonce()
        val request = mapOf(
            Protocol.KEY_VERSION to Protocol.PROTOCOL_VERSION,
            Protocol.KEY_NONCE to nonce,
            Protocol.KEY_SCOPES to "ugc,cloud,profile",
        )
        val r = call(Protocol.METHOD_AUTHORIZE, request) ?: return
        if (fail(r)) return
        if (r[Protocol.KEY_NEEDS_CONSENT] != "1") {
            // 中枢若已有覆盖 grant 会静默铸码——直接兑换。
            val code = r[Protocol.KEY_CODE] ?: run { log("🔴 静默路径无 code"); return }
            log("✓ 已有授权,静默铸码(无需扫码)")
            doExchange(code)
            return
        }
        saveQrPng(qrContent(nonce))
        log("→ 授权码已存相册(Pictures/),请在 Arco「我的」页扫码")
        // 轮询:同 nonce 幂等;中枢批准后此调用直接返回 code。
        val deadline = System.currentTimeMillis() + 5 * 60_000L
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(2000)
            val poll = call(Protocol.METHOD_AUTHORIZE, request) ?: return
            if (fail(poll)) return
            val code = poll[Protocol.KEY_CODE]
            if (poll[Protocol.KEY_NEEDS_CONSENT] != "1" && !code.isNullOrEmpty()) {
                grantedUid = poll[Protocol.KEY_UID]
                log("✓ 扫码已同意,轮询取票成功 uid=$grantedUid")
                doExchange(code)
                return
            }
        }
        log("✗ 轮询超时(5min,pending 已过期)")
    }

    /**
     * QR 渲染:probe 刻意零依赖(无 QR 编码库)⇒ 渲染交给冒烟驱动侧
     * (python `qrcode` 库按 logcat 里的完整内容出 PNG 后 push 到相册)。
     * 真实消费方用自己的 QR 渲染库,与本流程无关。
     */
    private fun saveQrPng(content: String) {
        log("QR_CONTENT:$content")
        log("↑ 请由冒烟驱动侧据此生成 PNG 并放入相册(Pictures/),然后继续扫码")
    }

    // ---------------------------------------------------------------- 授权页回传

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_CONSENT) return
        val code = data?.getStringExtra(Protocol.KEY_CODE)
        if (resultCode != RESULT_OK || code.isNullOrEmpty()) {
            log("用户拒绝/关闭了授权页（或授权页缺席）")
            return
        }
        log("✓ 拿到一次性 code（长度=${code.length}），开始兑换")
        async { doExchange(code) }
    }

    companion object {
        private const val TAG = "ArcoProbe"
        private const val REQ_CONSENT = 40001
    }
}
