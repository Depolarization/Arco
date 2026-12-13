package com.gimw.arco.data.heat

import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.gateway.LevelHeatClient
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.dao.LevelHeatDao
import com.gimw.arco.data.local.entity.LevelHeatEntity
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate

private const val TAG = "ArcoHeat"

/** 云端时间序列来源；抽成接口才能在没有 Android / 外网的环境里注入 fake 单测。 */
fun interface HeatCloud {
    /** 取最近 [days] 天的采样；失败一律返回空列表（不抛）。 */
    suspend fun fetchSeries(days: Int): List<HeatSample>
}

/**
 * 本地热度缓存「代际标记」的读写口（2026-12-13 新关卡迁移）。
 *
 * 🔴 抽成接口的唯一理由：让「换关卡 ⇒ 清空本地 level_heat」这条自愈逻辑能在纯 JVM 单测里
 *    注入假实现（`SettingsPreferences` 背后是 DataStore 文件，桌面单测里造实例会污染真实落点）。
 *    生产实现见 [SettingsHeatCacheLevelStore]，值存在 `SettingsPreferences.heatCacheLevelId`。
 */
interface HeatCacheLevelStore {
    /** 本地那批热度行是**为哪个关卡**落的；null = 老用户升级（未知代际）。 */
    suspend fun current(): String?

    suspend fun write(levelId: String)
}

/** 生产实现：DataStore 键 `heat_cache_level_id`。 */
class SettingsHeatCacheLevelStore(
    private val settings: SettingsPreferences,
) : HeatCacheLevelStore {
    override suspend fun current(): String? = settings.heatCacheLevelId.first()

    override suspend fun write(levelId: String) {
        settings.setHeatCacheLevelId(levelId)
    }
}

/**
 * 热度数据入口（T1-HEAT-DATA）：官方当前值 + 云端时间序列 + 本地缓存。
 *
 * 🔴 全链路 best-effort：拉不到就返回 null / 空列表，绝不抛异常打断 UI，
 * 也绝不把「没数据」折算成 0（详见 [HeatSample] 的可空说明）。
 *
 * 🔴 2026-12-13（新关卡迁移）：本类是**唯一**做热度本地自愈的地方。
 *    换关卡（`7027512957` → `33023432589`）后必须满足三件事：
 *      ① 旧关卡的本地行读不到（DAO 按 levelId 过滤）；
 *      ② 升级后第一次读热度时把本地 `level_heat` 清空（[ensureHeatLevel] + `heatCacheLevelId` 标记）；
 *      ③ 新行**显式**写当前 levelId，不再依赖实体默认值（默认值会随常量一起变，隐式依赖难审计）。
 *    三件都做在数据层，UI（`HeatTrendCards`）一行不改。
 */
class HeatRepository(
    private val official: LevelHeatClient,
    private val dao: LevelHeatDao,
    private val cloud: HeatCloud,
    private val cacheLevel: HeatCacheLevelStore,
) {

    /**
     * 云端只读视图 `arco_heat_public` → 本地 `level_heat` upsert → 返回该序列。
     * 云侧为空（未开通 / 网络失败 / 后端刚清空）时不落库、返回空列表。
     *
     * 🔴 不落库是关键：后端清空旧行后视图会先返回 `[]`，此时**不能**把「空」写成任何东西
     *    （更不能补 0），本地已被 [ensureHeatLevel] 清空，于是图表如实显示空态；
     *    等 GitHub Actions 采到新关卡后再出曲线。
     */
    suspend fun refreshCloud(days: Int = 30): List<HeatSample> {
        ensureHeatLevel()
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
                // 🔴 显式传 levelId：这张表的主键一半是 levelId，靠默认值写会在切关时
                //    把新关卡的采样挂到错误的代际上（且 audit 时看不出来）。
                levelId = ArcoConstants.LEVEL_ID,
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

    /** 本地缓存的日序列（升序，仅当前关卡），供趋势图。 */
    fun seriesFlow(): Flow<List<HeatSample>> =
        dao.observeSeries(ArcoConstants.LEVEL_ID).map { list -> list.map { it.toSample() } }

    /**
     * 缓存代际校验：`heatCacheLevelId` 与当前关卡不一致（含老用户缺键）⇒ 清空本地热度并改写标记。
     *
     * 🔴 只在**写路径**（[refreshCloud]）调用：清空是破坏性动作，宁可等到真的要落库时再做，
     *    也不要放在 `seriesFlow()` 这种纯读的 Flow 里（那是组合期调用，会随重组反复触发）。
     * 🔴 幂等：标记已等于当前关卡时什么都不做，正常每次刷新只有一次 DataStore 读。
     */
    private suspend fun ensureHeatLevel() {
        val marker = try {
            cacheLevel.current()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 标记读写失败不阻断热度：宁可多清一次，也不要带着旧代际继续写。
            null
        }
        if (marker == ArcoConstants.LEVEL_ID) return
        ArcoLog.i(TAG, "热度缓存代际 ${marker ?: "(none)"} → ${ArcoConstants.LEVEL_ID}：清空本地 level_heat")
        dao.clearAll()
        cacheLevel.write(ArcoConstants.LEVEL_ID)
    }

    private fun LevelHeatEntity.toSample() = HeatSample(sampledDay, hotScore, goodRatePct)
}

// ------------------------------------------------------------------ 云侧实现

/**
 * Supabase PostgREST **只读视图**：`GET {SUPABASE_URL}/rest/v1/arco_heat_public`
 * `?select=sampled_day,hot_score,good_rate_pct&order=sampled_day.asc`，返回按日升序数组。
 *
 * 🔴 2026-12-13（热度读面轻量化，用户裁决）：**不再**调 `POST /rpc/arco_heat_series`。
 *    RPC 已 `DROP`，旧版匿名热读随之 404（强制更新期间的可接受残余）；
 *    新客户端只读视图，视图只暴露三列（`raw_hot/raw_good/source` 不对外），
 *    **不加 level_id 参数**：表里只有一个关卡，多一个参数只会让缓存代际判定更复杂。
 * 🔴 `hot_score` / `good_rate_pct` 官方当日可能为 NULL（字面量 `--`）⇒ 原样解析成 null，禁止补 0。
 */
class SupabaseHeatCloud(
    // v9：复用云端统一客户端（含 DoH 解析）——热度读面与主链路同一 supabase.co 域名面。
    private val client: OkHttpClient = CloudBaseHttpImpl.defaultClient(),
) : HeatCloud {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun fetchSeries(days: Int): List<HeatSample> = withContext(Dispatchers.IO) {
        try {
            val url = ArcoConstants.SUPABASE_URL +
                ArcoConstants.SUPABASE_REST_PREFIX +
                VIEW_PATH +
                "?select=sampled_day,hot_score,good_rate_pct&order=sampled_day.asc"
            val request = Request.Builder()
                .url(url)
                .get()
                .header("apikey", ArcoConstants.SUPABASE_ANON_KEY)
                .header("Authorization", "Bearer ${ArcoConstants.SUPABASE_ANON_KEY}")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    ArcoLog.w(TAG, "heat view HTTP ${response.code}")
                    return@use emptyList()
                }
                val text = response.body?.string()
                if (text.isNullOrEmpty()) {
                    ArcoLog.w(TAG, "heat view 空响应")
                    return@use emptyList()
                }
                val root = json.parseToJsonElement(text)
                val array = root as? JsonArray
                if (array == null) {
                    ArcoLog.w(TAG, "heat view 响应不是数组")
                    emptyList()
                } else {
                    val cutoff = LocalDate.now(ArcoConstants.ZONE).minusDays(days.coerceAtLeast(1).toLong())
                        .toString()   // yyyy-MM-dd，ISO 日期可直接做字典序比较
                    array.mapNotNull { element ->
                        val row = element as? JsonObject ?: return@mapNotNull null
                        val day = (row["sampled_day"] as? JsonPrimitive)
                            ?.takeIf { it.isString }?.content
                            ?.takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        // 视图里可能留着更早的行（例如人工补采），这里按「最近 days 天」截断，
                        // 与旧 RPC `sampled_day >= current_date - p_days` 的口径一致。
                        if (day < cutoff) return@mapNotNull null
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
            ArcoLog.w(TAG, "heat view 失败：${e.javaClass.simpleName}")
            emptyList()
        }
    }

    companion object {
        /** 只读视图名（不是表名，更不是 RPC 名）。 */
        private const val VIEW_PATH = "/arco_heat_public"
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
        // 2026-12-13：本地热度自愈需要 `heatCacheLevelId` 标记 ⇒ 注入 DataStore 实现。
        cacheLevel = SettingsHeatCacheLevelStore(SettingsPreferences()),
    )
