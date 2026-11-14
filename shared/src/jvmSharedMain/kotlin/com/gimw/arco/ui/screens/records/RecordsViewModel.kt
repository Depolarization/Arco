// 逐局记录 ViewModel（T9 §6.1/§6.3）： observeAllMatches + dayBoundaryHour → 天列表 / 当天分组。
// 🔴 计算全交 RecordsContract 纯函数；同玩拉取交账号级 PeerDataCoordinator（2026-10-28，用户裁决 A），
//    本 VM 只剩「按浏览天增量」与「失败重试钩子」两个幂等调用，不再持有账号池 / TTL / 全史补拉职责。
// 🔴 profileOf 不能是 suspend:资料由 observeAllProfiles() 这一路 Flow 提供成内存表,查内存在内存里做,
//    禁止 runBlocking。🔴 且该 Flow 必须在 combine 依赖里(见下方 rowsAndMeta),否则补源不回流。
package com.gimw.arco.ui.screens.records

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewModelScope
import kotlin.reflect.KClass
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.dao.CoPlayStat
import com.gimw.arco.data.peers.PeerDataCoordinator
import com.gimw.arco.data.peers.PeerPullOutcome
import com.gimw.arco.data.peers.PeerScoreOutcome
import com.gimw.arco.data.settings.DEFAULT_BOUNDARY_HOUR
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.rank.MatchInput
import com.gimw.arco.domain.rank.SeasonInput
import com.gimw.arco.domain.rank.scoreAfterEachMatch
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.ui.screens.rank.currentSeasonOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val TAG = "ArcoRecords"

/** palette 天 + 选中天 + 当天分组；ready=false 时除 dock 外什么都不画。 */
data class RecordsUiState(
    val ready: Boolean = false,
    val days: List<DayEntry> = emptyList(),
    val selectedDay: LocalDate? = null,
    val groups: List<GameGroup> = emptyList(),
    val boundaryHour: Int = DEFAULT_BOUNDARY_HOUR,
    // ── 排行榜页签（TabRow + 不可滑 Pager）── 按时间页签不受影响：TIME 下这几项只被携带、不参与渲染。
    val viewMode: RecordsViewMode = RecordsViewMode.TIME,
    val sortMetric: SortMetric = SortMetric.KILL,
    val sortDirection: SortDirection = SortDirection.DESC,
    /** 排行榜数据源：**只含有胜负的局**，名次 1..n；无值行已被排除。TIME 页签下也照算，切页签即出、不闪。 */
    val ranked: List<RankedRow> = emptyList(),
    /**
     * **全史** playAt → 同玩者（名次榜行详情用；时间视图仍看 [groups]）。
     * 🔴 名次榜跨天，不能只从当天 [groups] 取同玩——旧实现因此跨天行详情恒为空。
     */
    val peersByPlayAt: Map<Long, List<PeerPlayer>> = emptyMap(),
)

/** 排序视图的四个控制流合并成一路（combine typed 上限 5，嵌套绕开，与 rowsAndMeta 同法）。 */
private data class RankControls(
    val heldDay: LocalDate?,
    val viewMode: RecordsViewMode,
    val metric: SortMetric,
    val direction: SortDirection,
)

class RecordsViewModel(
    private val selfGameUid: String,
) : ViewModel() {

    private val localRepo = LocalRepository()
    private val settings = SettingsPreferences()

    /** UI 主动选中的天；不在可选天列表里时（换关卡/切分界）自动回落到最近一天。 */
    private val heldDay = MutableStateFlow<LocalDate?>(null)

    // 排序状态：一期随 VM 内存（设计报告 §3.7 / 裁决 7：不落 SettingsPreferences）。
    private val viewMode = MutableStateFlow(RecordsViewMode.TIME)
    private val sortMetric = MutableStateFlow(SortMetric.KILL)
    private val sortDirection = MutableStateFlow(SortDirection.DESC)

    /**
     * 玩家信息 · 同玩统计的 Flow（本地库 play_at 精确对齐 join，零服务器压力）。
     * peer 行由账号级补拉异步落库 ⇒ 对话框随 `matches` 写入自动重算。
     */
    fun observeCoPlayStat(playerUid: String): Flow<CoPlayStat> =
        localRepo.observeCoPlayStat(playerUid, selfGameUid)

    /**
     * 玩家信息 · 最近战绩（2026-10-29 路线 C）：本机可见的该玩家最新一局（epoch 秒）。
     * 🔴 无本地行 ⇒ null ⇒ 对话框整行不渲染（与 `score = null` 同一纪律，不显示占位、不编日期）。
     * 🔴 2026-11-14（P0-4）：peer 行由 [refreshPeerInfo] 的定向自愈增量落库 ⇒ 本 Flow 实时回流，
     *    打开中的对话框无需重开即可看到新战绩。
     */
    fun observePeerMaxPlayAt(playerUid: String): Flow<Long?> =
        localRepo.observeMaxPlayAt(playerUid)

    // ── 2026-11-14（P0-4）：对话框打开时的定向自愈（战绩增量 + 当前赛季榜分）──

    /** 每个已刷新过 peer 的三态榜分结果；键 = peer uid。显示层据此走 fresh→缓存回退链。 */
    private val _peerScoreFresh = MutableStateFlow<Map<String, PeerScoreOutcome>>(emptyMap())
    val peerScoreFresh: StateFlow<Map<String, PeerScoreOutcome>> = _peerScoreFresh.asStateFlow()

    /**
     * 对话框打开时发起一次定向自愈（战绩增量 + 榜分点查）。
     *
     * 🔴 调度/节流/单飞全在 [PeerDataCoordinator.ensurePeerFresh]（10min/peer，跨账号共享键）；
     *    本方法只负责把结果写进 [_peerScoreFresh]——Skipped（节流内/未绑定/闸关）**不清既有状态**，
     *    Fresh(score) 覆盖为当前赛季云分（null = 不在榜/已隐藏 ⇒ 显示层隐藏分数行），
     *    Failed 覆盖为失败态（显示层回退缓存）。
     */
    fun refreshPeerInfo(playerUid: String, seasonKey: String?) {
        viewModelScope.launch {
            val result = PeerDataCoordinator.shared.ensurePeerFresh(playerUid, seasonKey)
            if (result.score is PeerScoreOutcome.Skipped && result.matches == PeerPullOutcome.NoOp) return@launch
            _peerScoreFresh.update { it + (playerUid to result.score) }
            ArcoLog.i(
                TAG,
                "peer fresh: matches=${result.matches} score=${result.score::class.simpleName}",
            )
        }
    }

    /** 当前赛季键（与天梯/段位页同判据 [currentSeasonOf]）；本地无赛季数据 ⇒ null ⇒ 榜分走 Skipped。 */
    suspend fun currentSeasonKeyOrNull(): String? = try {
        currentSeasonOf(localRepo.listSeasons(), System.currentTimeMillis() / 1000)?.seasonKey
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        ArcoLog.w(TAG, "current season lookup failed: ${e.javaClass.simpleName}")
        null
    }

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

        // 排序视图的四路控制流先合成一路，再与上面三路一起进最终 combine（各 ≤5，符合 combine 上限）。
        val rankControls = combine(
            heldDay,
            viewMode,
            sortMetric,
            sortDirection,
        ) { held, mode, metric, dir -> RankControls(held, mode, metric, dir) }

        // 🔴 可见性只作用于当前活跃账号（同玩者公开数据始终可见）。
        //    账号池 [selfUids] 只用于 fetch 排除与「永不」清洗，不进本 combine。
        combine(
            rowsAndMeta,
            settings.dayBoundaryHour,
            settings.ignoreFinished,
            rankControls,
        ) { (rows, seasons, profiles), boundary, ignoreFinished, ctl ->
            val visibleRows = filterVisibleRows(rows, selfGameUid, ignoreFinished)
            val own = visibleRows.filter { it.gameUid == selfGameUid }
            val days = dayEntries(own, boundary)
            val selected = ctl.heldDay?.takeIf { h -> days.any { it.day == h } } ?: days.firstOrNull()?.day
            // 逐局分数游标:账号全部 own 局(不限选中天、不受 ignoreFinished 影响 FINISHED 的 delta=0)
            // 按 playAt 升序累加，得 playAt -> 结算后分（自研口径，见 ScoreAfterMatch）。
            val ownForScore = rows.filter { it.gameUid == selfGameUid }
            val scoreAfter = scoreAfterEachMatch(
                // 🔴 传 whole 区间（同 SyncOrchestrator.recomputeRanks）：赛季无缝衔接，
                //    准备期/展示期的对局属于该赛季。
                seasons.map {
                    SeasonInput(
                        seasonKey = it.seasonKey,
                        playStartSec = it.playStart,
                        playEndSec = it.playEnd,
                        wholeStartSec = it.wholeStart,
                        wholeEndSec = it.wholeEnd,
                    )
                },
                ownForScore.map { MatchInput(it.playAt, it.result) },
            )
            // 全史同玩索引：名次榜跨天，详情框不能只看选中天的 groups。
            // 🔴 同玩者判据只看 play_at 同秒（只排除当前活跃 uid），账号池不参与。
            val profileByUid = profiles.associateBy { it.gameUid }
            val groups = selected?.let { day ->
                groupGames(day, boundary, selfGameUid, visibleRows) { profileByUid[it] }
                    .orEmpty().map { it.copy(scoreAfter = scoreAfter[it.playAt]) }
            }.orEmpty()
            val peersBySecond = peersByPlayAt(visibleRows, selfGameUid) { profileByUid[it] }
            // 同玩资料诊断(去重留痕):同玩人数 / 其中缺资料人数。
            val peerTotal = groups.sumOf { g -> g.peers.size }
            val peerMissing = groups.sumOf { g -> g.peers.count { it.nickname == null } }
            Triple(selected, peerTotal, peerMissing).let { diag ->
                if (peerTotal > 0 && diag != lastPeerDiag) {
                    lastPeerDiag = diag
                    ArcoLog.i(TAG, "同玩资料:选中天=$selected 同玩=$peerTotal 缺资料=$peerMissing")
                }
            }
            // 排行榜数据源：🔴 用户 2026-10-17 实测裁决 —— **不再提供时间区间，固定本机全量**。
            // 只吃 own（已按 ignoreFinished 过滤）⇒ 与「忽略完成对局」开关正向协同。
            val ranked = rankMatches(own, ctl.metric, ctl.direction)
                .map { it.copy(scoreAfter = scoreAfter[it.playAt]) }
            RecordsUiState(
                ready = true,
                days = days,
                selectedDay = selected,
                groups = groups,
                boundaryHour = boundary,
                viewMode = ctl.viewMode,
                sortMetric = ctl.metric,
                sortDirection = ctl.direction,
                ranked = ranked,
                peersByPlayAt = peersBySecond,
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = RecordsUiState(),
    )

    init {
        // 🔴 同玩补拉已上移为**账号级**（2026-10-28 用户裁决方案 A，PeerDataCoordinator）：账号池绑定、
        //    全史 TTL、单飞都在 AppGate 的账号会话里完成，本页不再持有这些状态。
        //    这里只留两个幂等调用：
        //    ① 进页面重试钩子——全史 TTL 成功才推进 ⇒ 上次失败的话这次进页面会重试；TTL 内 no-op。
        viewModelScope.launch { PeerDataCoordinator.shared.ensureFullHistory() }
        //    ② 按浏览天增量——同秒他人局与昵称来自云端视图，拉完落库由 Room Flow 回流刷新分组。
        //       协调器内部按 (uid, day) 单飞，重复触发不会叠请求。
        viewModelScope.launch {
            uiState.map { it.selectedDay to it.boundaryHour }.distinctUntilChanged()
                .collect { (day, boundary) ->
                    if (day == null) return@collect
                    PeerDataCoordinator.shared.ensureDay(day, boundary)
                }
        }
    }

    /** 玩家信息只查最近一次成功拉榜的本地快照；查无此人 ⇒ null，绝不走网络兜底。 */
    suspend fun cachedLadderScoreOf(peerUid: String): Long? =
        localRepo.cachedLadderScore(peerUid)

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

    // ── 排行榜页签 ── 切页签不改 heldDay、不改 palette 的 sheetState（沿用 §6.1 纪律）。
    fun setViewMode(mode: RecordsViewMode) {
        viewMode.value = mode
    }

    /**
     * 点表头排序（K/D/A 三列之一）：换列 ⇒ 方向回到该列默认（阵亡升序、其余降序）；
     * 同列再点 ⇒ 只翻**主指标**方向（续排链各列恒按自己的默认方向，见 rankMatches）。
     */
    fun selectSortMetric(metric: SortMetric) {
        if (sortMetric.value == metric) {
            sortDirection.value =
                if (sortDirection.value == SortDirection.DESC) SortDirection.ASC else SortDirection.DESC
        } else {
            sortMetric.value = metric
            sortDirection.value = defaultDirection(metric)
        }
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
