package com.gimw.arco.data.season

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 公告接口出口（派单 §二）。抽成接口只为**可测**：单测注入 fake，绝不依赖外网（避免 flaky）。
 * 失败一律抛出（[IOException] 网络 / [IllegalStateException] 协议或 retcode≠0），
 * 🔴 禁止把失败吞成空列表——吞空会让上游误判成「官方没发赛季公告」。
 */
interface AnnouncementHttp {
    /** A1：公告列表（分组 + 元信息，无正文）。 */
    suspend fun annList(gameUid: String, region: String): AnnListResponse

    /** A4：公告正文全量。⚠️ 服务端忽略 `ann_id`，一次返回全部（PITFALLS B4），由调用方按 annId 索引。 */
    suspend fun annContent(gameUid: String, region: String): AnnContentResponse
}

/**
 * 免鉴权 GET 的默认实现。query 逐字照派单 §二（2026-10-08 在线实证 retcode=0）：
 * 🔴 `platform` 必须是 `pc`（实测 android/ios 返回 total=0），且必须带真实 `gameUid`（PITFALLS A4）。
 */
class OkHttpAnnouncementHttp(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build(),
) : AnnouncementHttp {

    companion object {
        private const val HOST_LIST = "https://hk4e-ann-api.mihoyo.com"
        private const val HOST_CONTENT = "https://hk4e-ann-static.mihoyo.com"
        private const val PATH_LIST = "/common/hk4e_cn/announcement/api/getAnnList"
        private const val PATH_CONTENT = "/common/hk4e_cn/announcement/api/getAnnContent"
        private const val API_LIST = "getAnnList"
        private const val API_CONTENT = "getAnnContent"
        private const val USER_AGENT = "Arco/0.1 (Android; read-only announcement)"

        /** 与实证一致的固定参数（`region` / `uid` 由调用方补）。 */
        private val BASE_QUERY = listOf(
            "game" to "hk4e",
            "game_biz" to "hk4e_cn",
            "lang" to "zh-cn",
            "auth_appid" to "announcement",
            "authkey_ver" to "1",
            "bundle_id" to "hk4e_cn",
            "channel_id" to "1",
            "level" to "60",
            "platform" to "pc",
        )

        private const val RET_OK = 0
    }

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun annList(gameUid: String, region: String): AnnListResponse {
        val text = fetch(API_LIST, HOST_LIST, PATH_LIST, gameUid, region)
        return decode(API_LIST, text)
    }

    override suspend fun annContent(gameUid: String, region: String): AnnContentResponse {
        val text = fetch(API_CONTENT, HOST_CONTENT, PATH_CONTENT, gameUid, region)
        return decode(API_CONTENT, text)
    }

    private fun query(gameUid: String, region: String): List<Pair<String, String>> =
        BASE_QUERY + listOf(
            "region" to region,
            "sdk_presentation_style" to "fullscreen",
            "sdk_screen_transparent" to "true",
            "sign_type" to "2",
            "uid" to gameUid,
        )

    /** 解码 + retcode 门禁：非 0 直接抛，绝不带着错误响应去解业务字段。 */
    private inline fun <reified T : AnnResponse> decode(api: String, text: String): T {
        val root = try {
            json.decodeFromString<T>(text)
        } catch (e: Exception) {
            throw IllegalStateException("$api 响应解析失败", e)
        }
        if (root.retcode != RET_OK) throw IllegalStateException("$api retcode=${root.retcode}")
        return root
    }

    private suspend fun fetch(
        api: String,
        host: String,
        path: String,
        gameUid: String,
        region: String,
    ): String = withContext(Dispatchers.IO) {
        val url = (host + path).toHttpUrl().newBuilder().apply {
            query(gameUid, region).forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("$api HTTP ${response.code}")
                response.body?.string() ?: throw IOException("$api 空响应")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("$api 请求失败", e)
        }
    }
}
