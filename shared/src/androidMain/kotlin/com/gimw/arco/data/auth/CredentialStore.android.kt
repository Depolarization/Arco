package com.gimw.arco.data.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.platform.appContextOf

private const val TAG = "ArcoCredential"

/**
 * 凭据加密存储：Android Keystore 内的 AES-256-GCM 对称密钥 + SharedPreferences 密文。
 *
 * 对应派单硬性约束：
 * - 密钥用 [KeyGenParameterSpec] 在 Keystore 内部生成，只授予加解密用途、IV 由系统随机；
 *   AndroidKeyStore 对称密钥本身不可导出，代码从不读取其 encoded 形式。
 * - 按账户隔离：每个 accountKey 一把独立密钥、一条独立密文。accountKey 是 UID/stoken 的
 *   SHA-256 派生值，所以别名和文件名都不含明文身份信息。
 * - 读取失败一律安全降级为「未登录」（不崩溃、不返回明文）。🔴 2026-10-19 起解密异常与写盘失败
 *   **保留密文**；🔴 T1（2026-10-22）起**读取路径不再做任何清理** —— 密钥丢失 / 负载解析不出都只
 *   上抛 [CredentialState.Unreadable]，唯一的删除入口是 [clear]（用户主动登出 / 移除账号），
 *   让下一次（密钥就绪 / 磁盘恢复后）仍有机会恢复登录态。
 * - 🔴 T1 明文索引（`uid_<accountKey> -> gameUid`）：UID 不是机密，但它**只**用于密文读不出来时
 *   让账号列表仍能显示「是哪个号」；任何 token / cookie / stoken / accountId 一律不落明文 prefs。
 * - 全类不写任何日志，异常只保留控制流，避免凭据明文进 logcat。
 *
 * 🔴 W3b：本类是 [CredentialStore] 契约的 Android actual，逻辑与迁移前逐字一致；仅改类名并实现接口。
 *   调用点 `CredentialStore(app)` 由文件末尾同名工厂函数承接（[CredentialStore] 类型 + 顶层函数同名）。
 */
class AndroidCredentialStore(context: Context) : CredentialStore {

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES = "AES"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_ALIAS_PREFIX = "arco_credential_"
        private const val PREFS_NAME = "arco_credentials"
        private const val KEY_ACTIVE_ACCOUNT = "active_account"
        private const val PREF_IV_PREFIX = "iv_"
        private const val PREF_CT_PREFIX = "ct_"
        /**
         * 🔴 T1 明文索引：`accountKey -> gameUid`（**只**存 UID）。
         *
         * 存在的理由：accountKey 是 UID 的单向哈希、不可逆 ⇒ 密文读不出来时**无法**反推 UID，
         * 列表里那条账号就会连「是哪个号」都显示不出（T1 的丢账号现象）。UID 不是机密
         * （UI 本来就要显示、也进日志掩码），所以直接明文存；密文 / 密钥 / 索引三者的键集合一致。
         */
        private const val PREF_UID_PREFIX = "uid_"
        private const val GCM_TAG_BITS = 128
        private const val ACCOUNT_KEY_HEX_LEN = 64

        /**
         * 🔴 进程级锁（2026-10-25 审计 A3，照桌面 [com.gimw.arco.data.auth.DesktopCredentialStore] 粒度）：
         * 工厂每次 new 实例（AppGate / RecordsViewModel / AvatarToolSheet / SyncOrchestrator android actual
         * 各持一个），但**同写一份 prefs 文件** ⇒ 实例级 Mutex 跨实例不互斥，读-改-写会互相覆盖。
         * 判定与写入的原子性（[saveForRefresh]）依赖这把锁是进程唯一的。
         */
        private val mutex = Mutex()
    }

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ 账户键

    /**
     * 由登录身份派生隔离键（单向、稳定、不含明文）。
     * UID 为空时退化为 stoken / loginToken 的哈希，保证同一账户多次调用得到同一个值。
     */
    override fun accountKeyFor(
        gameUid: String?,
        accountId: String?,
        cookieString: String?,
        loginToken: String?,
    ): String {
        // 优先级刻意保持 gameUid 在最前：这样已登录用户的派生键**不会**因新增候选而改变
        // （旧密文的 accountKey 一旦变化，load(activeAccountKey) 就再也读不到原记录）。
        val seed = listOf(gameUid, accountId, cookieString, loginToken).firstOrNull { !it.isNullOrBlank() }
            ?: throw IllegalArgumentException("账户键需要至少一个身份字段")
        return sha256Hex(seed)
    }

    /** 当前活跃账户键；没有则 null（未登录）。 */
    override suspend fun activeAccountKey(): String? = withContext(Dispatchers.IO) {
        mutex.withLock { prefs.getString(KEY_ACTIVE_ACCOUNT, null) }
    }

    override suspend fun setActiveAccount(accountKey: String) = withContext(Dispatchers.IO) {
        // 用 commit 而不是 apply：本方法和 save() 是两次独立提交，apply 的异步写失败不可知，
        // 会出现「密文落盘成功、active_account 丢失」的半写状态——savedAccountKeys() 还能列出
        // 这条孤立密文，但 load(null) 永远读不到，用户既无法恢复也无法清除。
        // 返回值仍保持 Unit：改成 Boolean 会牵连调用方（本文件之外的 AuthManager），
        // 这里需要的只是 commit 的同步落盘语义。
        mutex.withLock {
            prefs.edit().putString(KEY_ACTIVE_ACCOUNT, accountKey).commit()
            Unit
        }
    }

    /** 已保存的账户键列表（哈希值，非明文 UID），供多账户切换。 */
    override suspend fun savedAccountKeys(): List<String> = withContext(Dispatchers.IO) {
        mutex.withLock { accountKeysLocked() }
    }

    // ------------------------------------------------------------------ 读写

    /**
     * 加密写入凭据；不改动活跃账户（调用方需要时自行 [setActiveAccount]）。返回是否成功。
     *
     * 落盘用 `commit()` 而不是 `apply()`：`apply()` 是异步写盘、失败对调用方不可知，那样本函数
     * 只能无条件返回 true，[AuthManager] 的失败分支形同虚设——写盘失败时 UI 显示「已登录」，
     * 下次冷启动 [load] 读到 null，用户静默变未登录且 stoken 已丢。`commit()` 的返回值让
     * 「落盘失败」可知，返回 false 时调用方不会把假登录态呈现给用户。
     *
     * 🔴 T1 后的口径：落盘失败**不清理任何东西**（见 [saveLocked]），与 [clearUgcToken] 的
     * 非破坏性落盘同向 —— 一次写盘抖动不该毁掉仍完好的登录凭据。
     */
    override suspend fun save(credential: StoredCredential): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock { saveLocked(credential) }
    }

    /**
     * 刷新路径专用写入（契约见 [CredentialStore.saveForRefresh]）。必须在持锁时判定+写入：
     * 「盘上无此键拒绝 / 陈旧快照拒绝」与 [persistLocked] 的原子性由 companion 的进程级 [mutex] 保证。
     * [baseUpdatedAt] = 调用方**读快照时刻**的盘上 updatedAt（复审阻断项修正：不得用写盘时刻）。
     */
    override suspend fun saveForRefresh(credential: StoredCredential, baseUpdatedAt: Long): Boolean =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                when (val existing = loadStateLocked(credential.accountKey)) {
                    // A1：盘上无此键（已登出/已移除）⇒ 在飞续期不得复活凭据（obtainKey 会重新生成密钥）。
                    is CredentialState.Ok ->
                        // A2：盘上比快照新 ⇒ 待写整条已过时，拒绝（重登刚写入的新 stoken 不被回退）。
                        if (existing.credential.updatedAt > baseUpdatedAt) {
                            false
                        } else {
                            persistLocked(credential)
                        }
                    else -> false
                }
            }
        }

    /**
     * 🔴 **只清 `ugc_token`** 的原子操作（R12A10 / M5）。
     *
     * 与「读整条 → 改 → 整条写回」的旧作废路径的区别，正是本方法存在的理由：
     * - **读盘上最新记录**（[loadStateLocked]，不经任何内存缓存）⇒ 不会基于陈旧副本
     *   把另一实例刚写入的 `stoken` / `region` / `updatedAt` 回退（跨实例读-改-写缺陷的根因）。
     * - **只把** [StoredCredential.ugcToken] 与其 [StoredCredential.ugcTokenExpireAt] 置空，
     *   `stoken` / `stokenCookie` / `cookieString` / `accountKey` / `gameUid` / `region` / `updatedAt`
     *   **一律原样写回**（对照 [decodePayload]：清 token 后仍有 stoken 家族 ⇒ 记录仍有效 ⇒ 不掉登录态）。
     * - 落盘走**非破坏性**写（[persistLocked]）：失败只返回 false，**绝不** [deleteEntries]、
     *   **绝不删 Keystore** —— 清 token 不是登出，一次写盘失败不该毁掉仍完好的登录凭据。
     *
     * @return 是否真的改变了**盘上**状态；已是失效态 / 读不到记录 → false（调用方据此避免无谓重签）。
     */
    override suspend fun clearUgcToken(accountKey: String?): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val record = (loadStateLocked(accountKey) as? CredentialState.Ok)?.credential
                ?: return@withLock false
            if (record.ugcToken.isNullOrEmpty() && record.ugcTokenExpireAt <= 0L) return@withLock false
            val cleared = record.copy(ugcToken = null, ugcTokenExpireAt = 0L)
            persistLocked(cleared)
        }
    }

    /**
     * 解密读取。[accountKey] 为空时读活跃账户。
     * 🔴 T1：任何「读不出来」（密钥丢失 / 负载非法 / 解密异常）都**只降级为 null、保留密文**，
     *    失败类别由 [loadState] 如实上抛给调用方。
     */
    override suspend fun load(accountKey: String?): StoredCredential? =
        (loadState(accountKey) as? CredentialState.Ok)?.credential

    override suspend fun loadState(accountKey: String?): CredentialState = withContext(Dispatchers.IO) {
        mutex.withLock { loadStateLocked(accountKey) }
    }

    // ---- 持锁内部实现（save/load/clearUgcToken 已在 mutex 临界区内，调用它们不得再加锁）----

    /**
     * 加密写整条。失败**不再清理任何东西**（2026-10-19 改）。
     *
     * 🔴 原先两条失败分支都 `deleteEntries()`，理由是「避免密文存在但不可用」。
     *    但 `SharedPreferences.commit()` 对**一次 Editor 的多个 put 是原子的**：
     *    返回 false 意味着盘上的 iv/ct 这对键**没被改动** ⇒ 仍是写失败前那条**完整有效**的凭据。
     *    在这种情况下删掉它，等于「一次写盘抖动 = 永久登出」，用户在扫码墙上再也回不来。
     *    Keystore 临时不可用同理：密文还在，下次拿到密钥仍能解。
     * ⇒ 失败只如实返回 false，让上层按「这次没存上」处理；🔴 T1 起读取路径也**不再清理**
     *   （[loadStateLocked] 把「密钥丢失 / 负载非法」升格成 Unreadable 上抛），
     *   全类唯一的删除入口是 [clear]（= 用户主动登出 / 移除账号）。
     */
    private fun saveLocked(credential: StoredCredential): Boolean = try {
        writeCipherLocked(credential)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Keystore 不可用 / 写入失败：绝不落明文，也不把内部异常抛给 UI，更不动盘上旧密文。
        ArcoLog.w(TAG, "凭据落盘失败（保留盘上旧密文）：${e.javaClass.simpleName}")
        false
    }

    /**
     * 加密写整条，但失败**不清理任何东西**（供 [clearUgcToken] 用）。必须在持锁时调用。
     *
     * 🔴 为什么与 [saveLocked] 分开：`SharedPreferences.commit()` 对一条 Editor 的多个 put 是原子的，
     * 返回 false 意味着 iv/ct 这对键没被改动 ⇒ 盘上仍是写失败前那条**完整有效**的凭据。
     * 若在此处 deleteEntries，就会让「作废 token」这个本应无损的动作把登录态连带删掉，正是要避免的红线。
     */
    private fun persistLocked(credential: StoredCredential): Boolean = try {
        writeCipherLocked(credential)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** 仅做「取密钥 → 加密 → commit」，不含任何失败清理策略。必须在持锁时调用。 */
    private fun writeCipherLocked(credential: StoredCredential): Boolean {
        val key = obtainKey(credential.accountKey)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val plaintext = encodePayload(credential).toByteArray(Charsets.UTF_8)
        val ciphertext = cipher.doFinal(plaintext)
        val editor = prefs.edit()
            .putString(PREF_IV_PREFIX + credential.accountKey, cipher.iv.toHex())
            .putString(PREF_CT_PREFIX + credential.accountKey, ciphertext.toHex())
        // T1 明文索引：与密文**同一条 Editor** ⇒ 同一次 commit 原子落盘，不会出现
        // 「有密文无索引」或反过来的半写状态。🔴 只写 UID，任何 token / cookie / stoken 都不许进来。
        credential.gameUid?.takeIf { it.isNotBlank() }?.let {
            editor.putString(PREF_UID_PREFIX + credential.accountKey, it)
        }
        return editor.commit()
    }

    /**
     * 三态读取（持锁版，T1）。🔴 与旧 [load] 的区别：读不出来一律**保留密文**，把事实如实分档，
     * 由调用方决定「记账号需重新登录」还是「当没登录」，绝不在读取路径上删数据。
     */
    private fun loadStateLocked(accountKey: String?): CredentialState {
        val key = accountKey ?: prefs.getString(KEY_ACTIVE_ACCOUNT, null) ?: return CredentialState.Absent
        val ctHex = prefs.getString(PREF_CT_PREFIX + key, null)
        val ivHex = prefs.getString(PREF_IV_PREFIX + key, null)
        if (ctHex.isNullOrBlank() || ivHex.isNullOrBlank()) {
            return CredentialState.Absent
        }
        val uid = prefs.getString(PREF_UID_PREFIX + key, null)?.takeIf { it.isNotBlank() }
        val secretKey = existingKey(key)
        if (secretKey == null) {
            // 🔴 T1：原先这里 deleteEntries(key) —— 密钥丢失可能是**瞬时**的（开机早期 Keystore 未就绪），
            //    删了就把「下次密钥回来还能解」的机会永久毁掉。改为保留密文 + 上抛 keystore_key_lost。
            return CredentialState.Unreadable(uid, "keystore_key_lost")
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, ivHex.hexToBytes()))
            val plaintext = cipher.doFinal(ctHex.hexToBytes())
            val cred = decodePayload(String(plaintext, Charsets.UTF_8), key)
            if (cred != null) {
                CredentialState.Ok(cred)
            } else {
                // 🔴 T1：payload 解析不出（含「全空壳」记录）同样**不再删密文**；
                //    清理是用户主动登出（[clear]）的权利，不是读取失败的副作用。
                CredentialState.Unreadable(uid, "payload_corrupt")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 🔴 2026-10-19 改：**解密失败不删密文**（本分支保持不动），T1 只是把它升格成可见的第三态。
            ArcoLog.w(TAG, "凭据解密失败（保留密文，下次重试）：${e.javaClass.simpleName}")
            CredentialState.Unreadable(uid, "decrypt_failed")
        }
    }

    /**
     * 清除指定账户（默认活跃账户）的密文、Keystore 密钥与明文索引。
     * 🔴 本方法是**唯一**的删除入口（用户主动登出 / 移除账号语义）。
     */
    override suspend fun clear(accountKey: String?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val active = prefs.getString(KEY_ACTIVE_ACCOUNT, null)
            val key = accountKey ?: active
            if (key != null) deleteEntries(key)
            if (key != null && key == active) {
                prefs.edit().remove(KEY_ACTIVE_ACCOUNT).apply()
            }
        }
    }

    // ------------------------------------------------------------------ Keystore

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun aliasOf(accountKey: String): String = KEY_ALIAS_PREFIX + accountKey

    private fun obtainKey(accountKey: String): SecretKey {
        (existingKey(accountKey))?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            aliasOf(accountKey),
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false)
            .build()
        val generator = KeyGenerator.getInstance(AES, ANDROID_KEYSTORE)
        generator.init(spec)
        generator.generateKey()
        return existingKey(accountKey)
            ?: throw IllegalStateException("Keystore 密钥生成失败")
    }

    private fun existingKey(accountKey: String): SecretKey? = try {
        keyStore().getKey(aliasOf(accountKey), null) as? SecretKey
    } catch (e: Throwable) {
        null
    }

    private fun deleteEntries(accountKey: String) {
        runCatching { keyStore().deleteEntry(aliasOf(accountKey)) }
        prefs.edit()
            .remove(PREF_IV_PREFIX + accountKey)
            .remove(PREF_CT_PREFIX + accountKey)
            .remove(PREF_UID_PREFIX + accountKey)
            .apply()
    }

    private fun accountKeysLocked(): List<String> =
        prefs.all.keys
            .filter { it.length == PREF_CT_PREFIX.length + ACCOUNT_KEY_HEX_LEN && it.startsWith(PREF_CT_PREFIX) }
            .map { it.removePrefix(PREF_CT_PREFIX) }

    // ------------------------------------------------------------------ payload

    /**
     * 手工编码扁平 JSON（与远端契约风格一致，不依赖序列化注解）。
     * 返回值只作为 AES-GCM 的明文输入，绝不写日志、绝不落明文文件。
     */
    private fun encodePayload(c: StoredCredential): String = buildString {
        append('{')
        append("\"uid\":").append(jsonString(c.gameUid)).append(',')
        append("\"stoken\":").append(jsonString(c.stoken)).append(',')
        append("\"ticket\":").append(jsonString(c.loginToken)).append(',')
        append("\"ugc\":").append(jsonString(c.ugcToken)).append(',')
        append("\"ugc_exp\":").append(c.ugcTokenExpireAt).append(',')
        append("\"st_exp\":").append(c.stokenExpireAt).append(',')
        append("\"upd\":").append(c.updatedAt).append(',')
        // 单调时钟锚点（毫秒，SystemClock.elapsedRealtime）。缺省 0 表示旧版本密文无此字段，
        // 读取时回退到墙钟 updatedAt 判定，不影响兼容。
        append("\"upd_el\":").append(c.updatedAtElapsedRealtime).append(',')
        // 完整 cookie 串（真正的凭据本体）与米游社账号 ID。
        // 缺这两个键的旧密文读出来是 null，走兼容回退分支（见 AuthManager.ensureFreshToken）。
        append("\"ck\":").append(jsonString(c.cookieString)).append(',')
        append("\"aid\":").append(jsonString(c.accountId)).append(',')
        // 五字段 stoken cookie（genAuthKey 的 Cookie 头只能用它）与角色所在区服
        // （UGC 网关必需头 X-Rpc-Ugc_login_region）。缺这两个键的旧密文读出来是 null，
        // 由 AuthManager 走「重新换取」路径补齐，不影响兼容。
        append("\"sck\":").append(jsonString(c.stokenCookie)).append(',')
        append("\"rg\":").append(jsonString(c.region))
        append('}')
    }

    private fun decodePayload(text: String, accountKey: String): StoredCredential? {
        val map = parseFlatObject(text) ?: return null
        val cred = StoredCredential(
            accountKey = accountKey,
            gameUid = map["uid"]?.nullIfBlank(),
            stoken = map["stoken"]?.nullIfBlank(),
            loginToken = map["ticket"]?.nullIfBlank(),
            ugcToken = map["ugc"]?.nullIfBlank(),
            ugcTokenExpireAt = map["ugc_exp"]?.toLongOrNull() ?: 0L,
            stokenExpireAt = map["st_exp"]?.toLongOrNull() ?: 0L,
            updatedAt = map["upd"]?.toLongOrNull() ?: 0L,
            // 旧版本密文无 "upd_el" 键，回退 0（无锚点），由 AuthManager 的墙钟分支兜底。
            updatedAtElapsedRealtime = map["upd_el"]?.toLongOrNull() ?: 0L,
            cookieString = map["ck"]?.nullIfBlank(),
            accountId = map["aid"]?.nullIfBlank(),
            stokenCookie = map["sck"]?.nullIfBlank(),
            region = map["rg"]?.nullIfBlank(),
        )
        // 全空记录视为无效（未登录），避免调用方把空壳当成已登录。
        // cookieString / stokenCookie 必须计入：只有 cookie 串、没有 bare stoken 的新凭据是完全有效的。
        return if (cred.stoken == null && cred.loginToken == null &&
            cred.ugcToken == null && cred.cookieString == null && cred.stokenCookie == null
        ) {
            null
        } else {
            cred
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun jsonString(v: String?): String = if (v == null) "\"\"" else buildString {
        append('"')
        for (ch in v) {
            when {
                ch == '"' -> append("\\\"")
                ch == '\\' -> append("\\\\")
                ch == '\n' -> append("\\n")
                ch == '\r' -> append("\\r")
                ch == '\t' -> append("\\t")
                ch.code < 0x20 -> append("\\u").append(String.format(Locale.US, "%04x", ch.code))
                else -> append(ch)
            }
        }
        append('"')
    }

    /** 只解析扁平 {"k":"v"} / {"k":123} 对象；不合法输入返回 null（上层按未登录处理）。 */
    private fun parseFlatObject(text: String): Map<String, String>? {
        var i = 0

        fun skipWs() { while (i < text.length && text[i].isWhitespace()) i++ }

        fun readString(): String? {
            if (i >= text.length || text[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < text.length) {
                val ch = text[i]
                if (ch == '"') { i++; return sb.toString() }
                if (ch == '\\') {
                    i++
                    if (i >= text.length) return null
                    when (val e = text[i]) {
                        '"', '\\', '/' -> sb.append(e)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 >= text.length) return null
                            val h = text.substring(i + 1, i + 5)
                            if (h.any { Character.digit(it, 16) < 0 }) return null
                            sb.append(h.toInt(16).toChar())
                            i += 5
                        }
                        else -> return null
                    }
                    i++
                } else {
                    sb.append(ch)
                    i++
                }
            }
            return null
        }

        skipWs()
        if (i >= text.length || text[i] != '{') return null
        i++
        val out = HashMap<String, String>(8)
        skipWs()
        if (i < text.length && text[i] == '}') return out
        while (true) {
            skipWs()
            val k = readString() ?: return null
            skipWs()
            if (i >= text.length || text[i] != ':') return null
            i++
            skipWs()
            val v = if (i < text.length && text[i] == '"') {
                readString() ?: return null
            } else {
                val start = i
                while (i < text.length && text[i] != ',' && text[i] != '}' && !text[i].isWhitespace()) i++
                if (start == i) return null
                text.substring(start, i)
            }
            out[k] = v
            skipWs()
            if (i >= text.length) return null
            when (text[i]) {
                ',' -> { i++; continue }
                '}' -> { i++; return out }
                else -> return null
            }
        }
    }

    private fun sha256Hex(seed: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray(Charsets.UTF_8))
            .toHex()

    private fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        return sb.toString()
    }

    private fun String.hexToBytes(): ByteArray {
        require(length % 2 == 0) { "hex 长度非法" }
        return ByteArray(length / 2) {
            ((Character.digit(this[it * 2], 16) shl 4) + Character.digit(this[it * 2 + 1], 16)).toByte()
        }
    }

    private fun String?.nullIfBlank(): String? = if (isNullOrBlank()) null else this
}

/**
 * `CredentialStore(app)` 调用点入口（AppGate / SyncOrchestrator / 共享 records 屏 ViewModel）。
 * 接口 + 同名工厂函数并存 ⇒ `import com.gimw.arco.data.auth.CredentialStore` 同时带入接口与本函数，
 * `CredentialStore(context)` 解析到此工厂（接口无构造器）。
 *
 * 🔴 W5b：参数放宽为 `Any?`（expect 契约在 jvmSharedMain）——:app 传 `Application`（本身是 Context）行为逐字不变；
 * 共享 UI 传平台无关句柄时回退到 [com.gimw.arco.platform.appContextOf]（AndroidPlatformEnv 安装的 application Context）。
 */
actual fun CredentialStore(context: Any?): CredentialStore = AndroidCredentialStore(appContextOf(context))
