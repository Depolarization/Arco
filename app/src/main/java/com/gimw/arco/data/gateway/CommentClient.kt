package com.gimw.arco.data.gateway

import android.util.Log
import com.gimw.arco.data.detail.CommentPage
import com.gimw.arco.data.detail.DetailParser
import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 玩家评论客户端：`reply/list`（免登录，2026-10-15 实测 retcode=0 / total=2257 / 每页 20 条）。
 *
 * 🔴 best-effort：任何异常 / 超时 / 非 2xx / retcode≠0 ⇒ 返回 null 并记 Log.w，绝不抛出。
 * 🔴 评论含他人 PII（nickname/uid/avatar），实测信封还带 IP 归属地串——本客户端**一律不取**，
 * 结果只内存持有，绝不落 Room（见 DetailRepository 注释）。
 */
class CommentClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build(),
) {

    companion object {
        private const val TAG = "ArcoComment"

        private const val URL =
            "https://bbs-api.miyoushe.com/community/ugc_community/web/api/reply/list"

        private const val REFERER = "https://www.miyoushe.com/"
        private const val USER_AGENT = "Mozilla/5.0"

        private const val X_RPC_LANGUAGE = "zh-cn"
        private const val X_RPC_CLIENT_TYPE = "2"
        private const val X_RPC_APP_VERSION = "2.115.0"

        const val SORT_HOT = "SORT_TYPE_HOT"
        const val SORT_FLOOR_DESC = "SORT_TYPE_FLOOR_DESC"

        private val JSON_MEDIA = "application/json".toMediaType()
        private const val RET_OK = 0
    }

    /**
     * 拉一页评论。[next] 首页传 ""，翻页传上一页的 nextCursor（实测首页后为 "20"）。
     * [sortType] 用 [SORT_HOT]（热度池）或 [SORT_FLOOR_DESC]（楼层倒序池）。
     */
    suspend fun fetch(
        next: String = "",
        size: Int = 20,
        sortType: String = SORT_HOT,
    ): CommentPage? = withContext(Dispatchers.IO) {
        try {
            val bodyJson = JSONObject()
                .put("uid", "0")
                .put("region", ArcoConstants.PLAYER_REGION)
                .put("level_id", ArcoConstants.LEVEL_ID)
                .put(
                    "cursor",
                    JSONObject()
                        .put("next", next)
                        .put("size", size)
                        .put("sort_type", sortType)
                )

            val request = Request.Builder()
                .url(URL)
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA))
                .header("Content-Type", "application/json")
                .header("x-rpc-language", X_RPC_LANGUAGE)
                .header("x-rpc-client_type", X_RPC_CLIENT_TYPE)
                .header("x-rpc-app_version", X_RPC_APP_VERSION)
                .header("x-rpc-device_id", UUID.randomUUID().toString())
                .header("Referer", REFERER)
                .header("User-Agent", USER_AGENT)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "comment HTTP ${response.code}")
                    return@use null
                }
                val text = response.body?.string()
                if (text.isNullOrEmpty()) {
                    Log.w(TAG, "comment 空响应")
                    return@use null
                }
                val root = JSONObject(text)
                if (root.optInt("retcode", -1) != RET_OK) {
                    Log.w(TAG, "comment retcode=${root.opt("retcode")}")
                    return@use null
                }
                DetailParser.parseComments(text)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "comment 失败：${e.javaClass.simpleName}")
            null
        }
    }
}
