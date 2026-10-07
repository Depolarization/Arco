// 时间窗口选择的持久层（规格 §7.1 / §7.2）：DataStore Preferences，冷启动恢复上次选择。
// 🔴 M3 无赛季数据 ⇒ 默认「近 30 天」（§7.2 规则 2）；赛季分支 M4 再接入（派单 T3c 前置约定）。
// 🔴 只存「用户选了什么」，不存算出来的窗口：窗口要随「今天」滚动，且「全部」的下界取决于本地最早记录，
//    两者都由 ViewModel 现场算（resolveWindow 是纯函数，便于单测）。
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

enum class WindowPreset { TODAY, LAST_7, LAST_30, ALL, CUSTOM }

/** CUSTOM 之外的预设，customFrom/customTo 一律忽略；CUSTOM 缺任一端由 [resolveWindow] 就地补全。 */
data class WindowSelection(
    val preset: WindowPreset,
    val customFrom: LocalDate? = null,
    val customTo: LocalDate? = null,
)

private val Context.windowDataStore by preferencesDataStore(name = "arco_window.preferences_pb")

class WindowPreferences(context: Context) {

    private val store = context.applicationContext.windowDataStore

    val selection: Flow<WindowSelection> = store.data.map { prefs ->
        val preset = prefs[Keys.PRESET]?.let { runCatching { WindowPreset.valueOf(it) }.getOrNull() }
            ?: DEFAULT_WINDOW_SELECTION.preset
        WindowSelection(
            preset = preset,
            customFrom = prefs[Keys.CUSTOM_FROM]?.let { isoDateOrNull(it) },
            customTo = prefs[Keys.CUSTOM_TO]?.let { isoDateOrNull(it) },
        )
    }

    suspend fun set(selection: WindowSelection) {
        store.edit { prefs ->
            prefs[Keys.PRESET] = selection.preset.name
            // 非自定义预设要把残存的自定义区间清掉，否则下次切回 CUSTOM 会拿到陈旧日期
            val from = if (selection.preset == WindowPreset.CUSTOM) selection.customFrom?.toString() else null
            val to = if (selection.preset == WindowPreset.CUSTOM) selection.customTo?.toString() else null
            if (from != null) prefs[Keys.CUSTOM_FROM] = from else prefs.remove(Keys.CUSTOM_FROM)
            if (to != null) prefs[Keys.CUSTOM_TO] = to else prefs.remove(Keys.CUSTOM_TO)
        }
    }
}

// §7.2 规则 2：M3 无赛季数据 ⇒ 默认「近 30 天」（规则 1 的赛季分支 M4 再接入）。
val DEFAULT_WINDOW_SELECTION = WindowSelection(WindowPreset.LAST_30)

private object Keys {
    val PRESET = stringPreferencesKey("window_preset")
    val CUSTOM_FROM = stringPreferencesKey("window_custom_from")
    val CUSTOM_TO = stringPreferencesKey("window_custom_to")
}

private fun isoDateOrNull(text: String): LocalDate? = runCatching { LocalDate.parse(text) }.getOrNull()

/**
 * 选择 → 实际窗口（规格 §7.2 取值表）。纯函数，全部以 Asia/Shanghai 的「今天」为锚。
 *
 * @param earliestEpochSecond 本地最早记录（DAO observeEarliest）；null = 全库 0 条，「全部」退化成今天。
 */
fun resolveWindow(
    selection: WindowSelection,
    today: LocalDate,
    earliestEpochSecond: Long?,
): TimeWindow = when (selection.preset) {
    WindowPreset.TODAY -> TimeWindow(today, today)
    WindowPreset.LAST_7 -> TimeWindow(today.minusDays(6), today)
    WindowPreset.LAST_30 -> TimeWindow(today.minusDays(29), today)
    WindowPreset.ALL -> TimeWindow(
        earliestEpochSecond?.let { Instant.ofEpochSecond(it).atZone(ArcoConstants.ZONE).toLocalDate() } ?: today,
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
}
