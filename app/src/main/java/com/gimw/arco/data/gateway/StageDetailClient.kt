package com.gimw.arco.data.gateway

import android.util.Log
import com.gimw.arco.data.detail.DetailParser
import com.gimw.arco.data.detail.StageDetailInfo
import com.gimw.arco.data.detail.UpdateEntry
import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 奇域详情 + 更新日志客户端：`level/full/info` 一次请求合并 `level_detail` 与 `developer_info`
 * （免登录，2026-10-15 实测与 LevelHeatClient 同域名同头即可 200/retcode=0）。
 *
 * 🔴 best-effort：任何异常 / 超时 / 非 2xx / retcode≠0 ⇒ 返回 null 并记 Log.w，绝不抛出打断调用方。
 * 🔴 只读参照 T1 的 LevelHeatClient，不改它；热度当前值请复用 LevelHeatClient.fetchHeat()。
 */
class StageDetailClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build(),
) {

    companion object {
        private const val TAG = "ArcoDetail"

        private const val URL =
            "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info"

        // 🔴 不带该 Referer 官方直接 403（与 LevelHeatClient 同一套网关要求）。
        private const val REFERER = "https://www.miyoushe.com/"
        private const val USER_AGENT = "Mozilla/5.0"

        private const val X_RPC_LANGUAGE = "zh-cn"
        private const val X_RPC_CLIENT_TYPE = "2"
        private const val X_RPC_APP_VERSION = "2.115.0"

        private const val API_LEVEL_DETAIL = "level_detail"
        private const val API_DEVELOPER_INFO = "developer_info"

        private val JSON_MEDIA = "application/json".toMediaType()
        private const val RET_OK = 0
    }

    /** 一次请求的两段结果；[detail] null = 详情段没取到，[updates] 空列表 = 官方没有更新日志。 */
    data class DetailResult(
        val detail: StageDetailInfo?,
        val updates: List<UpdateEntry>,
        val latestVersion: String?,
    )

    suspend fun fetch(): DetailResult? = withContext(Dispatchers.IO) {
        try {
            val bodyJson = JSONObject()
                .put("region", ArcoConstants.PLAYER_REGION)
                .put("level_id", ArcoConstants.LEVEL_ID)
                .put(
                    "agg_req_list",
                    JSONArray()
                        .put(JSONObject().put("api_name", API_LEVEL_DETAIL))
                        .put(JSONObject().put("api_name", API_DEVELOPER_INFO))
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
                    Log.w(TAG, "detail HTTP ${response.code}")
                    return@use null
                }
                val text = response.body?.string()
                if (text.isNullOrEmpty()) {
                    Log.w(TAG, "detail 空响应")
                    return@use null
                }
                val root = JSONObject(text)
                if (root.optInt("retcode", -1) != RET_OK) {
                    Log.w(TAG, "detail retcode=${root.opt("retcode")}")
                    return@use null
                }
                DetailResult(
                    detail = DetailParser.parseDetail(text),
                    updates = DetailParser.parseUpdates(text),
                    latestVersion = DetailParser.parseLatestVersion(text),
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "detail 失败：${e.javaClass.simpleName}")
            null
        }
    }
}
