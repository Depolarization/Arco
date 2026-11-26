package com.gimw.arco.data.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 鉴权链路的唯一 HTTP 出口：官方主机白名单 + 禁重定向 + 串行节流 + 异常脱敏。
 *
 * 只允许 [HOST_PASSPORT] / [HOST_TAKUMI] / [HOST_TAKUMI_RECORD] 三台官方主机；凭据 header 只在目标主机命中白名单时附加，
 * 绝不随图片、仓库链接或重定向外传（followRedirects / followSslRedirects 均关闭，3xx 直接判失败）。
 * 全局 Mutex 串行并强制最小间隔，避免并发轮询打爆官方接口。串行状态是本类 companion 里的
 * 进程级字段（[throttleMutex] / [lastRequestAtNs]）：本类多处各自 new，若挂在实例上则
 * 「全局」不成立，多实例并存时聚合请求率会翻倍。
 * 对外只抛 [AuthException]，消息里没有 URL、查询串、token、cookie、authkey 或原始响应体。
 */
class AuthHttp {

    companion object {
        /** 通行证二维码登录主机。 */
        const val HOST_PASSPORT = "passport-api.miyoushe.com"

        /** 绑定 / genAuthKey 与 ugc_token 换取主机。 */
        const val HOST_TAKUMI = "api-takumi.mihoyo.com"

        /**
         * 原神战绩**只读**主机。用途只有一个：`getGameRecordCard` 发现与凭据同账号的
         * 原神角色 UID（`binding/api/genAuthKey` 要求 game_uid 与凭据同账号，
         * 给错会返回 `1016 角色还未绑定通行证账号`）。
         * 本工程在该主机上**不做任何写操作**。
         */
        const val HOST_TAKUMI_RECORD = "api-takumi-record.mihoyo.com"

        /**
         * UGC 鉴权主机。用途只有两个只读换取：`ugc_login/v1/client/ugc_token`
         * （authkey → ugc_token）。**不是** `api-takumi.mihoyo.com` ——
         * 该端点只在 `ugc-api.mihoyo.com` 上成立（本工程权威研究结论 §8.30 实测）。
         */
        const val HOST_UGC_API = "ugc-api.mihoyo.com"

        /**
         * 通行证 **App 版**会话主机。用途：`account/ma-cn-session/app/exchange`
         * —— 用 stoken 换 `ltoken_v2`（§8.38 A 实测 `dst_token_type=2` → `v2_` 前缀 104 字符）。
         *
         * 与 [HOST_PASSPORT]（`miyoushe.com`，二维码登录用）是**两台不同的主机**：
         * exchange 端点在 `.mihoyo.com` 上成立。**只做只读换取**，不做任何写操作。
         */
        const val HOST_PASSPORT_MIHOYO = "passport-api.mihoyo.com"

        /**
         * 原神**赛事域**只读主机（头像下载工具 · 大世界通道，2026-10-25 实测）。
         * 用途只有一个：`event/geniusinvokationtcg/other_home_page` —— 查任意玩家的
         * 大世界资料头像（`page_info.avatar_url`）。需要 badge login 换来的 `e_hk4e_token` cookie，
         * 纯 GET、不做任何写操作。
         */
        const val HOST_HK4E_EVENT = "hk4e-api.mihoyo.com"

        /**
         * 千星头像 CDN（头像下载工具 · 千星通道）。`creator/home_info` 的 `avatarFullKey`
         * 拼成 `https://<本主机>/<key>` 即原图，**公开无鉴权**（spec §2.7 / D-18 既有口径）。
         */
        const val HOST_AVATAR_CDN = "cngf01-picture-download.yuanshen.com"

        /**
         * 大世界头像镜像 CDN（头像下载工具）。赛事域 `avatar_url` 指向本主机
         * （hk4e item_icon 静态资源，公开无鉴权）；镜像懒加载，可能先 404 后 200 ⇒ 下载需带重试。
         */
        const val HOST_WEBSTATIC = "act-webstatic.mihoyo.com"

        private val ALLOWED_HOSTS = setOf(
            HOST_PASSPORT,
            HOST_PASSPORT_MIHOYO,
            HOST_TAKUMI,
            HOST_TAKUMI_RECORD,
            HOST_UGC_API,
            HOST_HK4E_EVENT,
            HOST_AVATAR_CDN,
            HOST_WEBSTATIC,
        )

        private const val JSON_MEDIA_TYPE = "application/json; charset=utf-8"
        private const val USER_AGENT = "Arco/0.1 (Android; read-only auth)"
        private const val THROTTLE_MS = 500L
        private const val RET_OK = 0

        /**
         * 响应体上限。鉴权链路的响应都是小 JSON（二维码状态、authkey、ugc_token），
         * 按接口性质推断正常响应在数十 KB 以内（该量级**未经实测**，本次只做静态加固）；
         * 1 MiB 相对推断量级留出约两个数量级余量，再大只可能是异常，绝不继续往内存里读。
         */
        private const val MAX_BODY_BYTES = 1L * 1024 * 1024
        private const val BODY_CHUNK_BYTES = 8192

        /**
         * 图片下载（头像下载工具 `getBytes`）的响应体上限。
         *
         * 与 [MAX_BODY_BYTES] 分开定档：头像原图（大世界 item_icon 镜像实测 ~118 KB PNG、
         * 千星头像 CDN 同量级）远小于此值，8 MiB 已留两个数量级余量；
         * 官方头像不可能更大，超限只可能是异常响应，绝不继续往内存里读。
         */
        const val MAX_IMAGE_BYTES = 8L * 1024 * 1024

        // 节流状态挂在 companion：进程级唯一，才能让类文档宣称的「全局串行 + 最小间隔」成立。
        // 只在 [throttleMutex] 临界区内读写 [lastRequestAtNs]，因此不需要额外的可见性修饰。
        private val throttleMutex = Mutex()
        private var lastRequestAtNs = 0L
    }

    /** 鉴权统一异常：消息已脱敏，[code] 供 UI 分流。 */
    class AuthException(
        val code: AuthErrorCode,
        message: String,
        val retcode: Int? = null,
        cause: Throwable? = null,
    ) : Exception(message, cause)

    /**
     * 响应体 + 响应头。
     *
     * 用于需要从 Set-Cookie 等响应头中提取信息的场景（如 queryQRLoginStatus 的凭据在 Set-Cookie 里）。
     * [headers] 的 key 大小写保留原始形式；同名头可能有多个值（如多次 Set-Cookie），用 List 保留全部。
     */
    data class Response(
        val json: JsonObject,
        val headers: Map<String, List<String>>,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    // ------------------------------------------------------------------ 请求入口

    /**
     * POST JSON；[credentialHeaders] 的 header 只在该 host 命中白名单时才附加。
     * [body] 为 null 时发送空 body（用于官方 createQRLogin 等无 body 端点）。
     */
    suspend fun postJson(
        host: String,
        path: String,
        body: JsonObject? = null,
        headers: Map<String, String> = emptyMap(),
    ): JsonObject = request(host, path, "POST", body?.toString(), headers)

    /**
     * POST **原始 JSON 字符串**：[body] 原样发出，不再经 [JsonObject] 重新序列化。
     *
     * 存在的唯一理由：passport SDK 的 `app/exchange` 用 DS 覆盖 body 原文，
     * 签名输入与实际请求必须逐字符一致；若先把字符串解析成 [JsonObject] 再 toString()，
     * 键序/转义的微小差异都会让签名校验失败。主机白名单、节流与脱敏与普通 POST 完全相同。
     */
    suspend fun postJsonWithRawBody(
        host: String,
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): JsonObject = request(host, path, "POST", body, headers)

    /**
     * POST JSON 并同时返回响应头（用于 queryQRLoginStatus 等凭据在 Set-Cookie 里的端点）。
     * [body] 为 null 时发送空 body。
     */
    suspend fun postJsonWithHeaders(
        host: String,
        path: String,
        body: JsonObject? = null,
        headers: Map<String, String> = emptyMap(),
    ): Response = requestFull(host, path, "POST", body?.toString(), headers)

    /** GET；查询串由调用方拼好，本函数只负责白名单、节流与脱敏。 */
    suspend fun getJson(
        host: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): JsonObject = execute(host, path, "GET", null, headers, query).json

    /**
     * GET，查询串**原样**传入（不再由本类编码）。
     *
     * 存在的唯一理由：`ugc_token` 端点的查询串要参与 `DS2` 签名，
     * 签名覆盖的 `q` 必须与**实际发出的查询串逐字符相同**。若交给本类用 `URLEncoder`
     * 重新编码，签名的输入与实际请求就会不一致（两者对 `/`、`+` 的处理不同）。
     * 因此这里把「构造查询串」的责任交给调用方，本类只做白名单与非法字符校验。
     */
    suspend fun getJsonRawQuery(
        host: String,
        path: String,
        rawQuery: String,
        headers: Map<String, String> = emptyMap(),
    ): JsonObject = execute(host, path, "GET", null, headers, rawQuery = rawQuery).json

    /**
     * GET **二进制**响应体（头像下载工具用）：图片字节。
     *
     * 与 JSON 入口共用同一套约束：全局 Mutex 串行 + 500ms 节流 + 禁重定向 + 主机白名单，
     * 响应体上限为 [MAX_IMAGE_BYTES]（见其注释，与 JSON 路径的 [MAX_BODY_BYTES] 分开定档）。
     * 非白名单主机 / 重定向 / 非 2xx / 超限一律抛 [AuthException]（消息已脱敏）。
     */
    suspend fun getBytes(
        host: String,
        path: String,
        headers: Map<String, String> = emptyMap(),
    ): ByteArray = throttleMutex.withLock {
        try {
            // URL 构造落在本 try 内的理由与 [execute] 相同：白名单校验异常要收敛成固定类别。
            val url = buildUrl(host, path)
            val wait = THROTTLE_MS - (System.nanoTime() - lastRequestAtNs) / 1_000_000L
            if (lastRequestAtNs != 0L && wait > 0) delay(wait)
            lastRequestAtNs = System.nanoTime()
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                // 图片不是 JSON：Accept 显式放开，不沿用 JSON 入口的 application/json。
                .header("Accept", "*/*")
            headers.forEach { (k, v) -> builder.header(k, v) }
            withContext(Dispatchers.IO) { sendBounded(builder.build(), MAX_IMAGE_BYTES).first }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException) {
            throw e
        } catch (e: Exception) {
            throw AuthException(AuthErrorCode.NETWORK_FAILED, sanitize(e))
        }
    }

    /** 拼官方 URL；只接受白名单 host，其他一律拒绝。 */
    fun buildUrl(
        host: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        rawQuery: String? = null,
    ): String {
        require(host in ALLOWED_HOSTS) { "非官方主机被拒绝" }
        // path 目前全部来自本包的编译期常量（AuthManager 的 genAuthKey / ugc_token，
        // QrLoginSession 的 createQRLogin / queryStatus），常量本身不可能越界，所以现状不构成漏洞。
        // 这两条是防御性前置校验：万一将来有人传入运行期字符串（用户输入、配置、响应字段），
        // 以 `/` 开头挡掉 `//evil.com/x` 这类被 HttpUrl 解析成「换 host/协议相对」的写法，
        // 控制字符与反斜杠则挡掉 `\` 分隔、CRLF 注入这类会让 URL 与白名单判定不一致的写法。
        // 抛 IllegalArgumentException 是安全的：[sanitize] 会收敛成固定短语「请求被拒绝」，不外泄 path。
        require(path.startsWith("/")) { "path 必须以 / 开头" }
        require(path.none { it <= ' ' || it == '\\' }) { "path 含非法字符" }
        val sb = StringBuilder("https://").append(host).append(path)
        if (rawQuery != null) {
            // 原样查询串同样要挡住空白/反斜杠/`#`：`#` 会把其后内容变成 fragment，
            // 使「签名的 q」与「服务端收到的 query」不一致。
            require(rawQuery.none { it <= ' ' || it == '\\' || it == '#' }) { "查询串含非法字符" }
            if (rawQuery.isNotEmpty()) sb.append('?').append(rawQuery)
        } else if (query.isNotEmpty()) {
            sb.append('?')
            query.entries.forEachIndexed { index, (k, v) ->
                if (index > 0) sb.append('&')
                sb.append(enc(k)).append('=').append(enc(v))
            }
        }
        return sb.toString()
    }

    /** retcode 校验：非 0 一律转成分类异常，消息只保留错误码。 */
    fun requireRetcode(root: JsonObject): Int {
        val retcode = root.intOf("retcode") ?: run {
            throw AuthException(AuthErrorCode.PROTOCOL_CHANGED, "响应缺少 retcode 字段")
        }
        if (retcode != RET_OK) {
            throw AuthException(classifyRetcode(retcode), "服务返回错误码 $retcode", retcode)
        }
        return retcode
    }

    /**
     * 错误码分类：凭据失效 / 网络 / 协议，未知码按协议异常保守处理。
     *
     * 顺序原则：**显式列出的凭据类错误码优先于宽区间**。六位负数区间 `-200000..-100000`
     * 放在最后（兜底 `else` 之前一档），这样后续往上面两组里补充凭据类码时，
     * 不会被先写的区间吃掉。（本次调整是行为等价的：现有 12 个显式码都不落在该区间内，
     * 改变的是「以后加码不会被顺序坑到」。）
     *
     * 为什么本轮**不收窄**这个区间：区间到底覆盖哪些官方错误码没有实测依据，
     * 本工程红线禁止臆测协议；把它收窄成任何猜测的子区间，都会把真正的网关码误判成
     * [AuthErrorCode.PROTOCOL_CHANGED]，比现状更有害。
     *
     * 已知的遗留问题（本轮按边界只改顺序，不改判定结果）：[AuthErrorCode.NETWORK_FAILED]
     * 是非粘滞失败，`ensureFreshToken` 会保留旧凭据并重跑 genAuthKey + ugc_token，
     * 因此真正落在该区间里的凭据类错误码只会一直显示「网络失败，稍后重试」，永远不会引导重新扫码。
     * 建议的后续动作（都需要先拿到实测数据）：
     * 1. 实测收集官方真实错误码后，再据此收窄区间，或把确定属于凭据类的码显式列进上面两组；
     * 2. 或在 `ensureFreshToken` 里对「同一 stoken 连续换取失败」计数，超阈值升级为 `ReloginRequired`。
     */
    fun classifyRetcode(retcode: Int): AuthErrorCode = when (retcode) {
        -100, -101, -200, -300, -31001, -31004, 1005, 1025 -> AuthErrorCode.CREDENTIAL_INVALID
        -1, 400, 401, 403 -> AuthErrorCode.CREDENTIAL_INVALID
        // 区间含义未经实测，仅在「不属于以上任何已知凭据码」时才按网络失败处理。
        in -200000..-100000 -> AuthErrorCode.NETWORK_FAILED
        else -> AuthErrorCode.PROTOCOL_CHANGED
    }

    /** 凭据 header 只在官方主机上附加，防止外泄。 */
    fun credentialHeaders(host: String, vararg pairs: Pair<String, String?>): Map<String, String> {
        if (host !in ALLOWED_HOSTS) return emptyMap()
        return pairs.mapNotNull { (k, v) -> if (v.isNullOrEmpty()) null else k to v }.toMap()
    }

    // ------------------------------------------------------------------ 内部实现

    private suspend fun request(
        host: String,
        path: String,
        method: String,
        body: String?,
        headers: Map<String, String>,
    ): JsonObject = requestFull(host, path, method, body, headers).json

    private suspend fun requestFull(
        host: String,
        path: String,
        method: String,
        body: String?,
        headers: Map<String, String>,
    ): Response = execute(host, path, method, body, headers)

    private suspend fun execute(
        host: String,
        path: String,
        method: String,
        body: String?,
        headers: Map<String, String>,
        query: Map<String, String> = emptyMap(),
        rawQuery: String? = null,
    ): Response = throttleMutex.withLock {
        try {
            // URL 构造必须落在本 try 内：buildUrl 的白名单/path 校验抛 IllegalArgumentException，
            // 若在锁外构造，该异常不会经下面的 catch 收敛成固定类别，会被上层显示成
            // 「登录失败/token 续期失败」而不是「请求被拒绝」，归因错误。
            val url = buildUrl(host, path, query, rawQuery)
            val wait = THROTTLE_MS - (System.nanoTime() - lastRequestAtNs) / 1_000_000L
            if (lastRequestAtNs != 0L && wait > 0) delay(wait)
            lastRequestAtNs = System.nanoTime()

            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("X-Rpc-Language", "zh-cn")
            headers.forEach { (k, v) -> builder.header(k, v) }
            when (method) {
                "POST" -> {
                    // body 为 null 时发送空 body（无 content-type），用于官方 createQRLogin 等无 body 端点。
                    val requestBody = if (body != null) {
                        body.toRequestBody(JSON_MEDIA_TYPE.toMediaType())
                    } else {
                        "".toRequestBody(null)
                    }
                    builder.post(requestBody)
                }
                else -> builder.get()
            }
            val request = builder.build()
            val (text, responseHeaders) = withContext(Dispatchers.IO) { sendFull(request) }
            when (val parsed = json.parseToJsonElement(text)) {
                is JsonObject -> Response(parsed, responseHeaders)
                else -> throw AuthException(AuthErrorCode.PROTOCOL_CHANGED, "响应格式异常")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException) {
            throw e
        } catch (e: Exception) {
            throw AuthException(AuthErrorCode.NETWORK_FAILED, sanitize(e))
        }
    }

    /**
     * 发送请求并返回响应体文本 + 响应头（JSON 路径专用包装）。
     *
     * 响应头以 `Map<String, List<String>>` 形式返回：同名头（如多次 Set-Cookie）保留全部值，
     * key 大小写保留原始形式。供 [QrLoginSession] 从 Set-Cookie 中提取凭据。
     */
    private fun sendFull(request: Request): Pair<String, Map<String, List<String>>> {
        val (bytes, headers) = sendBounded(request, MAX_BODY_BYTES)
        return String(bytes, Charsets.UTF_8) to headers
    }

    /**
     * [sendFull] 的有界字节版本：读响应体原始字节（上限 [maxBytes]）。
     * JSON 路径经 [sendFull] 传 [MAX_BODY_BYTES] 后 UTF-8 解码，行为与单一定档时逐字一致；
     * 图片路径（[getBytes]）传 [MAX_IMAGE_BYTES] 原样取字节。
     */
    private fun sendBounded(
        request: Request,
        maxBytes: Long,
    ): Pair<ByteArray, Map<String, List<String>>> {
        client.newCall(request).execute().use { response ->
            // 请求前与响应后也校验 host：即使底层被替换成会重定向的实现也不能越出白名单。
            val requestHost = request.url.host
            val effectiveHost = response.request.url.host
            if (requestHost !in ALLOWED_HOSTS || effectiveHost !in ALLOWED_HOSTS) {
                throw AuthException(AuthErrorCode.NETWORK_FAILED, "非官方主机请求被拒绝")
            }
            if (response.code in 300..399) {
                throw AuthException(AuthErrorCode.NETWORK_FAILED, "重定向被拒绝（HTTP ${response.code}）")
            }
            if (!response.isSuccessful) {
                val code = response.code
                val err = if (code == 401 || code == 403) AuthErrorCode.CREDENTIAL_INVALID
                else AuthErrorCode.NETWORK_FAILED
                throw AuthException(err, "请求失败（HTTP $code）")
            }
            val headersMap = mutableMapOf<String, List<String>>()
            for (name in response.headers.names()) {
                headersMap[name] = response.headers.values(name)
            }
            val bytes = response.body?.let { readBounded(it, maxBytes) }
                ?: throw AuthException(AuthErrorCode.NETWORK_FAILED, "空响应")
            return bytes to headersMap
        }
    }

    /**
     * 限长读取响应体；超过 [maxBytes] 立即失败，绝不把超大响应整体读进内存。
     *
     * 不用 `ResponseBody.string()`：它会一次性物化整个响应体，超大 body 直接打爆内存。
     * 越界时抛异常而不是静默截断：截断得到的是残缺内容，会被上层误判成「协议变更」，
     * 明确失败才诚实。异常消息为固定短语，不含长度、URL 或任何响应内容。
     */
    private fun readBounded(body: ResponseBody, maxBytes: Long): ByteArray {
        val declared = body.contentLength()
        if (declared != -1L && declared > maxBytes) {
            throw AuthException(AuthErrorCode.NETWORK_FAILED, "响应体超过大小上限")
        }
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(BODY_CHUNK_BYTES)
        val input = body.byteStream()
        var total = 0L
        while (true) {
            val read = input.read(chunk)
            if (read == -1) break
            total += read.toLong()
            if (total > maxBytes) {
                throw AuthException(AuthErrorCode.NETWORK_FAILED, "响应体超过大小上限")
            }
            out.write(chunk, 0, read)
        }
        return out.toByteArray()
    }

    /** 只保留类别，绝不带上 message / URL / 响应体。 */
    private fun sanitize(e: Throwable): String = when (e) {
        is IOException -> "网络请求失败"
        is IllegalStateException, is IllegalArgumentException -> "请求被拒绝"
        else -> "请求异常"
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}

// ------------------------------------------------------------------ JSON 取值（文件级扩展，供本包共用）

fun JsonObject.objOf(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.stringOf(key: String): String? = when (val v = this[key]) {
    null, JsonNull -> null
    is JsonPrimitive -> v.content
    else -> null
}

fun JsonObject.intOf(key: String): Int? = stringOf(key)?.trim()?.toIntOrNull()

fun JsonObject.longOf(key: String): Long? = stringOf(key)?.trim()?.toLongOrNull()

/** data 里第一个非空候选字段（官方字段名未经实测确认时用于宽松取值）。 */
fun JsonObject.firstNonEmpty(vararg keys: String): String? {
    for (k in keys) {
        val v = stringOf(k)
        if (!v.isNullOrBlank()) return v
    }
    return null
}

/** data 里第一个可用的正数秒数字段。 */
fun JsonObject.firstPositiveLong(vararg keys: String): Long? {
    for (k in keys) {
        val v = longOf(k) ?: stringOf(k)?.trim()?.toLongOrNull()
        if (v != null && v > 0) return v
    }
    return null
}
