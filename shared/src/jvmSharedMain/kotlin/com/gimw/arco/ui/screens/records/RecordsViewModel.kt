// 逐局记录 ViewModel（T9 §6.1/§6.3）： observeAllMatches + dayBoundaryHour → 天列表 / 当天分组。
// 🔴 计算全交 RecordsContract 纯函数；同玩拉取 best-effort（失败静默，绝不弹错、绝不进统计口径）。
// 🔴 profileOf 不能是 suspend:资料由 observeAllProfiles() 这一路 Flow 提供成内存表,查内存在内存里做,
//    禁止 runBlocking。🔴 且该 Flow 必须在 combine 依赖里(见下方 rowsAndMeta),否则补源不回流。
package com.gimw.arco.ui.screens.records

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewModelScope
import kotlin.reflect.KClass
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.peers.createPeerRepository
import com.gimw.arco.data.settings.DEFAULT_BOUNDARY_HOUR
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.rank.MatchInput
import com.gimw.arco.domain.rank.SeasonInput
import com.gimw.arco.domain.rank.scoreAfterEachMatch
import com.gimw.arco.domain.time.dayBoundsEpoch
import com.gimw.arco.platform.ArcoLog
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
    private val selfGameUid: String,
) : ViewModel() {

    private val localRepo = LocalRepository()
    private val settings = SettingsPreferences()
    private val peerRepo = createPeerRepository()
    private val credentialStore = CredentialStore()

    /** UI 主动选中的天；不在可选天列表里时（换关卡/切分界）自动回落到最近一天。 */
    private val heldDay = MutableStateFlow<LocalDate?>(null)

    /**
     * 本机全部登录账号 uid 集合：peer 排除口径用它（而非仅当前 uid），
     * 否则同秒的另一个自己账号会被误判成同玩。初值至少含当前 uid，凭据读到后补全。
     * CredentialStore 只存凭据的账号 ⇒ 云端 peer（仅有 profile 无凭据）天然不在集合内。
     */
    private val selfUids = MutableStateFlow<Set<String>>(setOf(selfGameUid))

    /**
     * 同玩资料诊断去重:只在 (选中天, 同玩人数, 缺资料人数) 三元组变化时留一条日志。
     * 用途——peer 资料是**异步补源**的,首帧「缺 N 人」属正常(下一帧随 profiles Flow 回流补上);
     * 若长期停在「缺 N 人」⇒ 补源失败(云档位 / 云通道 / 网关),据此定位,不再静默。
     */
    private var lastPeerDiag: Triple<LocalDate?, Int, Int>? = null

    val uiState: StateFlow<RecordsUiState> = run {
        // 分数列需要 seasons + 全量 own 局：先把两路 Room Flow 合成一路（combine typed 上限 5，嵌套绕开）。
        // 🔴 profiles 必须是第 3 路 Flow 源(不能是块内一次性 listProfiles() 快照):
        //    peer 资料由 PeerRepository.fetchAndStore 异步补源(先落 matches 云视图行,再补
        //    creator/home_info 落 profiles)。快照式读法有两处致命:
        //    1. 快照在补源完成前取的 ⇒ 该帧昵称为 null;
        //    2. profiles 表不进 combine 依赖 ⇒ 补源落库后 combine 不重算 ⇒ 昵称永久停在 uid 兜底。
        //    实测「总有一些玩家信息不显示」= 此机制(DB 里这些 uid 的资料其实是齐的)。
        val rowsAndMeta = combine(
            localRepo.observeAllMatches(),
            localRepo.observeSeasons(),
            localRepo.observeAllProfiles(),
        ) { rows, seasons, profiles -> Triple(rows, seasons, profiles) }

        combine(
            rowsAndMeta,
            settings.dayBoundaryHour,
            heldDay,
            settings.ignoreFinished,
            selfUids,
        ) { (rows, seasons, profiles), boundary, held, ignoreFinished, allSelfUids ->
            val visibleRows = filterVisibleRows(rows, allSelfUids, ignoreFinished)
            val own = visibleRows.filter { it.gameUid == selfGameUid }
            val days = dayEntries(own, boundary)
            val selected = held?.takeIf { h -> days.any { it.day == h } } ?: days.firstOrNull()?.day
            // 逐局分数游标:账号全部 own 局(不限选中天、不受 ignoreFinished 影响 FINISHED 的 delta=0)
            // 按 playAt 升序累加，得 playAt -> 结算后分（自研口径，见 ScoreAfterMatch）。
            val ownForScore = rows.filter { it.gameUid == selfGameUid }
            val scoreAfter = scoreAfterEachMatch(
                seasons.map { SeasonInput(it.seasonKey, it.playStart, it.playEnd) },
                ownForScore.map { MatchInput(it.playAt, it.result) },
            )
            val groups = selected?.let { day ->
                groupGames(day, boundary, selfGameUid, allSelfUids, visibleRows) { uid ->
                    profiles.firstOrNull { it.gameUid == uid }
                }.orEmpty().map { it.copy(scoreAfter = scoreAfter[it.playAt]) }
            }.orEmpty()
            // 同玩资料诊断(去重留痕):同玩人数 / 其中缺资料人数。
            val peerTotal = groups.sumOf { g -> g.peers.size }
            val peerMissing = groups.sumOf { g -> g.peers.count { it.nickname == null } }
            Triple(selected, peerTotal, peerMissing).let { diag ->
                if (peerTotal > 0 && diag != lastPeerDiag) {
                    lastPeerDiag = diag
                    ArcoLog.i(TAG, "同玩资料:选中天=$selected 同玩=$peerTotal 缺资料=$peerMissing")
                }
            }
            RecordsUiState(
                ready = true,
                days = days,
                selectedDay = selected,
                groups = groups,
                boundaryHour = boundary,
            )
        }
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
                    runCatching { peerRepo.fetchAndStore(selfGameUid, selfUids.value, from, to) }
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
        private const val TAG = "RecordsVM"
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(gameUid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T =
                    RecordsViewModel(gameUid) as T
            }
    }
}
