// W7a：桌面端凭据存储 actual（DPAPI）。
// 语义对齐 Android（`AndroidCredentialStore` = Keystore AES-256-GCM + SharedPreferences）：
//   • 存储介质不同、语义一致 —— 密文落盘（`credential.bin`）、绑定当前 Windows 用户、跨用户解不开；
//   • accountKey 派生（SHA-256 hex）、payload 扁平 JSON 编码、commit 落盘语义、非破坏性 clearUgcToken 全部逐字对齐；
//   • 🔴 与 Android「解密失败静默降级为未登录」刻意不同：桌面 DPAPI **整文件解密失败/损坏一律抛出**（fail-fast），
//     绝不返回「未登录」假象掩盖跨用户/篡改（派单红线）。仅「文件不存在」= 真未登录返回 null。
package com.gimw.arco.data.auth

import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val CREDENTIAL_FILE = "credential.bin"
private const val CONTAINER_MAGIC = "ARCO-DPAPI-V1"
private const val LINE_ACTIVE_PREFIX = "ACTIVE\t"
private const val LINE_REC_PREFIX = "REC\t"
private const val NO_ACTIVE = "-"

/**
 * Windows DPAPI 后端凭据存储（W7a）。整份账户表 DPAPI 加密后落 `credential.bin`。
 *
 * @param file 密文文件（默认 `<filesDir>/credential.bin`，测试注入临时目录）。
 */
class DesktopCredentialStore(private val file: File) : CredentialStore {

    // 进程级锁：桌面工厂每次可能新建实例，同写一份文件 ⇒ 必须跨实例互斥（照桌面 DeviceIdStore 粒度）。
    private companion object {
        val mutex = Mutex()
        const val UI_FORBIDDEN = WinCrypt.CRYPTPROTECT_UI_FORBIDDEN
    }

    // ------------------------------------------------------------------ 账户键

    override fun accountKeyFor(
        gameUid: String?,
        accountId: String?,
        cookieString: String?,
        loginToken: String?,
    ): String {
        // 优先级 gameUid 最前，与 Android 逐字一致 ⇒ 同一身份多次调用得到同一个派生键。
        val seed = listOf(gameUid, accountId, cookieString, loginToken).firstOrNull { !it.isNullOrBlank() }
            ?: throw IllegalArgumentException("账户键需要至少一个身份字段")
        return sha256Hex(seed)
    }

    // ------------------------------------------------------------------ 对外读写

    override suspend fun activeAccountKey(): String? = withContext(Dispatchers.IO) {
        mutex.withLock { readContainer()?.active?.takeIf { it != NO_ACTIVE } }
    }

    override suspend fun setActiveAccount(accountKey: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val c = readContainer() ?: Container()
            c.active = accountKey
            writeContainer(c)
            Unit
        }
    }

    override suspend fun savedAccountKeys(): List<String> = withContext(Dispatchers.IO) {
        mutex.withLock { readContainer()?.records?.keys?.toList() ?: emptyList() }
    }

    /** 加密写整条；失败返回 false（不改其它账户）。不触碰活跃账户。 */
    override suspend fun save(credential: StoredCredential): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val c = readContainer() ?: Container()
                c.records[credential.accountKey] = credential
                writeContainer(c)
            }.getOrDefault(false)
        }
    }

    /**
     * 刷新路径专用写入（契约见 [CredentialStore.saveForRefresh]）。判定与写入同锁原子：
     * 盘上无此键（已登出）⇒ 拒绝；盘上 updatedAt 严格晚于 [baseUpdatedAt]（读快照时刻）⇒ 拒绝陈旧快照。
     * 🔴 容器整份读失败（Err，DPAPI 解不开/损坏）也视为「无此键」⇒ false——读不出来就无从判定
     *    新鲜度，宁可不写（复审建议2：原实现会把 Err 抛出，与契约注释矛盾）。
     */
    override suspend fun saveForRefresh(credential: StoredCredential, baseUpdatedAt: Long): Boolean =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val c = runCatching { readContainer() }.getOrNull() ?: return@withLock false
                val existing = c.records[credential.accountKey] ?: return@withLock false
                if (existing.updatedAt > baseUpdatedAt) {
                    false
                } else {
                    runCatching {
                        c.records[credential.accountKey] = credential
                        writeContainer(c)
                    }.getOrDefault(false)
                }
            }
        }

    /**
     * 🔴 非破坏性：只清 ugc_token 对，其余字段原样写回；已是失效态/读不到 → false。
     * 与 Android 同语义 —— 作废 token 不该因一次写盘失败毁掉仍完好的登录凭据，故失败**绝不删文件**。
     */
    override suspend fun clearUgcToken(accountKey: String?): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val c = readContainer() ?: return@withLock false
            val key = accountKey ?: c.active?.takeIf { it != NO_ACTIVE } ?: return@withLock false
            val record = c.records[key] ?: return@withLock false
            if (record.ugcToken.isNullOrEmpty() && record.ugcTokenExpireAt <= 0L) return@withLock false
            c.records[key] = record.copy(ugcToken = null, ugcTokenExpireAt = 0L)
            runCatching { writeContainer(c) }.getOrDefault(false)
        }
    }

    /**
     * T1：读同一份容器但把「读不出来」如实分成三态，🔴 任何分支都**不删文件**
     * （桌面端没有「读一次就清掉别人凭据」的通路，删除只属于 [clear]）。
     *
     * 与 [load] 的分工：本方法**不抛**（UI 账号列表要用它把「需重新登录」的账号留在列表里），
     * [load] 保留 W7a 的 DPAPI fail-fast 红线（跨用户 / 篡改绝不塌成「未登录」假象）。
     */
    override suspend fun loadState(accountKey: String?): CredentialState = withContext(Dispatchers.IO) {
        mutex.withLock {
            when (val state = readState()) {
                is ContainerRead.Err -> CredentialState.Unreadable(null, state.reason)
                is ContainerRead.Missing -> CredentialState.Absent
                is ContainerRead.Ok -> {
                    val key = accountKey ?: state.container.active?.takeIf { it != NO_ACTIVE }
                        ?: return@withLock CredentialState.Absent
                    state.container.records[key]?.let { CredentialState.Ok(it) } ?: CredentialState.Absent
                }
            }
        }
    }

    /**
     * 读取凭据：三态里只有 [CredentialState.Ok] 产出值；🔴 [CredentialState.Unreadable] 一律**抛出**
     * （W7a 红线：桌面 DPAPI 整份解密失败 = 跨用户 / 篡改 / 损坏，绝不静默降级为「未登录」）。
     * 「文件不存在 / 该账户无记录」= [CredentialState.Absent] → null。
     */
    override suspend fun load(accountKey: String?): StoredCredential? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val state = readState()
            if (state is ContainerRead.Err) {
                throw IllegalStateException("凭据容器不可读：${state.reason}")
            }
            val container = (state as? ContainerRead.Ok)?.container ?: return@withLock null
            val key = accountKey ?: container.active?.takeIf { it != NO_ACTIVE } ?: return@withLock null
            container.records[key]
        }
    }

    override suspend fun clear(accountKey: String?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val c = readContainer() ?: return@withLock
            val key = accountKey ?: c.active
            if (key != null) {
                c.records.remove(key)
                if (key == c.active) c.active = NO_ACTIVE
                if (c.records.isEmpty() && c.active == NO_ACTIVE) {
                    runCatching { file.delete() }
                } else {
                    runCatching { writeContainer(c) }
                }
            }
        }
    }

    // ------------------------------------------------------------------ DPAPI 容器读写

    /** 容器读取的三种事实：可读 / 真的没有 / 存在但读不出来（带机器可读类别）。 */
    private sealed interface ContainerRead {
        data class Ok(val container: Container) : ContainerRead
        data object Missing : ContainerRead
        data class Err(val reason: String) : ContainerRead
    }

    /**
     * 解出容器但不做「无记录 vs 解不开」的分档以外的任何策略：
     * 文件不存在 → [ContainerRead.Missing]；存在但 DPAPI 解密/解析失败 → [ContainerRead.Err]（**不抛**，
     * 由调用方决定是抛出（[load] 的 fail-fast）还是降级成 [CredentialState.Unreadable]（[loadState]））。
     */
    private fun readState(): ContainerRead {
        if (!file.exists()) return ContainerRead.Missing
        return try {
            val cipher = file.readBytes()
            if (cipher.isEmpty()) return ContainerRead.Missing
            val plain = Crypt32Util.cryptUnprotectData(cipher, UI_FORBIDDEN)
            val text = String(plain, Charsets.UTF_8)
            parseContainer(text)?.let { ContainerRead.Ok(it) }
                ?: ContainerRead.Err("container_format_invalid")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ContainerRead.Err("dpapi_decrypt_failed")
        }
    }

    /**
     * 解密并解析整份容器；文件不存在 → null（真未登录）。
     * 🔴 存在但 DPAPI 解密/解析失败 → 抛 [IllegalStateException]（跨用户 / 篡改 / 损坏），绝不静默降级。
     */
    private fun readContainer(): Container? {
        return when (val state = readState()) {
            is ContainerRead.Missing -> null
            is ContainerRead.Err -> throw IllegalStateException("DPAPI 凭据容器不可读：${state.reason}")
            is ContainerRead.Ok -> state.container
        }
    }

    /** 明文容器 → DPAPI 加密 → 临时文件 + 原子替换落盘。 */
    private fun writeContainer(c: Container): Boolean {
        val plain = renderContainer(c).toByteArray(Charsets.UTF_8)
        val cipher = Crypt32Util.cryptProtectData(plain, UI_FORBIDDEN)
        val tmp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
        try {
            file.parentFile?.mkdirs()
            tmp.writeBytes(cipher)
            val target = file.toPath()
            java.nio.file.Files.move(
                tmp.toPath(), target,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }
    }

    // ------------------------------------------------------------------ 容器文本协议（复用 Android 扁平 JSON payload）

    private class Container(
        var active: String? = NO_ACTIVE,
        val records: LinkedHashMap<String, StoredCredential> = LinkedHashMap(),
    )

    private fun renderContainer(c: Container): String = buildString {
        append(CONTAINER_MAGIC).append('\n')
        append(LINE_ACTIVE_PREFIX).append(c.active ?: NO_ACTIVE).append('\n')
        for (cred in c.records.values) {
            append(LINE_REC_PREFIX).append(encodePayload(cred)).append('\n')
        }
    }

    private fun parseContainer(text: String): Container? {
        val lines = text.split('\n')
        if (lines.firstOrNull()?.trim() != CONTAINER_MAGIC) return null
        val c = Container()
        for (raw in lines.drop(1)) {
            val line = raw.trimEnd('\r')
            when {
                line.startsWith(LINE_ACTIVE_PREFIX) ->
                    c.active = line.removePrefix(LINE_ACTIVE_PREFIX).ifBlank { NO_ACTIVE }
                line.startsWith(LINE_REC_PREFIX) -> {
                    val json = line.removePrefix(LINE_REC_PREFIX)
                    val map = parseFlatObject(json) ?: return null
                    val key = map["ak"]?.nullIfBlank() ?: return null
                    val cred = decodePayload(json, key) ?: continue
                    c.records[key] = cred
                }
            }
        }
        return c
    }

    // ------------------------------------------------------------------ payload 编解码（与 Android 逐字一致的扁平 JSON）

    private fun encodePayload(c: StoredCredential): String = buildString {
        append('{')
        append("\"ak\":").append(jsonString(c.accountKey)).append(',')
        append("\"uid\":").append(jsonString(c.gameUid)).append(',')
        append("\"stoken\":").append(jsonString(c.stoken)).append(',')
        append("\"ticket\":").append(jsonString(c.loginToken)).append(',')
        append("\"ugc\":").append(jsonString(c.ugcToken)).append(',')
        append("\"ugc_exp\":").append(c.ugcTokenExpireAt).append(',')
        append("\"st_exp\":").append(c.stokenExpireAt).append(',')
        append("\"upd\":").append(c.updatedAt).append(',')
        append("\"upd_el\":").append(c.updatedAtElapsedRealtime).append(',')
        append("\"ck\":").append(jsonString(c.cookieString)).append(',')
        append("\"aid\":").append(jsonString(c.accountId)).append(',')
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
            updatedAtElapsedRealtime = map["upd_el"]?.toLongOrNull() ?: 0L,
            cookieString = map["ck"]?.nullIfBlank(),
            accountId = map["aid"]?.nullIfBlank(),
            stokenCookie = map["sck"]?.nullIfBlank(),
            region = map["rg"]?.nullIfBlank(),
        )
        return if (cred.stoken == null && cred.loginToken == null &&
            cred.ugcToken == null && cred.cookieString == null && cred.stokenCookie == null
        ) {
            null
        } else {
            cred
        }
    }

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

    // ------------------------------------------------------------------ helpers

    private fun sha256Hex(seed: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray(Charsets.UTF_8))
            .toHex()

    private fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        return sb.toString()
    }

    private fun String?.nullIfBlank(): String? = if (isNullOrBlank()) null else this
}

/**
 * 桌面端工厂 actual：忽略 `context`，确保 PlatformEnv 已装后用其 filesDir 定位密文文件。
 * 接口 + 同名工厂并存 ⇒ `CredentialStore(null)` 解析到此工厂（照 Android 调用点签名，业务零改动）。
 */
actual fun CredentialStore(context: Any?): CredentialStore {
    ArcoRuntime.install(DesktopPlatformEnv())
    return DesktopCredentialStore(File(ArcoRuntime.platform.filesDirPath(), CREDENTIAL_FILE))
}
