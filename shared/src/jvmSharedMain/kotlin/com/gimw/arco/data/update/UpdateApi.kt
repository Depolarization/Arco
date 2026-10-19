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
     * 取更新清单：**先验签再解析**。
     *
     * 🔴 验签规则（`WIN-SECURITY-1.0.2.md` §6.1 补的洞）：
     * - 清单与签名**必须取自同一个镜像**：各镜像缓存窗口不一致，跨镜像配对必然对不上；
     *   同一镜像拿不到 `.sig` ⇒ 记失败换下一个镜像。
     * - 验签对象是**原始字节**（`fetchText` 的 UTF-8 结果再编码回去），不是「解析后再序列化」
     *   ——后者会被空白/字段序差异打翻。
     * - `keyId` 在签名里取不到（先验签后解析），故**所有内置公钥逐个试**，命中后返回该 keyId，
     *   再与解析出的 `keyId` 交叉校验。
     * - 任何一环不过（缺 `.sig` / 公钥解不开 / 签名格式不对 / 验签不过 / keyId 不一致）
     *   ⇒ **抛异常**，由上层降级为 `NoSource`，绝不返回未验签的清单。
     */
    suspend fun fetchUpdateInfo(): Pair<RemoteUpdateInfo, String> {
        val candidates = UpdateMirror.candidates(UPDATE_JSON_PATH)
        val failures = mutableListOf<String>()
        // 🔴 验签类失败要单独记住：它**不是**「镜像临时挂了」，而是「有人在发没签名/签名不对的清单」。
        //    上层据此禁止降级到未签名的 GitHub Releases 路径 —— 否则把四个镜像打挂就能绕过验签。
        var signatureFailure: ManifestSignatureException? = null
        for (url in candidates) {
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
                return info to UpdateMirror.labelOf(url)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: ManifestSignatureException) {
                failures.add("${UpdateMirror.labelOf(url)}=验签失败")
                signatureFailure = signatureFailure ?: error
            } catch (error: Throwable) {
                failures.add("${UpdateMirror.labelOf(url)}=${error.javaClass.simpleName}")
            }
        }
        // 只要出现过「清单在但签名不对/缺失」，就按攻击处理，不再退回未签名路径。
        signatureFailure?.let { throw it }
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
                }
            )
        }

    companion object {
        const val USER_AGENT = "Arco-Android"
        const val API_ACCEPT = "application/vnd.github+json"
        const val CONNECT_TIMEOUT_SECONDS = 5L
        const val READ_TIMEOUT_SECONDS = 8L
        // 总时限：断网时若无 callTimeout，请求可挂数分钟，状态卡在 Checking 挡掉后续点击。
        const val CALL_TIMEOUT_SECONDS = 30L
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
