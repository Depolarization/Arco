// 段位页 ViewModel（§5.1）：🔴 进 tab 不联网，只读本地 Room Flow；同步一律走 Gate 的 LocalSyncActions。
// 计算全交 [buildRankUiState]，本类只做数据源拼装。
package com.gimw.arco.ui.screens.rank

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.ArcoConstants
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

    val uiState: StateFlow<RankUiState> = combine(
        localRepo.observeTierScores(gameUid),
        localRepo.observeSeasons(),
        localRepo.observeMatchesForGame(gameUid),
        localRepo.observeLatestLevelStat(gameUid, ArcoConstants.LEVEL_ID),
        settings.ignoreFinished,
    ) { tierScores, seasons, matches, latestStat, ignoreFinished ->
        buildRankUiState(
            tierScores = tierScores,
            seasons = seasons,
            matches = matches,
            seasonLeftSeconds = latestStat?.seasonLeftSeconds,
            ignoreFinished = ignoreFinished,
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
