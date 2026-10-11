// 逐局记录 ViewModel（T9 §6.1/§6.3）： observeAllForLevel + dayBoundaryHour → 天列表 / 当天分组。
// 🔴 计算全交 RecordsContract 纯函数；同玩拉取 best-effort（失败静默，绝不弹错、绝不进统计口径）。
// 🔴 profileOf 不能是 suspend：state 组装前一次 listProfiles() 预取，内存里查，禁止 runBlocking。
package com.gimw.arco.ui.screens.records

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.peers.createPeerRepository
import com.gimw.arco.data.settings.DEFAULT_BOUNDARY_HOUR
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.time.dayBoundsEpoch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** palette 天 + 选中天 + 当天分组；ready=false 时除 dock 外什么都不画。 */
data class RecordsUiState(
    val ready: Boolean = false,
    val days: List<DayEntry> = emptyList(),
    val selectedDay: LocalDate? = null,
    val groups: List<GameGroup> = emptyList(),
    val boundaryHour: Int = DEFAULT_BOUNDARY_HOUR,
)

class RecordsViewModel(
    app: Application,
    private val selfGameUid: String,
) : AndroidViewModel(app) {

    private val localRepo = LocalRepository(app)
    private val settings = SettingsPreferences(app)
    private val peerRepo = createPeerRepository(app)
    private val credentialStore = CredentialStore(app)

    /** UI 主动选中的天；不在可选天列表里时（换关卡/切分界）自动回落到最近一天。 */
    private val heldDay = MutableStateFlow<LocalDate?>(null)

    /**
     * 本机全部登录账号 uid 集合：peer 排除口径用它（而非仅当前 uid），
     * 否则同秒的另一个自己账号会被误判成同玩。初值至少含当前 uid，凭据读到后补全。
     * CredentialStore 只存凭据的账号 ⇒ 云端 peer（仅有 profile 无凭据）天然不在集合内。
     */
    private val selfUids = MutableStateFlow<Set<String>>(setOf(selfGameUid))

    val uiState: StateFlow<RecordsUiState> = combine(
        localRepo.observeAllForLevel(ArcoConstants.LEVEL_ID),
        settings.dayBoundaryHour,
        heldDay,
        settings.ignoreFinished,
        selfUids,
    ) { rows, boundary, held, ignoreFinished, allSelfUids ->
        val visibleRows = filterVisibleRows(rows, allSelfUids, ignoreFinished)
        val own = visibleRows.filter { it.gameUid == selfGameUid }
        val days = dayEntries(own, boundary)
        val selected = held?.takeIf { h -> days.any { it.day == h } } ?: days.firstOrNull()?.day
        val profiles = localRepo.listProfiles()
        val groups = selected?.let { day ->
            groupGames(day, boundary, selfGameUid, allSelfUids, visibleRows) { uid ->
                profiles.firstOrNull { it.gameUid == uid }
            }
        }.orEmpty()
        RecordsUiState(
            ready = true,
            days = days,
            selectedDay = selected,
            groups = groups,
            boundaryHour = boundary,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = RecordsUiState(),
    )

    init {
        // 载入本机全部登录账号 uid（凭据里有 gameUid 的账号）；失败退回至少含当前 uid 的集合。
        viewModelScope.launch {
            val uids = runCatching {
                credentialStore.savedAccountKeys().mapNotNull { key ->
                    credentialStore.load(key)?.gameUid?.takeIf { it.isNotBlank() }
                }
            }.getOrDefault(emptyList())
            selfUids.value = (uids + selfGameUid).toSet()
        }
        // 选中天 / 分界变化才拉同玩：同秒他人局与昵称来自云端视图，拉完落库由 Room Flow 回流刷新分组。
        viewModelScope.launch {
            uiState
                .map { it.selectedDay to it.boundaryHour }
                .distinctUntilChanged()
                .collect { (day, boundary) ->
                    if (day == null) return@collect
                    val (from, to) = dayBoundsEpoch(day, boundary)
                    runCatching { peerRepo.fetchAndStore(selfGameUid, from, to) }
                }
        }
    }

    fun selectDay(day: LocalDate) {
        heldDay.value = day
    }

    /** 前一天（更早）：已在最早一天 ⇒ 不动作，返回是否移动。 */
    fun prevDay(): Boolean {
        val state = uiState.value
        val index = state.days.indexOfFirst { it.day == state.selectedDay }
        if (index < 0) return false
        val target = state.days.getOrNull(index + 1) ?: return false
        heldDay.value = target.day
        return true
    }

    /** 后一天（更近）：已在最近一天 ⇒ 不动作，返回是否移动。 */
    fun nextDay(): Boolean {
        val state = uiState.value
        val index = state.days.indexOfFirst { it.day == state.selectedDay }
        if (index <= 0) return false
        heldDay.value = state.days[index - 1].day
        return true
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(app: Application, gameUid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.AndroidViewModelFactory(app) {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    RecordsViewModel(app, gameUid) as T
            }
    }
}
