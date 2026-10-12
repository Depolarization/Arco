package com.gimw.arco.debug

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * Debug 取证 instrumentation（**路径 B · 直写版**，2026-10-12 重写）。
 *
 * 用途不变：debug 共存包（com.gimw.arco.debug）与正式包（com.gimw.arco）之间转移登录态——
 * 凭据以**目标包自己的 Keystore** 加密落盘，不共享/不迁移密钥：
 * 1. 源包 `-e action export`：直读源包自己的 `arco_credentials` prefs + Keystore 解密，
 *    写 JSON 到源包 cacheDir/arco_cred.json（敏感字段 Base64），root 取出；
 * 2. root 把 JSON 放进目标包 cacheDir，`-e action import`：**由本文件自己**生成/复用
 *    Keystore 密钥、加密、写 prefs、置 active_account，全程不调用 app 任何代码；
 * 3. `-e clear 1`：直删目标包凭据（prefs + Keystore）。
 *
 * 回报协议不变：`status`（exported / imported / cleared / not_logged_in / error: …）、
 * `path`、`length`、`uid_masked`；🔴 不打印任何凭据内容，异常折算为 error 结果，不让 shell 端挂起。
 *
 * ─────────────────────────────────────────────────────────────
 * 🔴 为什么是「直写版」（路径 B）——上一版崩溃的根因与当时的错误推理，全部留档
 * ─────────────────────────────────────────────────────────────
 *
 * **旧版（路径 A）形态**：继承框架 `android.app.Instrumentation`（这部分成果保留），
 * 但 export/import/clear 三处都 `runBlocking { CredentialStore(ctx).xxx() }` 调 app 代码。
 *
 * **崩溃实证**（正式版 `am instrument -w -e action import` 必崩，logcat 解码后）：
 * ```
 * BaseContinuationImpl.create throwing stub
 *   ← IntrinsicsKt.createCoroutineUnintercepted
 *   ← app dex g4.y（R8 合并类，含 CancellableKt.startCoroutineCancellable）
 *   ← AbstractCoroutine.start ← runBlocking ← importCredential:194
 * ```
 * 真根因：**release 变体下 androidTest 与 app 是两次独立 R8 运行，applymapping 只同步
 * 类名、不同步方法名**。测试 dex 按「编译期看到的虚拟方法名」发调用，app dex 里
 * `CredentialStore` 的方法已被改名/静态化 ⇒ NoSuchMethodError / IncompatibleClassChangeError；
 * 而 `runBlocking` 把一批协程运行时节拖进来（`g4.y` 这种合并类），撞上的是一个
 * **连类名都不同步成功**的坑。debug 侧不成问题是**因为 debug app 未混淆、方法名原样**——
 * 同一个文件两种命运，正是「跨 dex 调用」风险的最好证据。
 *
 * **当时的错误推理（作废留档，防复发）**：曾依次猜过 ① R8 裁掉注入器类（已证伪：
 * 类在 dex 里，是方法级解析失败）；② MonitoringInstrumentation.waitForIdle 死锁（已证伪：
 * 换框架 Instrumentation 后照崩）；③ 冷启动慢撞启动窗口（已证伪：进程一起来就崩）。
 * 共同教训：**现象在「卡住/挂起」，根因在 dex 符号层**；看 logcat 崩溃栈，不猜。
 *
 * **路径 B 的正题**：注入器**一个 app 类都不调用**——
 * - Keystore：自己 `KeyStore.getInstance("AndroidKeyStore")`，别名/规格与
 *   `CredentialStore` 逐字一致（`arco_credential_<accountKey>`，AES/GCM/NoPadding，256 位）；
 * - prefs：自己 `getSharedPreferences("arco_credentials", MODE_PRIVATE)`，键名
 *   `iv_/ct_/active_account` 逐字一致；
 * - payload：自己编码，键序 `uid/stoken/ticket/ugc/ugc_exp/st_exp/upd/upd_el/ck/aid/sck/rg`
 *   与 `CredentialStore.encodePayload` 逐字一致（见 CredentialStore.kt:282-304）；
 * - accountKey：本地复算 `accountKeyFor`（纯函数，算法见 CredentialStore.kt:58-69）。
 * 导入侧**自校验 = 自己加密后自己解密读回**（ proving 密文可解 + 载荷可解析）；
 * app 能否读由**冷启动后是否保持登录**验收（见 X1-INJECT.md §3.3），instrument 内不依赖 app。
 * ⇒ 跨 dex 符号依赖归零，applymapping 漂移再也打不到这里。**只引框架类**
 * （android.* / java.* / javax.* / org.json），它们不受 app dex 混淆影响。
 *
 * ─────────────────────────────────────────────────────────────
 * 🔴 本文件的五条 R8 硬化纪律（全部有实测出处，违反=崩溃）
 * ─────────────────────────────────────────────────────────────
 * 1. 文件 IO 用纯 `java.io`，不用 kotlin.io 的 readText/writeText
 *    （实测 kotlin.io.FilesKt.readText$default 两边同名、app 侧无调用方 ⇒ 被裁 ⇒ instrument 崩）。
 *    String↔ByteArray 转换**保留** kotlin 惯用法（toByteArray(Charset)/String(ByteArray)）——
 *    app 自己大量使用，必然存活（CredentialStore.kt:181 等）。
 * 2. 对象数组不用 for-in，统一下标 while（for-in 引入 kotlin.jvm.internal.ArrayIteratorKt，
 *    app dex 里是死代码 ⇒ NoClassDefFoundError，实测）。
 * 3. 不用 `String.format`——Kotlin 解析成 String.Companion 扩展、引用
 *    kotlin.jvm.internal.StringCompanionObject，app dex 无该类（实测 NoClassDefFoundError）。
 *    十六进制一律手写查表。
 * 4. 不调 app 的**纯函数**（如 accountKeyFor）——R8 会把无实例状态的方法静态化，
 *    测试侧编译期看到 virtual ⇒ IncompatibleClassChangeError（实测）。本地复算。
 * 5. 不调带默认参数的方法（编译成 xxx$default 合成静态方法，app 侧可能无调用方被裁）。
 *    `clear(null)` 显式传参就是这条纪律的产物（CredentialStore.clear(accountKey: String? = null)）。
 * 6. 🔴 **不用任何 Kotlin stdlib 的非内联扩展/顶层函数**（2026-10-12 实测补录）：
 *    `isNullOrBlank()` / `isBlank()` 等编译成对 stdlib 类的**静态方法调用**，app 侧 R8
 *    把该方法在自己调用点内联后**整条删除** ⇒ 测试 dex 引用落空：
 *    `NoSuchMethodError: No static method isBlank(Ljava/lang/CharSequence;)Z in class LC4/q`。
 *    ⚠️ 「app 自己也在用」不构成幸存证据（ CredentialStore.kt:66 就用 isNullOrBlank，照样被删）。
 *    同类侥幸幸存但不许依赖：`toByteArray(Charset)` / `arrayOf` / `Char.code`（内联或恰好保留）。
 *    空白判断一律用本文件 [isBlankJava]（纯 java.lang）；其它需求先问「有没有自实现」。
 */
class DebugCredentialInjector : Instrumentation() {

    override fun onCreate(args: Bundle?) {
        super.onCreate(args)
        val clear = args?.getString(EXTRA_CLEAR)
        val action = args?.getString(EXTRA_ACTION)
        if (clear == null && action == null) return
        // 后台线程干活；主线程保持空闲，让框架流程与 AMS 回报正常进行。
        val thread = HandlerThread("debug-credential-injector").apply { start() }
        Handler(thread.looper).post {
            try {
                inject(targetContext!!.applicationContext, clear, action)
            } catch (t: Throwable) {
                // 兜底：任何异常都折算成 error 结果上报，绝不让 shell 端无限挂起。
                finish(
                    Activity.RESULT_OK,
                    Bundle().apply {
                        putString(RESULT_STATUS, "error: ${describeThrowable(t)}")
                    },
                )
            } finally {
                thread.quitSafely()
            }
        }
    }

    private fun inject(appContext: Context, clear: String?, action: String?) {
        if (clear == "1") {
            clearCredentialDirect(appContext)
            finish(
                Activity.RESULT_OK,
                Bundle().apply { putString(RESULT_STATUS, "cleared") },
            )
            return
        }
        when (action) {
            "export" -> exportCredentialDirect(appContext)
            "import" -> importCredentialDirect(appContext)
            else -> finish(
                Activity.RESULT_OK,
                Bundle().apply { putString(RESULT_STATUS, "unknown action") },
            )
        }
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

    // ================================================================== export（直读）

    /**
     * 直读源包凭据并写导出文件。全程不碰 app 代码：
     * prefs 取 active_account → iv_/ct_ → Keystore 解密 → 解析载荷 → b64 JSON 落 cacheDir。
     *
     * 与旧版（CredentialStore.load()）的语义差异（刻意）：
     * - 读失败**不删**源包条目（旧版 loadLocked 失败会 deleteEntries 自清理）。
     *   取证侧保留现场，清理由 `-e clear 1` 显式执行。
     * - 状态语义保持：未登录 ⇒ `not_logged_in`；密钥没了 ⇒ `keystore_key_missing`；
     *   解密/解析失败 ⇒ `decrypt_failed: …`（不泄露明文）。
     */
    private fun exportCredentialDirect(appContext: Context) {
        val bundle = Bundle()
        try {
            val prefs = credentialPrefs(appContext)
            val accountKey = prefs.getString(PREF_ACTIVE_ACCOUNT, null)
            val ctHex = accountKey?.let { prefs.getString(PREF_CT_PREFIX + it, null) }
            val ivHex = accountKey?.let { prefs.getString(PREF_IV_PREFIX + it, null) }
            // 🔴 空白判断用自实现 isBlankJava，不用 stdlib 的 isNullOrBlank()：
            //    实测 NoSuchMethodError（R8 把 app dex 里该方法内联后删除，isBlank(CharSequence)Z
            //    在 C4/q 中不存在；测试 dex 的引用落空）。见文件头纪律 6。
            if (accountKey == null || ctHex == null || ivHex == null ||
                isBlankJava(ctHex) || isBlankJava(ivHex)
            ) {
                bundle.putString(RESULT_STATUS, "not_logged_in")
                finish(Activity.RESULT_OK, bundle)
                return
            }
            val secretKey = existingKey(accountKey)
            if (secretKey == null) {
                bundle.putString(RESULT_STATUS, "keystore_key_missing")
                finish(Activity.RESULT_OK, bundle)
                return
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey,
                GCMParameterSpec(GCM_TAG_BITS, ivHex.hexToBytes()),
            )
            val plaintext = String(cipher.doFinal(ctHex.hexToBytes()), Charsets.UTF_8)
            val fields = parsePayloadFields(plaintext)
                ?: run {
                    bundle.putString(RESULT_STATUS, "decrypt_failed: payload not parseable")
                    finish(Activity.RESULT_OK, bundle)
                    return
                }
            val json = JSONObject()
                .put("uid", fields.uid.b64())
                .put("stoken", fields.stoken.b64())
                .put("loginToken", fields.loginToken.b64())
                .put("ugc", fields.ugcToken.b64())
                .put("ugcExp", fields.ugcTokenExpireAt)
                .put("stExp", fields.stokenExpireAt)
                .put("upd", fields.updatedAt)
                .put("cookie", fields.cookieString.b64())
                .put("aid", fields.accountId.b64())
                .put("sck", fields.stokenCookie.b64())
                .put("region", fields.region.b64())
            val out = File(appContext.cacheDir, CRED_FILE)
            writeFileUtf8(out, json.toString())
            bundle.putString(RESULT_STATUS, "exported")
            bundle.putString(RESULT_PATH, out.absolutePath)
            bundle.putInt(RESULT_LENGTH, json.toString().length)
        } catch (t: Throwable) {
            bundle.putString(RESULT_STATUS, "error: ${describeThrowable(t)}")
        }
        finish(Activity.RESULT_OK, bundle)
    }

    // ================================================================== import（直写）

    /**
     * 直写目标包凭据（路径 B 的核心）：文件 → 派生 accountKey → 自加密 → prefs → active →
     * **自己解密读回自校验**。与 `CredentialStore` 的对应关系逐字对齐：
     *
     * | 步骤 | CredentialStore（app） | 本函数（测试侧直写） |
     * |---|---|---|
     * | 别名 | `arco_credential_<key>`（:38） | 同（本文件 TOP_ALIAS_PREFIX） |
     * | 规格 | AES/GCM/NoPadding 256 随机 IV 免鉴权（:240-251） | 同（obtainKey） |
     * | 载荷 | encodePayload 键序（:282-304） | 同（encodePayloadDirect） |
     * | 落盘 | iv_/ct_ 一次 commit，再 active 一次 commit（:183-186 / :83） | 同 |
     * | 失败 | 清理残留、返回 false | 同样清理 + error 结果（不写半条） |
     *
     * 🔴 为什么自校验是「自己解自己」而不是调 app 的 load()：app load 是 suspend 方法，
     *    调用它就要 runBlocking ⇒ 回到崩溃老路。自己解自己证明「密文可解 + 载荷可解析」，
     *    而载荷键序/键名与 app 编码器逐字一致 ⇒ app 冷启动读盘必中（另有端到端验收兜底）。
     */
    private fun importCredentialDirect(appContext: Context) {
        val bundle = Bundle()
        try {
            val source = File(appContext.cacheDir, CRED_FILE)
            if (!source.exists()) {
                bundle.putString(RESULT_STATUS, "missing $CRED_FILE in cacheDir")
                finish(Activity.RESULT_OK, bundle)
                return
            }
            val json = JSONObject(readFileUtf8(source))
            val fields = CredentialFields(
                uid = json.optString("uid").unb64() ?: throw IllegalStateException("uid missing"),
                stoken = json.optString("stoken").unb64(),
                loginToken = json.optString("loginToken").unb64(),
                ugcToken = json.optString("ugc").unb64(),
                ugcTokenExpireAt = json.optLong("ugcExp"),
                stokenExpireAt = json.optLong("stExp"),
                updatedAt = json.optLong("upd"),
                cookieString = json.optString("cookie").unb64(),
                accountId = json.optString("aid").unb64(),
                stokenCookie = json.optString("sck").unb64(),
                region = json.optString("region").unb64(),
            )
            // 🔴 accountKeyFor 本地复算：app 侧复用它 = IncompatibleClassChangeError（见纪律 4）。
            //    优先级与 CredentialStore.accountKeyFor 逐字一致：uid → aid → cookie → loginToken。
            val accountKey = accountKeyFor(
                fields.uid, fields.accountId, fields.cookieString, fields.loginToken,
            )
            // 1) Keystore 取钥（没有就按 app 同规格生成）→ 加密
            val secretKey = obtainKey(accountKey)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val plaintext = encodePayloadDirect(fields).toByteArray(Charsets.UTF_8)
            val ciphertext = cipher.doFinal(plaintext)
            // 2) 两次独立 commit（先密文对、后 active），任一失败即清残留、报错，不写半条
            val prefs = credentialPrefs(appContext)
            val wrotePair = prefs.edit()
                .putString(PREF_IV_PREFIX + accountKey, cipher.iv.toHex())
                .putString(PREF_CT_PREFIX + accountKey, ciphertext.toHex())
                .commit()
            if (!wrotePair) {
                deleteEntriesDirect(prefs, accountKey)
                bundle.putString(RESULT_STATUS, "error: prefs commit failed (ct pair)")
                finish(Activity.RESULT_OK, bundle)
                return
            }
            val wroteActive = prefs.edit()
                .putString(PREF_ACTIVE_ACCOUNT, accountKey)
                .commit()
            if (!wroteActive) {
                deleteEntriesDirect(prefs, accountKey)
                bundle.putString(RESULT_STATUS, "error: prefs commit failed (active)")
                finish(Activity.RESULT_OK, bundle)
                return
            }
            // 3) 自校验：同钥解密读回，UID 必须一致
            val verifyCipher = Cipher.getInstance(TRANSFORMATION)
            verifyCipher.init(
                Cipher.DECRYPT_MODE,
                existingKey(accountKey) ?: throw IllegalStateException("keystore key lost right after generation"),
                GCMParameterSpec(GCM_TAG_BITS, cipher.iv),
            )
            val readBack = parsePayloadFields(
                String(verifyCipher.doFinal(ciphertext), Charsets.UTF_8),
            )
            if (readBack == null || readBack.uid != fields.uid) {
                bundle.putString(RESULT_STATUS, "error: self-check failed (read-back uid mismatch)")
                finish(Activity.RESULT_OK, bundle)
                return
            }
            bundle.putString(RESULT_STATUS, "imported")
            bundle.putString(RESULT_UID_MASKED, maskUid(fields.uid))
        } catch (t: Throwable) {
            bundle.putString(RESULT_STATUS, "error: ${describeThrowable(t)}")
        }
        finish(Activity.RESULT_OK, bundle)
    }

    // ================================================================== clear（直删）

    /**
     * 直删目标包**活跃账户**的凭据：prefs 的 iv_/ct_ + active_account，外加 Keystore 条目。
     * 对应 CredentialStore.clear(null)（:220-229）的语义：只动活跃账户，其它账户不动。
     */
    private fun clearCredentialDirect(appContext: Context) {
        val prefs = credentialPrefs(appContext)
        val active = prefs.getString(PREF_ACTIVE_ACCOUNT, null)
        if (active != null) {
            deleteEntriesDirect(prefs, active)
            try {
                androidKeyStore().deleteEntry(TOP_ALIAS_PREFIX + active)
            } catch (ignored: Throwable) {
                // Keystore 删除失败不影响 prefs 清理结果，best-effort（与 CredentialStore 一致）。
            }
        }
    }
}

// =====================================================================================
// 文件级常量与工具（路径 B 直写版的全部依赖）
// 🔴 铁律：本文件只引用框架类（android.* / java.* / javax.* / org.json）。
//     grep 断言：除 package 行外，本文件不得出现 `com.gimw.arco` 的 import——
//     出现任何一个 app 类引用，就意味着重新打开跨 dex 符号解析的崩溃面。
// =====================================================================================

/** prefs 名与键名：与 CredentialStore 逐字一致（CredentialStore.kt:39-42）。 */
private const val PREFS_NAME = "arco_credentials"
private const val PREF_ACTIVE_ACCOUNT = "active_account"
private const val PREF_IV_PREFIX = "iv_"
private const val PREF_CT_PREFIX = "ct_"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val GCM_TAG_BITS = 128
private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val AES = "AES"
/** Keystore 别名前缀：与 CredentialStore.KEY_ALIAS_PREFIX 逐字一致（:38）。 */
private const val TOP_ALIAS_PREFIX = "arco_credential_"

// ------------------------------------------------------------------ prefs / keystore

/** 取目标包（instrumentation 附着进程 = 被测 app）的凭据 prefs。 */
private fun credentialPrefs(appContext: Context): SharedPreferences =
    appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

private fun androidKeyStore(): KeyStore =
    KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

/** 取既有密钥；不存在/不可用返回 null（与 CredentialStore.existingKey 语义一致，:257-261）。 */
private fun existingKey(accountKey: String): SecretKey? = try {
    androidKeyStore().getKey(TOP_ALIAS_PREFIX + accountKey, null) as? SecretKey
} catch (t: Throwable) {
    null
}

/** 取密钥，没有则按 CredentialStore.obtainKey 的**同规格**生成（:238-255）。 */
private fun obtainKey(accountKey: String): SecretKey {
    existingKey(accountKey)?.let { return it }
    val spec = android.security.keystore.KeyGenParameterSpec.Builder(
        TOP_ALIAS_PREFIX + accountKey,
        android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
            android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
    )
        .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setRandomizedEncryptionRequired(true)
        .setUserAuthenticationRequired(false)
        .build()
    val generator = KeyGenerator.getInstance(AES, ANDROID_KEYSTORE)
    generator.init(spec)
    generator.generateKey()
    return existingKey(accountKey)
        ?: throw IllegalStateException("keystore key generation failed")
}

/** 删某账户的 prefs 密文残留（iv_/ct_）。Keystore 条目由调用方按需删。 */
private fun deleteEntriesDirect(prefs: SharedPreferences, accountKey: String) {
    prefs.edit()
        .remove(PREF_IV_PREFIX + accountKey)
        .remove(PREF_CT_PREFIX + accountKey)
        .commit()
}

// ------------------------------------------------------------------ 载荷字段与编解码

/**
 * 载荷字段（对应 CredentialStore.StoredCredential 的注入/导出所需子集）。
 * `upd_el`（单调时钟锚点）刻意缺席：直写版统一写 0，见 encodePayloadDirect 注释。
 */
private data class CredentialFields(
    val uid: String,
    val stoken: String?,
    val loginToken: String?,
    val ugcToken: String?,
    val ugcTokenExpireAt: Long,
    val stokenExpireAt: Long,
    val updatedAt: Long,
    val cookieString: String?,
    val accountId: String?,
    val stokenCookie: String?,
    val region: String?,
)

/**
 * 解析载荷 JSON。用 org.json（框架类，不受 app dex 混淆影响）。
 * 键名与回退语义和 CredentialStore.decodePayload（:306-333）一一对应：
 * 空串视作 null（nullIfBlank），数值键缺省 0。
 */
private fun parsePayloadFields(text: String): CredentialFields? = try {
    val o = JSONObject(text)
    CredentialFields(
        uid = o.getString("uid"),
        stoken = o.optString("stoken").nullIfBlank(),
        loginToken = o.optString("ticket").nullIfBlank(),
        ugcToken = o.optString("ugc").nullIfBlank(),
        ugcTokenExpireAt = o.optLong("ugc_exp"),
        stokenExpireAt = o.optLong("st_exp"),
        updatedAt = o.optLong("upd"),
        cookieString = o.optString("ck").nullIfBlank(),
        accountId = o.optString("aid").nullIfBlank(),
        stokenCookie = o.optString("sck").nullIfBlank(),
        region = o.optString("rg").nullIfBlank(),
    )
} catch (t: Throwable) {
    null
}

/**
 * 空串/全空白视作 null（等价 CredentialStore.decodePayload 的 nullIfBlank 语义）。
 * 🔴 内部用自实现 isBlankJava，不用 Kotlin stdlib 的 isNullOrBlank()——
 *    实测 NoSuchMethodError（见文件头纪律 6）。
 */
private fun String?.nullIfBlank(): String? = if (this == null || isBlankJava(this)) null else this

/**
 * 载荷编码：键序与转义和 CredentialStore.encodePayload（:282-304）**逐字一致**——
 * 这是 app 冷启动能读盘的唯一保证，改一个键名 = 登录态静默丢失。
 *
 * 🔴 upd_el 写 0：SystemClock.elapsedRealtime 是同设备全局值，但导出文件不携带它，
 *    拿不到源包写入时刻的锚点；0 = 无锚点，app 读盘回退墙钟 updatedAt
 *    （CredentialStore.kt:317-318 的兼容分支）。与旧注入器行为一致。
 */
private fun encodePayloadDirect(c: CredentialFields): String = buildString {
    append('{')
    append("\"uid\":").append(jsonStringDirect(c.uid)).append(',')
    append("\"stoken\":").append(jsonStringDirect(c.stoken)).append(',')
    append("\"ticket\":").append(jsonStringDirect(c.loginToken)).append(',')
    append("\"ugc\":").append(jsonStringDirect(c.ugcToken)).append(',')
    append("\"ugc_exp\":").append(c.ugcTokenExpireAt).append(',')
    append("\"st_exp\":").append(c.stokenExpireAt).append(',')
    append("\"upd\":").append(c.updatedAt).append(',')
    append("\"upd_el\":").append(0L).append(',')
    append("\"ck\":").append(jsonStringDirect(c.cookieString)).append(',')
    append("\"aid\":").append(jsonStringDirect(c.accountId)).append(',')
    append("\"sck\":").append(jsonStringDirect(c.stokenCookie)).append(',')
    append("\"rg\":").append(jsonStringDirect(c.region))
    append('}')
}

/** JSON 字符串转义：与 CredentialStore.jsonString（:337-351）逐字一致；控制字符 hex 手写查表。 */
private fun jsonStringDirect(v: String?): String = if (v == null) {
    "\"\""
} else {
    buildString {
        append('"')
        var i = 0
        while (i < v.length) {
            val ch = v[i]
            when {
                ch == '"' -> append("\\\"")
                ch == '\\' -> append("\\\\")
                ch == '\n' -> append("\\n")
                ch == '\r' -> append("\\r")
                ch == '\t' -> append("\\t")
                ch.code < 0x20 -> {
                    append("\\u")
                    append(HEX_CHARS[(ch.code shr 12) and 0x0F])
                    append(HEX_CHARS[(ch.code shr 8) and 0x0F])
                    append(HEX_CHARS[(ch.code shr 4) and 0x0F])
                    append(HEX_CHARS[ch.code and 0x0F])
                }
                else -> append(ch)
            }
            i++
        }
        append('"')
    }
}

// ------------------------------------------------------------------ 身份派生 / 掩码

/**
 * 本地复算 CredentialStore.accountKeyFor，算法逐字一致（:58-69）：
 * 四个身份字段里取第一个「非 null 且非空白」的，SHA-256 后转小写十六进制。
 * 优先级 uid → aid → cookie → loginToken（uid 打头保证已登录用户派生键稳定）。
 *
 * 🔴 为什么不直接调 app 的：纯函数会被 R8 静态化，测试侧编译期看到 virtual
 *    ⇒ IncompatibleClassChangeError（纪律 4，2026-10-12 实测）。
 */
private fun accountKeyFor(
    gameUid: String?,
    accountId: String?,
    cookieString: String?,
    loginToken: String?,
): String {
    val candidates = arrayOf(gameUid, accountId, cookieString, loginToken)
    var seed: String? = null
    var ci = 0
    while (ci < candidates.size) {
        val c = candidates[ci]
        if (c != null && !isBlankJava(c)) {
            seed = c
            break
        }
        ci++
    }
    val chosen = seed ?: throw IllegalArgumentException("account key needs at least one identity field")
    val bytes = MessageDigest.getInstance("SHA-256")
        .digest(chosen.toByteArray(Charsets.UTF_8))
    val sb = StringBuilder(bytes.size * 2)
    var bi = 0
    while (bi < bytes.size) {
        val v = bytes[bi].toInt() and 0xFF
        sb.append(HEX_CHARS[v shr 4])
        sb.append(HEX_CHARS[v and 0x0F])
        bi++
    }
    return sb.toString()
}

/**
 * 掩码 UID：与 StoredCredential.maskUid（AuthModels.kt:273-277）语义一致——
 * 保留头尾各 2 位、中间打星；≤4 位全打星。本地实现：app 侧是 companion 方法，
 * 同样在跨 dex 解析的射程内（纪律 4 同理）。
 */
private fun maskUid(uid: String?): String = when {
    uid == null -> ""
    uid.length <= 4 -> repeatStar(uid.length)
    else -> uid.substring(0, 2) + repeatStar(uid.length - 4) + uid.substring(uid.length - 2)
}

private fun repeatStar(n: Int): String {
    val sb = StringBuilder(n)
    var i = 0
    while (i < n) {
        sb.append('*')
        i++
    }
    return sb.toString()
}

/** 纯 java.lang 的空白判断（等价 kotlin.isBlank）：全为空白字符或空串时返回 true。 */
private fun isBlankJava(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        if (!Character.isWhitespace(s[i])) {
            return false
        }
        i++
    }
    return true
}

// ------------------------------------------------------------------ IO / 编解码 / 十六进制

/**
 * 🔴 文件 IO 刻意用纯 java.io，**不用 kotlin.io 的 readText / writeText**（纪律 1）：
 * 实测 kotlin.io.FilesKt.readText$default 两边同名（q4.a），app 侧无调用方被 R8 裁掉
 * ⇒ instrument 崩。String↔ByteArray 转换**保留** kotlin 惯用法（app 自己大量使用，必然存活）。
 */
private fun writeFileUtf8(file: File, text: String) {
    val fos = FileOutputStream(file)
    try {
        fos.write(text.toByteArray(Charsets.UTF_8))
        fos.flush()
    } finally {
        try {
            fos.close()
        } catch (ignored: Throwable) {
            // ignore
        }
    }
}

private fun readFileUtf8(file: File): String {
    val fis = FileInputStream(file)
    try {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = fis.read(buf)
            if (n <= 0) break
            baos.write(buf, 0, n)
        }
        return String(baos.toByteArray(), Charsets.UTF_8)
    } finally {
        try {
            fis.close()
        } catch (ignored: Throwable) {
            // ignore
        }
    }
}

/** 敏感串 → Base64（null 序列化成空串，读取侧空串还原为 null）。 */
private fun String?.b64(): String =
    if (this == null) {
        ""
    } else {
        Base64.encodeToString(this.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

private fun String.unb64(): String? =
    if (isEmpty()) null else String(Base64.decode(this, Base64.NO_WRAP), Charsets.UTF_8)

private val HEX_CHARS = charArrayOf(
    '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
)

/** 字节数组 → 小写十六进制。手写查表：不用 String.format("%02x")（纪律 3）。 */
private fun ByteArray.toHex(): String {
    val sb = StringBuilder(size * 2)
    var i = 0
    while (i < size) {
        val v = this[i].toInt() and 0xFF
        sb.append(HEX_CHARS[v shr 4])
        sb.append(HEX_CHARS[v and 0x0F])
        i++
    }
    return sb.toString()
}

/** 小写十六进制串 → 字节数组（与 CredentialStore.hexToBytes 同语义，:435-439）。 */
private fun String.hexToBytes(): ByteArray {
    if (length % 2 != 0) throw IllegalArgumentException("hex length must be even")
    val out = ByteArray(length / 2)
    var i = 0
    while (i < out.size) {
        val hi = Character.digit(this[i * 2], 16)
        val lo = Character.digit(this[i * 2 + 1], 16)
        if (hi < 0 || lo < 0) throw IllegalArgumentException("hex digit illegal")
        out[i] = ((hi shl 4) + lo).toByte()
        i++
    }
    return out
}

/** 纯框架实现异常描述（含调用栈）——调试注入器排障用，不带入任何标准库依赖。 */
private fun describeThrowable(t: Throwable): String {
    val sb = StringBuilder()
    sb.append(t.javaClass.name).append(": ").append(t.message)
    // 🔴 不用 for (e in t.stackTrace)：对象数组的 for 循环会引入 kotlin.jvm.internal.ArrayIteratorKt，
    //    而那是 app dex 里的死代码 ⇒ NoClassDefFoundError（纪律 2，实测）。统一用下标 while。
    val frames = t.stackTrace
    var i = 0
    while (i < frames.size) {
        sb.append("\n    at ").append(frames[i].toString())
        i++
    }
    val cause = t.cause
    if (cause != null && cause !== t) {
        sb.append("\nCaused by: ").append(describeThrowable(cause))
    }
    return sb.toString()
}
