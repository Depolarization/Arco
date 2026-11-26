package com.gimw.arco.data.gateway

import com.gimw.arco.data.heat.HeatParser
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.platform.ArcoLog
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
 * 米游社 `level/full/info`（`api_name=level_detail`）**免登录**热度客户端。
 *
 * 2026-10-15 实测：不带任何 Cookie，仅靠 x-rpc-* + Referer 即 HTTP 200 / retcode=0，
 * 内层 `level_info.hot_score`（字符串，如 "2860"）与 `good_rate`（如 "68%"，无数据时字面量 "--"）可读。
 *
 * 🔴 best-effort：任何异常 / 超时 / 非 2xx / retcode≠0 ⇒ 返回 null 并记 ArcoLog.w，绝不抛出打断调用方。
 *
 * 🔴 2026-11-04：随热度卡片下沉到 `jvmSharedMain`（Windows 版补齐热度卡片），
 *    与 [LevelFullInfoClient] 同处一层 —— 两者本就走同一网关同一套头。
 */
class LevelHeatClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build(),
) {

    companion object {
        private const val TAG = "ArcoHeat"

        private const val URL =
            "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info"

        // 🔴 不带该 Referer 官方直接 403（与 LevelFullInfoClient 同一套网关要求）。
        private const val REFERER = "https://www.miyoushe.com/"
        private const val USER_AGENT = "Mozilla/5.0"

        private const val X_RPC_LANGUAGE = "zh-cn"
        private const val X_RPC_CLIENT_TYPE = "2"
        private const val X_RPC_APP_VERSION = "2.115.0"
        private const val REGION = "cn_gf01"
        private const val API_NAME = "level_detail"

        private val JSON_MEDIA = "application/json".toMediaType()
        private const val RET_OK = 0
    }

    /**
     * 一次热度快照。🔴 数值字段可空：官方 `--` ⇒ null（诚实保留「未知」，不折算成 0）；
     * rawHot/rawGood 是官方原始串，供上层需要时按官方口径原样展示（含 "--"）。
     */
    data class HeatSnapshot(
        val hotScore: Int?,
        val goodRatePct: Double?,
        val rawHot: String?,
        val rawGood: String?,
    )

    suspend fun fetchHeat(): HeatSnapshot? = withContext(Dispatchers.IO) {
        try {
            val bodyJson = JSONObject()
                .put("region", REGION)
                .put("level_id", ArcoConstants.LEVEL_ID)
                .put(
                    "agg_req_list",
                    JSONArray().put(JSONObject().put("api_name", API_NAME))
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
                    ArcoLog.w(TAG, "heat HTTP ${response.code}")
                    return@use null
                }
                val text = response.body?.string()
                if (text.isNullOrEmpty()) {
                    ArcoLog.w(TAG, "heat 空响应")
                    return@use null
                }
                val root = JSONObject(text)
                if (root.optInt("retcode", -1) != RET_OK) {
                    ArcoLog.w(TAG, "heat retcode=${root.opt("retcode")}")
                    return@use null
                }
                val rawHot = HeatParser.rawHotFrom(text)
                val rawGood = HeatParser.rawGoodFrom(text)
                if (rawHot == null && rawGood == null) {
                    ArcoLog.w(TAG, "heat 缺 level_info.hot_score/good_rate")
                    null
                } else {
                    HeatSnapshot(
                        hotScore = HeatParser.parseHotScore(rawHot),
                        goodRatePct = HeatParser.parseGoodRate(rawGood),
                        rawHot = rawHot,
                        rawGood = rawGood,
                    )
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "heat 失败：${e.javaClass.simpleName}")
            null
        }
    }
}
