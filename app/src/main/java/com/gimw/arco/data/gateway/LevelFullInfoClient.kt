package com.gimw.arco.data.gateway

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 米游社 `level/full/info` 只读客户端（数据文档 §5.1，2026-10-10 真机实测）。
 *
 * 🔴 best-effort 语义：cookie 为空 / HTTP 失败 / retcode≠0 / 解析异常 ⇒ 一律返回 null，
 * **绝不抛出**打断同步主链路（调用方记 Log.w），也**不把失败吞成成功字段**。
 *
 * Cookie 由 [cookieProvider] 懒取（StoredCredential.cookieString），与 OwnRecordsClient
 * 的 provider 注入同模式：本类不持有 AuthManager。
 */
class LevelFullInfoClient(
    private val cookieProvider: suspend () -> String?,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build(),
) {

    companion object {
        private const val TAG = "ArcoFullInfo"

        private const val URL =
            "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info"

        // 🔴 不带该 Referer 官方直接 403（§5.1）。
        private const val REFERER = "https://www.miyoushe.com/"

        private const val REGION = "cn_gf01"
        private const val LEVEL_ID = "7027512957"

        private const val USER_AGENT = "Arco/0.1 (Android; read-only level stats)"

        private val JSON_MEDIA = "application/json".toMediaType()
        private const val RET_OK = 0
    }

    /** full/info 中本工程关心的三个 game_record 字段；取不到的字段为 null。 */
    data class FullInfo(
        val playedCnt: Long?,
        val seasonLeftSeconds: Long?,
        val seasonStatus: String?,
    )

    suspend fun fetch(gameUid: String): FullInfo? = withContext(Dispatchers.IO) {
        try {
            // cookieString 为空 ⇒ 不发请求（§5.1 / 派单第 3 节）。
            val cookie = cookieProvider()?.takeIf { it.isNotBlank() } ?: return@withContext null

            val bodyJson = JSONObject()
                .put("region", REGION)
                .put("level_id", LEVEL_ID)
                .put("uid", gameUid)
                .put(
                    "agg_req_list",
                    org.json.JSONArray().put(JSONObject().put("api_name", "game_record"))
                )

            val request = Request.Builder()
                .url(URL)
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA))
                .header("Content-Type", "application/json")
                .header("Referer", REFERER)
                .header("Cookie", cookie)
                .header("User-Agent", USER_AGENT)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "full/info HTTP ${response.code}")
                    return@use null
                }
                val text = response.body?.string()
                if (text.isNullOrEmpty()) {
                    Log.w(TAG, "full/info 空响应")
                    return@use null
                }
                val root = JSONObject(text)
                if (root.optInt("retcode", -1) != RET_OK) {
                    Log.w(TAG, "full/info retcode=${root.opt("retcode")}")
                    return@use null
                }
                val gameRecord = root.optJSONObject("data")?.optJSONObject("game_record")
                if (gameRecord == null) {
                    Log.w(TAG, "full/info 缺 data.game_record")
                    null
                } else {
                    FullInfo(
                        playedCnt = looseLong(gameRecord, "played_cnt"),
                        seasonLeftSeconds = looseLong(gameRecord, "season_status_left_time"),
                        seasonStatus = gameRecord.optString("season_status", null),
                    )
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // 含 IOException / JSONException：best-effort 返回 null，不抛出打断主链路。
            Log.w(TAG, "full/info 失败：${e.javaClass.simpleName}")
            null
        }
    }

    // 实测 played_cnt / season_status_left_time 是字符串数字（"3638"），兼容字符串与数值两种形态。
    private fun looseLong(obj: JSONObject, key: String): Long? = try {
        when (val v = obj.get(key)) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull()
            else -> null
        }
    } catch (e: JSONException) {
        null
    }
}
