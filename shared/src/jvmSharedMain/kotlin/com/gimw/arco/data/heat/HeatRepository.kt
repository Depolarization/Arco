package com.gimw.arco.data.heat

import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.gateway.LevelHeatClient
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.dao.LevelHeatDao
import com.gimw.arco.data.local.entity.LevelHeatEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val TAG = "ArcoHeat"

/** 云端时间序列来源；抽成接口才能在没有 Android / 外网的环境里注入 fake 单测。 */
fun interface HeatCloud {
    /** 取最近 [days] 天的采样；失败一律返回空列表（不抛）。 */
    suspend fun fetchSeries(days: Int): List<HeatSample>
}

/**
 * 热度数据入口（T1-HEAT-DATA）：官方当前值 + 云端时间序列 + 本地缓存。
 *
 * 🔴 全链路 best-effort：拉不到就返回 null / 空列表，绝不抛异常打断 UI，
 * 也绝不把「没数据」折算成 0（详见 [HeatSample] 的可空说明）。
 */
class HeatRepository(
    private val official: LevelHeatClient,
    private val dao: LevelHeatDao,
    private val cloud: HeatCloud,
) {

    /**
     * 云端 `arco_heat_series` RPC → 本地 `level_heat` upsert → 返回该序列。
     * 云侧为空（未开通 / 网络失败）时不落库、返回空列表。
     */
    suspend fun refreshCloud(days: Int = 30): List<HeatSample> {
        val rows = try {
            cloud.fetchSeries(days)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "heat cloud 失败：${e.javaClass.simpleName}")
            emptyList()
        }
        if (rows.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        dao.upsert(rows.map {
            LevelHeatEntity(
                sampledDay = it.day,
                hotScore = it.hotScore,
                goodRatePct = it.goodRatePct,
                updatedAt = now,
            )
        })
        return rows
    }

    /** 官方当前热度/推荐率（免登录）。 */
    suspend fun fetchOfficial(): LevelHeatClient.HeatSnapshot? = official.fetchHeat()

    /** 本地缓存的日序列（升序），供趋势图。 */
    fun seriesFlow(): Flow<List<HeatSample>> =
        dao.observeSeries().map { list -> list.map { it.toSample() } }

    private fun LevelHeatEntity.toSample() = HeatSample(sampledDay, hotScore, goodRatePct)
}

// ------------------------------------------------------------------ 云侧实现

/**
 * Supabase PostgREST **函数**调用：`POST {SUPABASE_URL}/rest/v1/rpc/arco_heat_series`，
 * body `{"p_days": n}`，返回按日升序数组。
 *
 * 🔴 `hot_score` / `good_rate_pct` 官方当日可能为 NULL（字面量 `--`）⇒ 原样解析成 null，禁止补 0。
 */
class SupabaseHeatCloud(
    // v9：复用云端统一客户端（含 DoH 解析）——热度 RPC 与主链路同一 supabase.co 域名面。
    private val client: OkHttpClient = CloudBaseHttpImpl.defaultClient(),
) : HeatCloud {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun fetchSeries(days: Int): List<HeatSample> = withContext(Dispatchers.IO) {
        try {
            val body = JsonObject(mapOf("p_days" to JsonPrimitive(days)))
                .toString()
                .toRequestBody(JSON_MEDIA)
            val request = Request.Builder()
                .url(ArcoConstants.SUPABASE_URL + ArcoConstants.SUPABASE_REST_PREFIX + RPC_PATH)
                .post(body)
                .header("apikey", ArcoConstants.SUPABASE_ANON_KEY)
                .header("Authorization", "Bearer ${ArcoConstants.SUPABASE_ANON_KEY}")
                .header("Content-Type", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    ArcoLog.w(TAG, "heat rpc HTTP ${response.code}")
                    return@use emptyList()
                }
                val text = response.body?.string()
                if (text.isNullOrEmpty()) {
                    ArcoLog.w(TAG, "heat rpc 空响应")
                    return@use emptyList()
                }
                val root = json.parseToJsonElement(text)
                val array = root as? JsonArray
                if (array == null) {
                    ArcoLog.w(TAG, "heat rpc 响应不是数组")
                    emptyList()
                } else {
                    array.mapNotNull { element ->
                        val row = element as? JsonObject ?: return@mapNotNull null
                        val day = (row["sampled_day"] as? JsonPrimitive)
                            ?.takeIf { it.isString }?.content
                            ?.takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        HeatSample(
                            day = day,
                            hotScore = (row["hot_score"] as? JsonPrimitive)?.intOrNull,
                            goodRatePct = (row["good_rate_pct"] as? JsonPrimitive)?.doubleOrNull,
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "heat rpc 失败：${e.javaClass.simpleName}")
            emptyList()
        }
    }

    companion object {
        private const val RPC_PATH = "/rpc/arco_heat_series"
        private val JSON_MEDIA = "application/json".toMediaType()
    }
}

// ------------------------------------------------------------------ 双端接线

/**
 * 工厂（Android / Windows 共用）。
 *
 * 🔴 2026-11-04 用户裁决「Windows 版补齐热度卡片」：本文件随 [LevelHeatClient] / [HeatParser] /
 *    `HeatTrendCards` 一起从 `:app` 下沉到 `jvmSharedMain`，成为双端共享实现。
 *    2026-10-16「热度数据层只留 :app」的裁决**仅就热度作废**（奇域详情页仍不移植 Windows）。
 *
 * 🔴 不持 Context：`ArcoDatabase.getInstance()` 的 android actual 已对 `null` 容错
 *    （退化到 `ArcoApp` 装的 applicationContext，与 `AppVersionRepository()` 同款），
 *    桌面 actual 本就忽略该参数 ⇒ 一个无参工厂同时服务两端。
 */
fun createHeatRepository(): HeatRepository =
    HeatRepository(
        official = LevelHeatClient(),
        dao = ArcoDatabase.getInstance().levelHeatDao(),
        cloud = SupabaseHeatCloud(),
    )
