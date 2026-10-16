// 赛季管理页 ViewModel（规格 §8.5.1 / §7.3）：列表 = Room Flow；[重新抓取赛季] = 重跑 A1–A9。
// 🔴 抓取失败只把 reason 写日志 + 给一句固定文案，绝不把英文异常串当正文（§7.3 降级：不报错打断、不编造）。
// 🔴 官方赛季不可删、不可编 ⇒ 本类没有任何写入口，唯一的写路径是 SeasonCapture 的 upsert。
package com.gimw.arco.ui.screens.season

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewModelScope
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.season.OkHttpAnnouncementHttp
import com.gimw.arco.data.season.SeasonCapture
import com.gimw.arco.data.season.SeasonCaptureResult
import com.gimw.arco.platform.ArcoDataStores
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

private const val TAG = "SeasonCapture"

/** 上次**成功**抓取的时间（§8.5.1 空态要显示）：只由本页的 [重新抓取] 写入。 */
private class SeasonPreferences {
    private val store = ArcoDataStores.season

    val lastSuccessAtMs: Flow<Long?> = store.data.map { it[Keys.LAST_SUCCESS_AT] }

    suspend fun markSuccess(atMs: Long) {
        store.edit { it[Keys.LAST_SUCCESS_AT] = atMs }
    }

    private object Keys {
        val LAST_SUCCESS_AT = longPreferencesKey("last_season_capture_success_at")
    }
}

/** 抓取态：[Failed] 只带「有没有失败」，原因在 Log 里（reason 不进 UI）。 */
enum class CapturePhase { Idle, Running, Failed }

data class SeasonUiState(
    val seasons: List<SeasonEntity>,
    val ready: Boolean,
    val phase: CapturePhase,
    val lastSuccessAtMs: Long?,
)

class SeasonViewModel(
    private val gameUid: String,
) : ViewModel() {

    private val localRepo = LocalRepository()
    private val prefs = SeasonPreferences()

    private val phase = MutableStateFlow(CapturePhase.Idle)

    /** 首帧之前不渲染空态：Room Flow 还没发过值时，「还没查到」不等于「没有赛季」。 */
    private val ready = MutableStateFlow(false)

    val uiState: StateFlow<SeasonUiState> = combine(
        // Room 首帧到达即置 ready：首帧之前「还没查到」不等于「没有赛季」，首帧后才允许渲染空态。
        localRepo.observeSeasons().onEach { ready.value = true },
        phase,
        ready,
        prefs.lastSuccessAtMs,
    ) { seasons, capturePhase, isReady, lastSuccessAt ->
        SeasonUiState(seasons, isReady, capturePhase, lastSuccessAt)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = SeasonUiState(emptyList(), ready = false, CapturePhase.Idle, null),
    )

    /** §7.3 A1–A9 重跑；结果只影响本页状态，抓取失败时库里既有赛季原样保留。 */
    fun retry() {
        if (phase.value == CapturePhase.Running) return
        viewModelScope.launch {
            phase.value = CapturePhase.Running
            val result = SeasonCapture(OkHttpAnnouncementHttp(), localRepo::upsertSeason).capture(gameUid)
            when (result) {
                is SeasonCaptureResult.Captured -> {
                    ArcoLog.i(TAG, "抓取成功 annId=${result.season.annId} key=${result.season.seasonKey}")
                    prefs.markSuccess(System.currentTimeMillis())
                    phase.value = CapturePhase.Idle
                }

                is SeasonCaptureResult.Failed -> {
                    ArcoLog.w(TAG, "抓取失败 reason=${result.reason}")
                    phase.value = CapturePhase.Failed
                }
            }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(gameUid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T =
                    SeasonViewModel(gameUid) as T
            }
    }
}
