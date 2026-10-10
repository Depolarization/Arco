// 段位页 ViewModel（§5.1）：🔴 进 tab 不联网，只读本地 Room Flow；同步一律走 Gate 的 LocalSyncActions。
// 计算全交 [buildRankUiState]，本类只做数据源拼装。
// 🔴 「最长连胜」卡与首页总览同口径：窗口解析复用 data/window 的共享函数，保证两处数字一致（设计 §3.3）。
package com.gimw.arco.ui.screens.rank

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.window.WindowPreferences
import com.gimw.arco.data.window.resolveEffectiveWindow
import com.gimw.arco.data.window.toSeasonShape
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class RankViewModel(
    app: Application,
    gameUid: String,
) : AndroidViewModel(app) {

    private val localRepo = LocalRepository(app)
    private val settings = SettingsPreferences(app)
    private val windowPrefs = WindowPreferences(app)

    /** 「最长连胜」口径 = 首页同一生效窗口 + 忽略完成对局开关。 */
    private data class StreakCaliber(val window: TimeWindow, val ignoreFinished: Boolean)

    private val streakCaliber: Flow<StreakCaliber> = combine(
        windowPrefs.explicitSelection,
        localRepo.observeSeasons(),
        localRepo.observeEarliest(gameUid, ArcoConstants.LEVEL_ID),
        settings.dayBoundaryHour,
        settings.ignoreFinished,
    ) { explicit, seasons, earliest, boundary, ignoreFinished ->
        val window = resolveEffectiveWindow(
            explicit = explicit,
            seasons = seasons.map { it.toSeasonShape() },
            earliestEpochSecond = earliest,
            boundaryHour = boundary,
            nowSec = System.currentTimeMillis() / 1000L,
        )
        StreakCaliber(window, ignoreFinished)
    }

    val uiState: StateFlow<RankUiState> = combine(
        localRepo.observeTierScores(gameUid),
        localRepo.observeSeasons(),
        localRepo.observeMatchesForGame(gameUid),
        localRepo.observeLatestLevelStat(gameUid, ArcoConstants.LEVEL_ID),
        streakCaliber,
    ) { tierScores, seasons, matches, latestStat, caliber ->
        buildRankUiState(
            tierScores = tierScores,
            seasons = seasons,
            matches = matches,
            seasonLeftSeconds = latestStat?.seasonLeftSeconds,
            window = caliber.window,
            ignoreFinished = caliber.ignoreFinished,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = RankUiState(),
    )

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(app: Application, gameUid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.AndroidViewModelFactory(app) {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    RankViewModel(app, gameUid) as T
            }
    }
}
