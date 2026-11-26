package com.gimw.arco.desktop

import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdProvider
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * 🔴 凭据直写注入器（**取证/复测专用**，不进运行期路径）。
 *
 * 背景：真机扫码登录成功过一次（用户能进主界面），但 `%APPDATA%\Arco/credential.bin` **从未出现**，
 * 重启即回登录墙 ⇒ 「重启自动登录」（AC-4③）失败。为在**无法配合扫码**的情况下继续复测，
 * 本工具用早年每日探测留下的 `stoken`（`.agent_work/kv_capture/session.json`，寿命 ≥5 天）
 * 驱动 **`AuthManager.login()`**——与扫码流**同一个入口、同一行 `credentialStore.save(record)`**
 * ⇒ 它同時是根因分辨器：
 *   • 注入后 `credential.bin` 出现 ⇒ 存储链路本身没问题，问题在上层（扫码流没走到 save / 走了别的 store）
 *   • 注入后仍不出现（且 login 返回 Success）⇒ 🔴 `save()` 静默不落盘，P0 实锤
 *
 * 用法：
 *   ./gradlew :desktop:run --args="--inject-credential .agent_work/kv_capture/session.json"
 *
 * 🔴 安全：本工具只打印**掩码**值，不打印任何凭据明文；输入文件本身不入库（.gitignore）。
 */
fun runCredentialInjector(jsonPath: String) {
    // 桌面平台环境必须最先装好（与 ArcoApp.onCreate 同语义），否则 filesDir/dataStore 取不到。
    ArcoRuntime.install(DesktopPlatformEnv())
    ArcoLog.i("ArcoInject", "平台=${ArcoRuntime.platform.platformName} filesDir=${ArcoRuntime.platform.filesDirPath()}")

    val f = File(jsonPath)
    if (!f.isFile) {
        ArcoLog.e("ArcoInject", "找不到凭据输入文件：${f.absolutePath}")
        return
    }
    val text = f.readText()
    fun pick(key: String): String? =
        Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(text)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }

    val stoken = pick("stoken")
    val mid = pick("mid")
    val aid = pick("aid")
    val uid = pick("uid")
    val region = pick("region") ?: "cn_gf01"
    if (stoken.isNullOrBlank()) {
        ArcoLog.e("ArcoInject", "输入文件缺少 stoken（应有 stoken/mid/aid/uid/region）")
        return
    }
    ArcoLog.i(
        "ArcoInject",
        "输入：stoken=${mask(stoken)} mid=${mask(mid)} aid=${mask(aid)} uid=${mask(uid)} region=$region",
    )

    // 米游社 stoken cookie 标准形态：stuid=<aid>; stoken=<stoken>; mid=<mid>
    val stokenCookie = buildString {
        if (!aid.isNullOrBlank()) append("stuid=").append(aid).append("; ")
        append("stoken=").append(stoken)
        if (!mid.isNullOrBlank()) append("; mid=").append(mid)
    }

    val auth = AuthManager(
        deviceIdProvider = DeviceIdProvider(),
        credentialStore = CredentialStore(),
        http = AuthHttp(),
    )

    val result = runBlocking {
        auth.login(
            stoken = stoken,
            gameUid = uid,
            accountId = aid,
            region = region,
            stokenCookie = stokenCookie,
        )
    }

    when (result) {
        is com.gimw.arco.data.auth.LoginResult.Success -> {
            ArcoLog.i("ArcoInject", "✅ login 成功：accountKey=${mask(result.accountKey)} uid=${result.uidMasked}")
            ArcoLog.i("ArcoInject", "   ugcToken 到期=${result.ugcTokenExpireAt}")
        }
        is com.gimw.arco.data.auth.LoginResult.Failure -> {
            ArcoLog.e("ArcoInject", "🔴 login 失败：code=${result.code} msg=${result.message}")
        }
    }

    // 🔴 根因判据：文件是否真的落盘
    val target = File(ArcoRuntime.platform.filesDirPath(), "credential.bin")
    if (target.isFile) {
        val size = target.length()
        val bytes = target.readBytes()
        val head = bytes.take(16).joinToString(" ") { "%02x".format(it) }
        val plainish = bytes.toString(Charsets.UTF_8).contains("stoken", ignoreCase = true)
        ArcoLog.i(
            "ArcoInject",
            "📁 credential.bin 已落盘：${size} B  头部(hex)=$head  含明文\"stoken\"=${plainish}",
        )
        ArcoLog.i("ArcoInject", if (plainish) "🔴 密文里含明文敏感串（不应发生）" else "✅ 盘上看不到可读敏感串（DPAPI 密文）")
    } else {
        ArcoLog.e("ArcoInject", "🔴 credential.bin 未落盘 ⇒ P0 实锤：save() 未真正写盘（${target.absolutePath}）")
    }

    // 🔴 **绝不在此处 logout()**：AuthManager.logout() 会删除凭据文件，把刚注入的登录态清掉。
    //    （第一版注入器正是在这里误调了 logout，导致「写成功了但文件又不存在」的假象。）
    ArcoLog.i("ArcoInject", "完成（未 logout，登录态已落盘，重启后应自动登录）")
}

private fun mask(v: String?): String =
    if (v.isNullOrBlank()) "(空)" else if (v.length <= 8) "(短串)" else v.take(4) + "…" + v.takeLast(4) + " len=" + v.length
