package com.gimw.arco.data.update

import com.gimw.arco.domain.ArcoConstants
import java.io.IOException
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 更新清单**验签失败**（不是网络失败）。
 *
 * 🔴 与普通 [IOException] 分开的理由只有一个：它决定上层**能不能降级**。
 *    镜像临时打不开 ⇒ 允许回落到 GitHub Releases API（那是另一个信任锚，且没有攻击信号）；
 *    清单在、签名缺失/不匹配 ⇒ 是「有人想塞一份假清单」的强信号，此时回落到未签名路径
 *    就等于「把四个镜像打挂即可绕过验签」，验签形同虚设。
 */
class ManifestSignatureException(message: String) : IOException(message)

@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("name") val name: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("draft") val draft: Boolean = false,
)

/** 单个镜像的「已验签清单」结果：清单 + 取得它的镜像标签（[UpdateMirror.labelOf]）。 */
data class VerifiedManifest(
    val info: RemoteUpdateInfo,
    val source: String,
)

class UpdateApi(
    http: OkHttpClient,
    private val json: Json,
    // 🔴 内置公钥可注入：单测用现生成的测试密钥对，绝不联网也用不了生产私钥。
    private val pubKeys: Map<String, String> = ArcoConstants.UPDATE_PUBKEYS,
) {
    private val client: OkHttpClient = http.newBuilder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    suspend fun fetchText(url: String, accept: String? = null): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url.toHttpUrl())
            .header("User-Agent", USER_AGENT)
            .apply { accept?.let { header("Accept", it) } }
            .get()
            .build()
        val response = suspendingCall(request)
        response.use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}")
            }
            resp.body?.string() ?: throw IOException("响应体为空")
        }
    }

    /**
     * 取更新清单：**四镜像并行竞速，全部验签成功的候选一并返回**（2026-11-16 T36 §5.2/§5.3 重构）。
     *
     * 旧实现是「顺序试镜像、第一个成功就返回」，两大实测缺陷：
     * ① 超时预算 = 4×2×callTimeout（最坏 ≈4.5 分钟，全程静默；用户等不起就退出，本次检查作废）；
     * ② 首镜像「成功但过期」（jsDelivr `@main` 缓存 ≤12h）直接判「已是最新」——fallback 只在
     *    「失败」时触发，对"成功但过期"无任何纠正（2026-11-15 1.0.5 发布实测主因）。
     * 重构后：
     * - 四镜像**并行**发起，总预算 = 单镜像预算（callTimeout 30→10s 收紧）；每镜像仍是
     *   json+sig 两次请求、**同镜像配对**、先验签后解析、keyId 交叉——这些语义逐字不变；
     * - 返回**全部**验签成功的候选，由 [UpdateChecker] 按 publishedAt/versionCode/水位择优
     *   （陈旧镜像输给新鲜镜像；运维回滚=新 publishedAt+旧版本号也能正确表达）。
     *
     * 🔴 验签规则（`WIN-SECURITY-1.0.2.md` §6.1，不变）：
     * - 清单与签名**必须取自同一个镜像**：各镜像缓存窗口不一致，跨镜像配对必然对不上；
     * - 验签对象是**原始字节**（`fetchText` 的 UTF-8 结果再编码回去），不是「解析后再序列化」
     *   ——后者会被空白/字段序差异打翻；
     * - `keyId` 在签名里取不到（先验签后解析），故**所有内置公钥逐个试**，命中后返回该 keyId，
     *   再与解析出的 `keyId` 交叉校验。
     *
     * 失败语义：全部候选都失败 ⇒ 抛异常——出现过验签类失败 ⇒ 抛 [ManifestSignatureException]
     * （上层据此**禁止降级**到未签名路径）；否则抛普通 [IOException]。
     */
    suspend fun fetchVerifiedManifests(): List<VerifiedManifest> {
        val candidates = UpdateMirror.candidates(UPDATE_JSON_PATH)
        // 每镜像结果独立封装（成功=VerifiedManifest / 失败=Throwable），awaitAll 之后在
        // 调用线程聚合 —— 竞速并发下不共享可变状态（旧实现的可变 failures 列表在并发下不安全）。
        val outcomes: List<Any> = coroutineScope {
            candidates.map { url ->
                async {
                    try {
                        val raw = fetchText(url).toByteArray(Charsets.UTF_8)
                        // 🔴 清单读到了、签名读不到 ⇒ 按验签失败处理（不是网络故障）。
                        //    否则「删掉 .sig」就成了绕过验签的办法；正常发布两文件同源同批，不会单缺。
                        val sigText = try {
                            fetchText("$url$SIGNATURE_SUFFIX")
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Throwable) {
                            throw ManifestSignatureException("清单可读但签名文件缺失：${error.javaClass.simpleName}")
                        }
                        val matchedKeyId = verifyManifestSignature(raw, sigText)
                        val info = decode<RemoteUpdateInfo>(String(raw, Charsets.UTF_8))
                        val declaredKeyId = info.keyId
                        if (declaredKeyId != null && declaredKeyId != matchedKeyId) {
                            throw ManifestSignatureException("清单 keyId=$declaredKeyId 与签名公钥 $matchedKeyId 不一致")
                        }
                        VerifiedManifest(info, UpdateMirror.labelOf(url))
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Throwable) {
                        error
                    }
                }
            }.awaitAll()
        }
        val successes = outcomes.filterIsInstance<VerifiedManifest>()
        if (successes.isNotEmpty()) return successes
        // 汇总失败（按镜像候选顺序，与旧日志格式一致，便于排查）。
        val failures = candidates.withIndex().mapNotNull { (index, url) ->
            val outcome = outcomes.getOrNull(index) ?: return@mapNotNull null
            val label = UpdateMirror.labelOf(url)
            when (outcome) {
                is VerifiedManifest -> null
                is ManifestSignatureException -> "$label=验签失败"
                else -> "$label=${outcome.javaClass.simpleName}"
            }
        }
        // 只要出现过「清单在但签名不对/缺失」，就按攻击处理，不再退回未签名路径。
        outcomes.filterIsInstance<ManifestSignatureException>().firstOrNull()?.let { throw it }
        throw IOException("已尝试 ${candidates.size} 个镜像均无法读取并验签 update.json（${failures.joinToString("，")}）")
    }

    /** 用内置公钥逐个验证清单原始字节的签名；返回**命中的 keyId**，全不通过即抛异常。 */
    private fun verifyManifestSignature(raw: ByteArray, signatureBase64: String): String {
        if (pubKeys.isEmpty()) throw ManifestSignatureException("未内置任何更新公钥，拒绝读取清单")
        val signature = decodeBase64(signatureBase64)
            ?: throw ManifestSignatureException("签名文件不是合法 base64")
        if (signature.isEmpty()) throw ManifestSignatureException("签名文件为空")
        for ((keyId, pubB64) in pubKeys) {
            val verified = runCatching {
                val keyBytes = decodeBase64(pubB64) ?: return@runCatching false
                val publicKey = KeyFactory.getInstance(KEY_ALGORITHM)
                    .generatePublic(X509EncodedKeySpec(keyBytes))
                val verifier = Signature.getInstance(SIGNATURE_ALGORITHM)
                verifier.initVerify(publicKey)
                verifier.update(raw)
                verifier.verify(signature)
            }.getOrDefault(false)
            if (verified) return keyId
        }
        throw ManifestSignatureException("更新清单签名校验未通过")
    }

    private fun decodeBase64(text: String): ByteArray? =
        runCatching { Base64.getMimeDecoder().decode(text.trim()) }.getOrNull()

    suspend fun fetchLatestRelease(): GitHubRelease {
        val url = "${UpdateMirror.GITHUB_API_BASE}/repos/${UpdateMirror.REPO_OWNER}/${UpdateMirror.REPO_NAME}/releases/latest"
        val text = fetchText(url, accept = API_ACCEPT)
        return decode(text)
    }

    @OptIn(ExperimentalSerializationApi::class)
    private inline fun <reified T> decode(text: String): T =
        try {
            json.decodeFromString(serializer<T>(), text)
        } catch (error: SerializationException) {
            throw IOException("JSON 解析失败", error)
        }

    private suspend fun suspendingCall(request: Request): Response =
        suspendCancellableCoroutine { continuation ->
            client.newCall(request).enqueue(
                object : Callback {
                    override fun onResponse(call: Call, response: Response) {
                        continuation.resume(response)
                    }

                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeWithException(e)
                    }
                },
            )
        }

    companion object {
        const val USER_AGENT = "Arco-Android"
        const val API_ACCEPT = "application/vnd.github+json"
        // 🔴 2026-11-16（T36 §5.2）：随并行竞速收紧（旧 5/8/30 = 顺序最坏 4.5 分钟）。
        //   竞速下总预算=单镜像最坏 10s + 兜底 API 10s ≈ 20s 级；单镜像 10s 对 5KB 清单绰绰有余。
        const val CONNECT_TIMEOUT_SECONDS = 3L
        const val READ_TIMEOUT_SECONDS = 5L
        // 总时限：断网时若无 callTimeout，请求可挂数分钟，状态卡在 Checking 挡掉后续点击。
        const val CALL_TIMEOUT_SECONDS = 10L
        // 🔴 2026-10-14：从 "update.json" 换到 "arco-update.json"——事故：仓库早间 private→public
        //    切换导致 jsDelivr 对该 repo 索引失效（data API 502，边缘缓存持续服务旧内容且
        //    无法 purge），旧路径实际卡死。新路径首次访问即索引、无陈旧缓存。
        //    旧 update.json 保留在仓库作历史兼容（老版本 App 仍读它，jsDelivr 自愈后内容一致）。
        const val UPDATE_JSON_PATH = "arco-update.json"
        // 分离签名文件：清单字节不改，另发 base64 的 DER 签名（理由见 KDoc）。
        const val SIGNATURE_SUFFIX = ".sig"
        const val KEY_ALGORITHM = "EC"
        // 🔴 不用 ed25519：Android minSdk 24 的平台 JCA 没有 Ed25519，验签失败会退化成
        // 「永远查不到更新」。ECDSA P-256 / SHA-256 自 API 9 起全机型可用。
        const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
    }
}
