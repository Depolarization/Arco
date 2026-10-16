// 时间窗口选择的持久层（规格 §7.1 / §7.2 + T9 设计 §2.4）：DataStore Preferences，冷启动恢复上次选择。
// 🔴 只存「用户选了什么」，不存算出来的窗口：窗口要随「今天」滚动，且「全部」的下界取决于本地最早记录、
//    赛季预设的端点来自库里的赛季行，两者都由 ViewModel 现场算（resolveWindow 是纯函数，便于单测）。
// §7.2 规则 3 要区分「用户从没手动选过」与「选了近 30 天」⇒ 未选过时 PRESET 键缺失，explicitSelection 给 null。
package com.gimw.arco.data.window

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.time.gameDay
import com.gimw.arco.domain.time.windowOfEndpoints
import com.gimw.arco.platform.ArcoDataStores
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

enum class WindowPreset { TODAY, YESTERDAY, LAST_7, LAST_30, ALL, SEASON }

/** T9 §2.4：全程/游玩期两口径收敛成一枚 SEASON，赛季内一律取 wholeStart/wholeEnd。 */
val WindowPreset.isSeasonPreset: Boolean
    get() = this == WindowPreset.SEASON

data class WindowSelection(
    val preset: WindowPreset,
    val seasonKey: String? = null,
)

/**
 * 存档串 → 预设。旧枚举名 CUSTOM / SEASON_WHOLE / SEASON_PLAY 以及任何脏串都返回 null
 * ⇒ explicitSelection 回落 null，走 §7.2 默认三规则，不做键值映射。
 */
fun mapPresetOrNull(raw: String): WindowPreset? = runCatching { WindowPreset.valueOf(raw) }.getOrNull()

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

class WindowPreferences internal constructor() {

    private val store = ArcoDataStores.window

    /**
     * §7.2 规则 3：null = 用户从没手动选过（DataStore 无 PRESET 键，或存的是已下线的旧枚举名），
     * 调用方据此走赛季/近 30 天默认；非 null = 恢复上次选择。
     */
    val explicitSelection: Flow<WindowSelection?> = store.data.map { prefs ->
        val raw = prefs[Keys.PRESET] ?: return@map null
        val preset = mapPresetOrNull(raw) ?: return@map null
        WindowSelection(preset = preset, seasonKey = prefs[Keys.SEASON_KEY])
    }

    suspend fun set(selection: WindowSelection) {
        store.edit { prefs ->
            prefs[Keys.PRESET] = selection.preset.name
            // 非赛季选择要把陈旧的 seasonKey 清掉，否则下次切回 SEASON 会拿到别的赛季的 key。
            // 「自定义」已下线：CUSTOM_FROM / CUSTOM_TO 不再读写（历史残键留在 pb 文件里无害）。
            val key = if (selection.preset.isSeasonPreset) selection.seasonKey else null
            if (key != null) prefs[Keys.SEASON_KEY] = key else prefs.remove(Keys.SEASON_KEY)
        }
    }
}

// §7.2 规则 2：没有覆盖今天的赛季（或压根没赛季数据）⇒ 默认「近 30 天」。
val DEFAULT_WINDOW_SELECTION = WindowSelection(WindowPreset.LAST_30)

private object Keys {
    val PRESET = stringPreferencesKey("window_preset")
    val SEASON_KEY = stringPreferencesKey("window_season_key")
}

/**
 * 选择 → 实际窗口（规格 §7.2 取值表 + T9 §2.4）。纯函数，全部以游戏天口径的「今天」为锚。
 *
 * @param today 游戏天口径的今天（调用方用 gameDay(now, boundaryHour) 算，别传自然日）。
 * @param earliestEpochSecond 本地最早记录（DAO observeEarliest）；null = 全库 0 条，「全部」退化成今天。
 * @param season 赛季预设要用的赛季行；null 或缺端点 ⇒ 降级「近 30 天」口径（§7.4：无赛季数据时赛季项本就不出现）。
 * @param boundaryHour 天的分界小时（0 / 4），透传给 TimeWindow 决定窗口端点。
 */
fun resolveWindow(
    selection: WindowSelection,
    today: LocalDate,
    earliestEpochSecond: Long?,
    season: SeasonShape? = null,
    boundaryHour: Int,
): TimeWindow = when (selection.preset) {
    WindowPreset.TODAY -> TimeWindow(today, today, boundaryHour)
    WindowPreset.YESTERDAY -> TimeWindow(today.minusDays(1), today.minusDays(1), boundaryHour)
    WindowPreset.LAST_7 -> TimeWindow(today.minusDays(6), today, boundaryHour)
    WindowPreset.LAST_30 -> last30(today, boundaryHour)
    WindowPreset.ALL -> TimeWindow(
        earliestEpochSecond?.let { gameDay(it, boundaryHour) } ?: today,
        today,
        boundaryHour,
    )

    WindowPreset.SEASON -> season?.let { s ->
        val start = s.wholeStart
        val end = s.wholeEnd
        if (start != null && end != null) windowOfEndpoints(start, end, boundaryHour) else null
    } ?: last30(today, boundaryHour)
}

private fun last30(today: LocalDate, boundaryHour: Int): TimeWindow =
    TimeWindow(today.minusDays(29), today, boundaryHour)

/**
 * §7.2 默认窗口三规则（D-07）的纯实现：
 * 1. 用户显式选过且该选择仍然有效 → 永远恢复上次选择（规则 3）；
 * 2. 否则存在 wholeStart ≤ today ≤ wholeEnd 的赛季 → 「该赛季」（规则 1，T9 §2.4 单口径）；
 * 3. 否则 → 「近 30 天」（规则 2）。
 *
 * 赛季预设的有效性：seasonKey 必须还在 [seasons] 里（数据库被清/换账号后不再有效 ⇒ 回到默认）。
 */
fun effectiveSelection(
    explicit: WindowSelection?,
    seasons: List<SeasonShape>,
    today: LocalDate,
    boundaryHour: Int,
): WindowSelection {
    val stillValid = explicit?.takeIf { saved ->
        !saved.preset.isSeasonPreset || seasons.any { it.seasonKey == saved.seasonKey }
    }
    return stillValid
        ?: seasons.firstOrNull { seasonCoversToday(it.wholeStart, it.wholeEnd, today, boundaryHour) }
            ?.let { WindowSelection(WindowPreset.SEASON, seasonKey = it.seasonKey) }
        ?: DEFAULT_WINDOW_SELECTION
}

/** §7.2 规则 1 的判定：游戏天粒度比较（赛季端点 epoch 秒 → gameDay）；缺端点视为不覆盖。 */
fun seasonCoversToday(wholeStart: Long?, wholeEnd: Long?, today: LocalDate, boundaryHour: Int): Boolean {
    val start = wholeStart ?: return false
    val end = wholeEnd ?: return false
    val from = gameDay(start, boundaryHour)
    val to = gameDay(end, boundaryHour)
    return !today.isBefore(from) && !today.isAfter(to)
}

/**
 * 🔴 W5b：`Any?` 容错工厂（照 `ArcoDatabase.getInstance` / `createSyncOrchestrator` 先例）。
 *  • androidMain actual：传 Context 就用它（`Application` 也是 Context，:app 既有 `WindowPreferences(app)` 零改动）；
 *    传平台无关句柄（共享 UI 只能给 `ArcoRuntime.platform`）则回退到已装的 application Context。
 *  • desktopMain actual：忽略参数，先确保 [com.gimw.arco.platform.ArcoRuntime] 装了 DesktopPlatformEnv。
 */
expect fun WindowPreferences(context: Any? = null): WindowPreferences

