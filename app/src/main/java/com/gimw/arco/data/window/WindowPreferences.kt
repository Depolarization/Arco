// 时间窗口选择的持久层（规格 §7.1 / §7.2）：DataStore Preferences，冷启动恢复上次选择。
// 🔴 只存「用户选了什么」，不存算出来的窗口：窗口要随「今天」滚动，且「全部」的下界取决于本地最早记录、
//    赛季预设的端点来自库里的赛季行，两者都由 ViewModel 现场算（resolveWindow 是纯函数，便于单测）。
// §7.2 规则 3 要区分「用户从没手动选过」与「选了近 30 天」⇒ 未选过时 PRESET 键缺失，explicitSelection 给 null。
package com.gimw.arco.data.window

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate

enum class WindowPreset { TODAY, LAST_7, LAST_30, ALL, CUSTOM, SEASON_WHOLE, SEASON_PLAY }

/** 赛季预设：whole / play 两种口径，seasonKey 指明是哪一个赛季。 */
val WindowPreset.isSeasonPreset: Boolean
    get() = this == WindowPreset.SEASON_WHOLE || this == WindowPreset.SEASON_PLAY

/** CUSTOM 之外的非赛季预设，customFrom/customTo 一律忽略；赛季预设只看 seasonKey。 */
data class WindowSelection(
    val preset: WindowPreset,
    val customFrom: LocalDate? = null,
    val customTo: LocalDate? = null,
    val seasonKey: String? = null,
)

/**
 * [resolveWindow] 需要的最小赛季形状（派单 §二 A）：只有 key + 四个端点（epoch 秒）。
 * 🔴 纯函数不吃 Room 实体 ⇒ 上游自己把 SeasonEntity 映射过来。
 */
data class SeasonShape(
    val seasonKey: String,
    val wholeStart: Long?,
    val wholeEnd: Long?,
    val playStart: Long?,
    val playEnd: Long?,
)

private val Context.windowDataStore by preferencesDataStore(name = "arco_window.preferences_pb")

class WindowPreferences(context: Context) {

    private val store = context.applicationContext.windowDataStore

    /**
     * §7.2 规则 3：null = 用户从没手动选过（DataStore 无 PRESET 键），调用方据此走赛季/近 30 天默认；
     * 非 null = 恢复上次选择。
     */
    val explicitSelection: Flow<WindowSelection?> = store.data.map { prefs ->
        val raw = prefs[Keys.PRESET] ?: return@map null
        val preset = runCatching { WindowPreset.valueOf(raw) }.getOrNull() ?: return@map null
        WindowSelection(
            preset = preset,
            customFrom = prefs[Keys.CUSTOM_FROM]?.let { isoDateOrNull(it) },
            customTo = prefs[Keys.CUSTOM_TO]?.let { isoDateOrNull(it) },
            seasonKey = prefs[Keys.SEASON_KEY],
        )
    }

    /** 兼容口径：未选过时退到 [DEFAULT_WINDOW_SELECTION]（§7.2 规则 2）。 */
    val selection: Flow<WindowSelection> = explicitSelection.map { it ?: DEFAULT_WINDOW_SELECTION }

    suspend fun set(selection: WindowSelection) {
        store.edit { prefs ->
            prefs[Keys.PRESET] = selection.preset.name
            // 非自定义预设要把残存的自定义区间清掉，否则下次切回 CUSTOM 会拿到陈旧日期
            val custom = selection.preset == WindowPreset.CUSTOM
            val from = if (custom) selection.customFrom?.toString() else null
            val to = if (custom) selection.customTo?.toString() else null
            if (from != null) prefs[Keys.CUSTOM_FROM] = from else prefs.remove(Keys.CUSTOM_FROM)
            if (to != null) prefs[Keys.CUSTOM_TO] = to else prefs.remove(Keys.CUSTOM_TO)
            // 赛季预设之外的选择同样要清掉陈旧 seasonKey
            val key = if (selection.preset.isSeasonPreset) selection.seasonKey else null
            if (key != null) prefs[Keys.SEASON_KEY] = key else prefs.remove(Keys.SEASON_KEY)
        }
    }
}

// §7.2 规则 2：没有覆盖今天的赛季（或压根没赛季数据）⇒ 默认「近 30 天」。
val DEFAULT_WINDOW_SELECTION = WindowSelection(WindowPreset.LAST_30)

private object Keys {
    val PRESET = stringPreferencesKey("window_preset")
    val CUSTOM_FROM = stringPreferencesKey("window_custom_from")
    val CUSTOM_TO = stringPreferencesKey("window_custom_to")
    val SEASON_KEY = stringPreferencesKey("window_season_key")
}

private fun isoDateOrNull(text: String): LocalDate? = runCatching { LocalDate.parse(text) }.getOrNull()

/**
 * 选择 → 实际窗口（规格 §7.2 取值表）。纯函数，全部以 Asia/Shanghai 的「今天」为锚。
 *
 * @param earliestEpochSecond 本地最早记录（DAO observeEarliest）；null = 全库 0 条，「全部」退化成今天。
 * @param season 赛季预设要用的赛季行；null 或缺所需端点 ⇒ 降级「近 30 天」口径（§7.4：无赛季数据时赛季项本就不出现）。
 */
fun resolveWindow(
    selection: WindowSelection,
    today: LocalDate,
    earliestEpochSecond: Long?,
    season: SeasonShape? = null,
): TimeWindow = when (selection.preset) {
    WindowPreset.TODAY -> TimeWindow(today, today)
    WindowPreset.LAST_7 -> TimeWindow(today.minusDays(6), today)
    WindowPreset.LAST_30 -> last30(today)
    WindowPreset.ALL -> TimeWindow(
        earliestEpochSecond?.let { epochToLocalDate(it) } ?: today,
        today,
    )

    WindowPreset.CUSTOM -> {
        val a = selection.customFrom
        val b = selection.customTo
        when {
            a == null && b == null -> TimeWindow(today, today)
            a != null && b == null -> TimeWindow(a, maxOf(a, today))
            a == null -> TimeWindow(minOf(b!!, today), today)
            else -> if (a <= b!!) TimeWindow(a, b) else TimeWindow(b, a)
        }
    }

    WindowPreset.SEASON_WHOLE ->
        season?.let { endpointWindow(it.wholeStart, it.wholeEnd) } ?: last30(today)

    WindowPreset.SEASON_PLAY ->
        season?.let { endpointWindow(it.playStart, it.playEnd) } ?: last30(today)
}

/** 赛季端点（epoch 秒）→ 天粒度窗口；任一端缺失就没有窗口可说，返回 null 交给调用方降级。 */
private fun endpointWindow(start: Long?, end: Long?): TimeWindow? {
    val from = start?.let(::epochToLocalDate)
    val to = end?.let(::epochToLocalDate)
    return if (from != null && to != null) TimeWindow(from, to) else null
}

private fun last30(today: LocalDate): TimeWindow = TimeWindow(today.minusDays(29), today)

/**
 * §7.2 默认窗口三规则（D-07）的纯实现：
 * 1. 用户显式选过且该选择仍然有效 → 永远恢复上次选择（规则 3）；
 * 2. 否则存在 wholeStart ≤ today ≤ wholeEnd 的赛季 → 「该赛季 · 全程」（规则 1）；
 * 3. 否则 → 「近 30 天」（规则 2）。
 *
 * 赛季预设的有效性：seasonKey 必须还在 [seasons] 里（数据库被清/换账号后不再有效 ⇒ 回到默认）。
 */
fun effectiveSelection(
    explicit: WindowSelection?,
    seasons: List<SeasonShape>,
    today: LocalDate,
): WindowSelection {
    val stillValid = explicit?.takeIf { saved ->
        !saved.preset.isSeasonPreset || seasons.any { it.seasonKey == saved.seasonKey }
    }
    return stillValid
        ?: seasons.firstOrNull { seasonCoversToday(it.wholeStart, it.wholeEnd, today) }
            ?.let { WindowSelection(WindowPreset.SEASON_WHOLE, seasonKey = it.seasonKey) }
        ?: DEFAULT_WINDOW_SELECTION
}

/** §7.2 规则 1 的判定：天粒度比较（赛季端点 epoch 秒 → Asia/Shanghai 日历日）；缺端点视为不覆盖。 */
fun seasonCoversToday(wholeStart: Long?, wholeEnd: Long?, today: LocalDate): Boolean {
    val from = wholeStart?.let(::epochToLocalDate) ?: return false
    val to = wholeEnd?.let(::epochToLocalDate) ?: return false
    return !today.isBefore(from) && !today.isAfter(to)
}
/** epoch 秒 → Asia/Shanghai 日历日（§7.1 天粒度）。 */
private fun epochToLocalDate(epochSecond: Long): LocalDate =
    Instant.ofEpochSecond(epochSecond).atZone(ArcoConstants.ZONE).toLocalDate()
