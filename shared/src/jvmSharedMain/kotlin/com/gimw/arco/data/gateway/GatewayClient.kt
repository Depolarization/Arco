package com.gimw.arco.data.gateway

import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.data.auth.UgcCallCredential
import com.gimw.arco.data.auth.UgcCredentialFailure
import com.gimw.arco.data.auth.UgcCredentialUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * UGC 业务网关只读客户端（protobuf over HTTP，仅 POST 官方 levels 前缀下的只读查询）。
 *
 * 主机、前缀与必需头取自本工程权威研究结论（§8.2「UGC 网关调用规范定稿」，实测）：
 * - host = `ugc-api.mihoyo.com`（**不是** `api-takumi.mihoyo.com`）；
 * - 前缀 = `/ugc_gateway/v1/`（旧实现漏了 `/v1`）；
 * - 鉴权 = `X-Rpc-Ugc_hk4e_token` 头（token **走头**，不在 query）；
 * - 必需头共 4 个：`X-Rpc-device_id` / `X-Rpc-Ugc_hk4e_token` /
 *   `X-Rpc-Ugc_login_uid` / `X-Rpc-Ugc_login_region`，缺任一 → `-1000433`。
 *
 * 🔴 **token 失效自愈**（R12A4）：本地 TTL 说「有效」与官方「认得这条 token 但不认它是有效的」
 * 可以同时成立（R12A3 实测：剩余 8.54 h、三处页面全错误态）。那种情况下凭 [credentialProvider]
 * 永远会拿回同一条被拒的 token ⇒ 页面卡死到 TTL 自然过期。本类在每一发响应上做**顶层**信号扫描，
 * 命中完整的 [TOKEN_INVALID_SIGNAL] ⇒ 调凭据自带的 `onInvalid()` 作废缓存 token ⇒ **硬重试一次**
 * （重试重新走 `credentialProvider()`，此时才真正重签）。只认这一个码，其余 `UGC_ERROR_*` 照旧
 * 由各子类 `ensureNoErrorSignal` 抛；重试次数写死 [MAX_TOKEN_RETRY]=1，不可配置、不得放大。
 *
 * 🔴 **进程级连败封顶**（R12A10 / M6）：[MAX_TOKEN_RETRY] 只是**每发** `postProto` 的上界，
 * 「重签后仍被拒」时每一发新请求都会各作废一次 ⇒ 全进程无限次作废/重签。故再加一个跨实例
 * （companion 静态、[AtomicInteger]）的 [consecutiveTokenInvalidations]：**连续作废且中间没有任何一次
 * 成功读取**累计达 [MAX_PROCESS_TOKEN_INVALIDATIONS] 即**停手作废旧路径、把响应如实交回子类抛异常**
 * （不吞成空数据）。上限取 1，只会让总作废次数**更少**（现状是每发各一次），绝不放大重试。一次
 * 成功读取即 [consecutiveTokenInvalidations] 归零。本类实例有多个（各客户端各一个），计数在进程内共享。
 *
 * 🔴 **凭据不可用的三种事实分档**（R12A10 / M4）：`credentialProvider()` 取不到 token 时不再一律
 * 抛「未登录或凭据缺失」，而是按 [UgcCredentialUnavailableException] 翻译成三种脱敏标记，各配一句真实文案：
 * [CREDENTIAL_MISSING_MARKER]（真没凭据 ⇒ 引导登录）、[CREDENTIAL_RETRY_MARKER]（换取失败、旧凭据未动 ⇒
 * 登录态仍在，**不得**引导扫码）、[CREDENTIAL_PERSIST_MARKER]（落盘失败、save 会清理该账户 ⇒ 不谎报存活）。
 * 标记串是本工程自有常量，不含官方 retcode、不含任何凭据内容。
 *
 * 红线：
 * - 只打 [ALLOWED_HOSTS] 白名单内的官方主机；凭据头仅在构造请求时加到白名单 URL 上，
 *   绝不随重定向或任何其他主机外传（禁跟随重定向，3xx 直接失败）。
 * - 串行节流：相邻请求间隔不短于 [THROTTLE_MS]（自愈重试也算一发，同样过节流）。
 * - 单关读取失败即停：抛出脱敏异常，并对后续请求做指数退避冷却。
 * - 异常消息与日志不含 URL 查询串、token、cookie、device_id、原始 protobuf。
 */
class GatewayClient(
    private val credentialProvider: suspend () -> UgcCallCredential?,
    private val deviceIdProvider: suspend () -> String,
) {

    companion object {
        /** 官方 UGC 业务主机（§8.2 实测）。 */
        private val ALLOWED_HOSTS = setOf("ugc-api.mihoyo.com")

        /** 官方业务前缀（§8.2 实测；旧值 `/ugc_gateway` 缺 `/v1`）。 */
        private const val API_PREFIX = "/ugc_gateway/v1"

        // 必需头名（§8.2 实测表）。
        private const val UGC_TOKEN_HEADER = "X-Rpc-Ugc_hk4e_token"
        private const val UGC_UID_HEADER = "X-Rpc-Ugc_login_uid"
        private const val UGC_REGION_HEADER = "X-Rpc-Ugc_login_region"
        private const val DEVICE_ID_HEADER = "X-Rpc-device_id"
        private const val PROTO_MEDIA_TYPE = "application/x-protobuf"
        private const val USER_AGENT = "Arco/0.1 (Android; read-only)"

        private const val THROTTLE_MS = 350L
        private const val BASE_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 30_000L

        /** 自愈日志 tag（只记布尔/长度/次数，绝不记 token 值）。 */
        private const val TAG = "ArcoGateway"

        /**
         * token 失效信号的**完整**字面值（实抓位置：顶层 f6 / f5，随端点而异故不认字段号）。
         *
         * 🔴 按**全等**而非前缀匹配：本域响应正文里含有用户自撰的关卡名/简介，前缀匹配会误伤；
         * 全等 + 只看顶层字段，嵌套正文里的同名字节也顶不掉判定。
         * 其余 `UGC_ERROR_*`（权益不足、缺必需头等）与「缓存 token 被拒」无关 ⇒ 不触发自愈。
         */
        private const val TOKEN_INVALID_SIGNAL = "UGC_ERROR_UGC_TOKEN_INVALID"

        /**
         * 自愈重试次数**硬上限**。写死为常量，不做成参数、不读配置：
         * token 无效也可能是「真需要重新登录」，放大重试只会打爆服务端并把一次读放大成 N 次。
         */
        private const val MAX_TOKEN_RETRY = 1

        /** 作废 → 重签 → 重发之间的极短退避（只等这一发，不做指数退避、不引入退避库）。 */
        private const val TOKEN_RETRY_BACKOFF_MS = 500L

        /**
         * 「真的没有可用凭据」的脱敏标记（R12A10 / M4）。取值为**历史字面量**且与
         * `DiscoverViewModel.MISSING_CREDENTIAL_MARKER` 保持逐字一致 ⇒ 引导登录的既有分档不受影响。
         * public 供 `ui/Common.kt` 的 `redactedCause` 引用（M4 共享文案解析，见派单允许项）。
         */
        const val CREDENTIAL_MISSING_MARKER = "未登录或凭据缺失"

        /**
         * 「已登录、但这次向官方**换取**新 token 失败（网络 / 官方拒绝）」的脱敏标记（R12A10 / M4）。
         * 这条路径**从不落盘** ⇒ 旧凭据原封不动还在盘上 ⇒ 登录态确实仍在。刻意**不含** `UGC_ERROR` /
         * `未登录或凭据缺失` / `响应解析失败` / `凭据未能保存` 任一子串 ⇒ 不会被 `DiscoverViewModel.classifyFailure`
         * 误判成「引导扫码」，而是落到通用分支去读 `redactedCause` 的「稍后重试、无需重新扫码」文案。
         */
        const val CREDENTIAL_RETRY_MARKER = "凭据续期失败"

        /**
         * 「换取成功但**落盘失败**」的脱敏标记（R12A10 / M4）。与 [CREDENTIAL_RETRY_MARKER] **刻意分开**：
         * 续期落盘走 [CredentialStore.save]，其失败分支按既有语义会 `deleteEntries` 清掉该账户密文与
         * Keystore 密钥（本工程唯一「该删」的路径是 logout，这里是**失败清理**而非登出，二者都触达删除）。
         * ⇒ 这种情形下**不能**如实宣称「登录态仍在本机、无需扫码」，故给独立的第三档文案，
         * 诚实说明「可能需重新登录」，既不谎报存活、也不无条件赶用户去扫码。同样避开上面几个子串。
         */
        const val CREDENTIAL_PERSIST_MARKER = "凭据未能保存"

        /**
         * 进程级「连续作废且中间无成功读取」的封顶（R12A10 / M6）。取 1：同一进程内一次自愈作废之后，
         * 若没有任何一次成功读取，第 2 次作废请求一律**停手**、如实交回子类报错。这是「[MAX_TOKEN_RETRY]
         * 只封顶单发」的补集——把**跨请求**的作废总次数也封顶。只减不增（现状每发各作废一次）。
         */
        private const val MAX_PROCESS_TOKEN_INVALIDATIONS = 1

        /**
         * 跨 [GatewayClient] 实例共享的连续作废计数（companion 静态 ⇒ 进程内一份，[AtomicInteger] 保计数本身不丢更新）。
         * 一次成功读取即归零；达 [MAX_PROCESS_TOKEN_INVALIDATIONS] 后在 [requestWithTokenSelfHeal] 里停手作废旧路径。
         */
        private val consecutiveTokenInvalidations = AtomicInteger(0)

        /**
         * 响应体上限。本客户端的响应是 protobuf 二进制，且只用于本人记录/时长/逐局流水这类
         * 按页返回的只读查询，按接口性质推断量级在数十 KB 以内（**未经实测**，
         * 网关主机与 URL 前缀本身也是链路推断）；二进制比同信息的 JSON 更紧凑，
         * 因此取比最宽的百科客户端更小的 2 MiB，相对推断量级仍有一个数量级以上余量。
         */
        private const val MAX_BODY_BYTES = 2L * 1024 * 1024
        private const val BODY_CHUNK_BYTES = 8192
    }

    /** 对外统一异常：消息已脱敏。 */
    class GatewayException(message: String, cause: Throwable? = null) : Exception(message, cause)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val mutex = Mutex()
    private var lastRequestAtNs = 0L
    private var consecutiveFailures = 0
    private var cooldownUntilNs = 0L

    /**
     * POST protobuf 请求并返回响应字节。仅允许 [gatewayPath] 形式的官方只读路径。
     * 失败即抛出脱敏异常并进入退避冷却；成功一次即清零失败计数。
     * [expectedUid] 非空时，每次取凭据（含 token 自愈重试）都必须仍属于该账号，否则拒绝发请求。
     */
    suspend fun postProto(
        gatewayPath: String,
        requestBody: ByteArray,
        expectedUid: String? = null,
    ): ByteArray {
        return mutex.withLock {
            try {
                validatePath(gatewayPath)
                val bytes = requestWithTokenSelfHeal(gatewayPath, requestBody, expectedUid)
                consecutiveFailures = 0
                cooldownUntilNs = 0L
                consecutiveTokenInvalidations.set(0)
                bytes
            } catch (e: CancellationException) {
                throw e
            } catch (e: GatewayException) {
                throw e
            } catch (e: IllegalArgumentException) {
                throw GatewayException("请求被拒绝", e)
            } catch (e: Exception) {
                throw GatewayException(sanitize(e), e)
            }
        }
    }

    /**
     * 一发请求 + 「token 失效 → 作废 → 重发」的一次性自愈。
     */
    private suspend fun requestWithTokenSelfHeal(
        gatewayPath: String,
        requestBody: ByteArray,
        expectedUid: String?,
    ): ByteArray {
        var tokenRetries = 0
        while (true) {
            awaitPacing()
            val credential = issueCredential()
            if (expectedUid != null && credential.uid != expectedUid) {
                throw GatewayException("账号已切换，本次请求已取消")
            }
            val deviceId = deviceIdProvider()
            val bytes = try {
                val request = buildRequest(gatewayPath, requestBody, credential, deviceId)
                withContext(Dispatchers.IO) { execute(request) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GatewayException) {
                onReadFailure()
                throw e
            } catch (e: Exception) {
                onReadFailure()
                throw GatewayException(sanitize(e), e)
            }
            if (!containsTokenInvalidSignal(bytes)) return bytes
            ArcoLog.w(TAG, "顶层命中 token 失效信号：path=$gatewayPath 已重试=$tokenRetries/$MAX_TOKEN_RETRY")
            if (tokenRetries >= MAX_TOKEN_RETRY) {
                ArcoLog.w(TAG, "重试已达硬上限 ⇒ 不再重发：path=$gatewayPath")
                return bytes
            }
            if (consecutiveTokenInvalidations.get() >= MAX_PROCESS_TOKEN_INVALIDATIONS) {
                ArcoLog.w(TAG, "进程级连续作废已达上限($MAX_PROCESS_TOKEN_INVALIDATIONS)，中间无成功读取 ⇒ 停手作废旧路径、如实交回：path=$gatewayPath")
                return bytes
            }
            if (!credential.onInvalid()) {
                ArcoLog.w(TAG, "作废未改变状态 ⇒ 不重试：path=$gatewayPath")
                return bytes
            }
            consecutiveTokenInvalidations.incrementAndGet()
            tokenRetries++
            ArcoLog.i(TAG, "自愈重发第 $tokenRetries 次：path=$gatewayPath（缓存 token 已作废，重新取凭据会走纯服务端重签）")
            delay(TOKEN_RETRY_BACKOFF_MS)
        }
    }

    private suspend fun issueCredential(): UgcCallCredential = try {
        credentialProvider() ?: throw GatewayException(CREDENTIAL_MISSING_MARKER)
    } catch (e: CancellationException) {
        throw e
    } catch (e: UgcCredentialUnavailableException) {
        throw GatewayException(credentialFailureMarker(e.failure), e)
    }

    private fun credentialFailureMarker(failure: UgcCredentialFailure): String = when (failure) {
        UgcCredentialFailure.NoCredential -> CREDENTIAL_MISSING_MARKER
        UgcCredentialFailure.RefreshFailed -> CREDENTIAL_RETRY_MARKER
        UgcCredentialFailure.PersistFailed -> CREDENTIAL_PERSIST_MARKER
    }

    private suspend fun awaitPacing() {
        val now = System.nanoTime()
        val cooldownLeftMs = (cooldownUntilNs - now) / 1_000_000L
        if (cooldownLeftMs > 0) delay(cooldownLeftMs)
        val throttleWait = THROTTLE_MS - (System.nanoTime() - lastRequestAtNs) / 1_000_000L
        if (lastRequestAtNs != 0L && throttleWait > 0) delay(throttleWait)
        lastRequestAtNs = System.nanoTime()
    }

    private fun buildRequest(
        gatewayPath: String,
        requestBody: ByteArray,
        credential: UgcCallCredential,
        deviceId: String,
    ): Request {
        val host = ALLOWED_HOSTS.first()
        val request = Request.Builder()
            .url("https://$host$API_PREFIX/$gatewayPath")
            .header("User-Agent", USER_AGENT)
            .header("X-Rpc-Language", "zh-cn")
            .header(UGC_TOKEN_HEADER, credential.token)
            .header(UGC_UID_HEADER, credential.uid)
            .header(UGC_REGION_HEADER, credential.region)
            .header(DEVICE_ID_HEADER, deviceId)
            .post(requestBody.toRequestBody(PROTO_MEDIA_TYPE.toMediaType()))
            .build()
        check(request.url.host in ALLOWED_HOSTS) { "非官方主机请求被拒绝" }
        return request
    }

    private fun validatePath(gatewayPath: String) {
        require(gatewayPath.isNotBlank()) { "path 不能为空" }
        require(gatewayPath.none { it <= ' ' || it == '\\' }) { "path 含非法字符" }
        require(!gatewayPath.startsWith("/")) { "path 必须为相对段，不得以 / 开头" }
        require(!gatewayPath.split('/').any { it == ".." || it == "." }) { "path 含相对路径段" }
    }

    private fun containsTokenInvalidSignal(body: ByteArray): Boolean {
        if (indexOfAscii(body, TOKEN_INVALID_SIGNAL) < 0) return false
        return try {
            ProtoCodec.parse(body).any {
                it.wireType == ProtoCodec.WIRE_LENGTH_DELIMITED &&
                    String(it.bytesValue, Charsets.UTF_8) == TOKEN_INVALID_SIGNAL
            }
        } catch (e: ProtoCodec.MalformedProtoException) {
            false
        }
    }

    private fun indexOfAscii(body: ByteArray, needle: String): Int {
        val n = needle.toByteArray(Charsets.US_ASCII)
        if (n.isEmpty() || body.size < n.size) return -1
        outer@ for (i in 0..body.size - n.size) {
            for (j in n.indices) {
                if (body[i + j] != n[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun onReadFailure() {
        consecutiveFailures++
        val backoff = minOf(
            MAX_BACKOFF_MS,
            BASE_BACKOFF_MS shl (consecutiveFailures - 1).coerceAtMost(14),
        )
        cooldownUntilNs = System.nanoTime() + backoff * 1_000_000L
    }

    private fun execute(request: Request): ByteArray {
        client.newCall(request).execute().use { response ->
            if (response.request.url.host !in ALLOWED_HOSTS) {
                throw GatewayException("重定向或非官方主机响应被拒绝")
            }
            if (response.code in 300..399) {
                throw GatewayException("重定向被拒绝（HTTP ${response.code}）")
            }
            if (!response.isSuccessful) {
                throw GatewayException("请求失败（HTTP ${response.code}）")
            }
            return response.body?.let { readBounded(it) }
                ?: throw GatewayException("空响应")
        }
    }

    private fun readBounded(body: ResponseBody): ByteArray {
        val declared = body.contentLength()
        if (declared != -1L && declared > MAX_BODY_BYTES) {
            throw GatewayException("响应体超过大小上限")
        }
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(BODY_CHUNK_BYTES)
        val input = body.byteStream()
        var total = 0L
        while (true) {
            val read = input.read(chunk)
            if (read == -1) break
            total += read.toLong()
            if (total > MAX_BODY_BYTES) {
                throw GatewayException("响应体超过大小上限")
            }
            out.write(chunk, 0, read)
        }
        return out.toByteArray()
    }

    private fun sanitize(e: Throwable): String = when {
        e is IOException -> "网络请求失败"
        e is IllegalStateException -> "请求被拒绝"
        else -> "请求异常"
    }
}
