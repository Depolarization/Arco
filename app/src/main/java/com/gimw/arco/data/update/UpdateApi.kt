package com.gimw.arco.data.update

import java.io.IOException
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

    suspend fun fetchUpdateInfo(): Pair<RemoteUpdateInfo, String> {
        val candidates = UpdateMirror.candidates(UPDATE_JSON_PATH)
        val failures = mutableListOf<String>()
        for (url in candidates) {
            try {
                val text = fetchText(url)
                val info = decode<RemoteUpdateInfo>(text)
                return info to UpdateMirror.labelOf(url)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                failures.add("${UpdateMirror.labelOf(url)}=${error.javaClass.simpleName}")
            }
        }
        throw IOException("已尝试 ${candidates.size} 个镜像均无法读取 update.json（${failures.joinToString("，")}）")
    }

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
    }
}
