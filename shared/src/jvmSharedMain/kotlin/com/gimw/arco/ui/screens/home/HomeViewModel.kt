// 首页「游玩」ViewModel（规格 §8.3）：把「窗口选择 → 窗口 → 窗口内记录 → 指标」串成一条流。
// 🔴 只读本地（Room Flow + DataStore）：同步一律走 LocalSyncActions（Gate 层），本类不碰网络 /
//    Orchestrator / AuthManager；gameUid 由外部参数传入（§8.3 铁律）。
// 🔴 指标全部交给纯函数 summarize / buildTrendBuckets 计算，本类不做任何统计口径。
package com.gimw.arco.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewModelScope
import kotlin.reflect.KClass
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.local.entity.TierScoreEntity
import com.gimw.arco.data.settings.DEFAULT_BOUNDARY_HOUR
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.window.DEFAULT_WINDOW_SELECTION
import com.gimw.arco.data.window.toSeasonShape
import com.gimw.arco.data.window.WindowPreferences
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.data.window.effectiveSelection
import com.gimw.arco.data.window.resolveWindow
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.stats.MatchResults
import com.gimw.arco.domain.stats.summarize
import com.gimw.arco.domain.time.gameDay
import com.gimw.arco.ui.screens.rank.currentSeasonOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val gameUid: String,
    private val clock: Clock = Clock.system(ArcoConstants.ZONE),
) : ViewModel() {

    private val windowPrefs = WindowPreferences()
    private val settings = SettingsPreferences()
    private val localRepo = LocalRepository()

    /**
     * 「今天」= 游戏天口径（T9 §7）：取自 clock（Asia/Shanghai）的 epoch 秒按分界回拨，便于替换成固定时钟做测试。
     * 当前小时仍是绝对钟点（活跃时段图不受天分界影响）。
     */
    private fun today(boundaryHour: Int): LocalDate = gameDay(clock.instant().epochSecond, boundaryHour)

    private fun currentHour(): Int = LocalDateTime.now(clock).hour

    /**
     * 🔴 段位按需补齐：`tier_scores` 是本地战绩的派生值，不该依赖「同步恰好跑过」。
     *    同步有 10min 冷却 + 12h 恢复节流，冷却期内进页面时它可能是空的 ⇒ 顶部段位显示「—」。
     *    这里进页面补一次（已有数据则直接返回）。
     */
    init {
        viewModelScope.launch {
            com.gimw.arco.data.sync.SyncOrchestrator.get().ensureRanksComputed(gameUid)
        }
    }

    private val earliestFlow = localRepo.observeEarliest(gameUid)

    private val seasonFlow = localRepo.observeSeasons()

    /**
     * 个人信息卡的三个本地源（资料 / 官方最新一行 / 派生分）：都随同步回流刷新，展示层零网络。
     * 当前赛季由 [currentSeasonOf] 判（与段位页同一口径），赛季表在 plan 里，故留到 buildState 再合。
     */
    private data class ProfileBits(
        val profile: ProfileEntity?,
        val latestStat: LevelStatEntity?,
        val tierScores: List<TierScoreEntity>,
    )

    private val profileBitsFlow = combine(
        localRepo.observeProfile(gameUid),
        localRepo.observeLatestLevelStat(gameUid),
        localRepo.observeTierScores(gameUid),
    ) { profile, latestStat, tierScores -> ProfileBits(profile, latestStat, tierScores) }

    /** 一次 combine 出「生效选择 + 窗口 + 赛季列表」：默认窗口三规则（§7.2 / D-07）全在 effectiveSelection 里。 */
    private data class WindowPlan(
        val selection: WindowSelection,
        val window: TimeWindow,
        val seasons: List<SeasonEntity>,
        val ignoreFinished: Boolean,
    )

    private val windowFlow = combine(
        windowPrefs.explicitSelection,
        seasonFlow,
        earliestFlow,
        settings.dayBoundaryHour,
        settings.ignoreFinished,
    ) { explicit, seasons, earliest, boundary, ignoreFinished ->
        val shapes = seasons.map { it.toSeasonShape() }
        val today = today(boundary)
        val selection = effectiveSelection(explicit, shapes, today, boundary)
        // 只把「这次选择真正指向的那个赛季」交给纯函数，其它赛季一概不参与窗口计算
        val picked = shapes.firstOrNull { it.seasonKey == selection.seasonKey }
        WindowPlan(
            selection,
            resolveWindow(selection, today, earliest, picked, boundary),
            seasons,
            ignoreFinished,
        )
    }

    private fun buildState(
        plan: WindowPlan,
        records: List<MatchEntity>,
        earliest: Long?,
        bits: ProfileBits,
    ): HomeUiState {
        // R-06：在「可见序列」上做统计——隐藏的 FINISHED 不打断连段，也不进任何口径；数据本身照存照传。
        val visibleRecords = if (plan.ignoreFinished) {
            records.filter { it.result != MatchResults.FINISHED }
        } else {
            records
        }
        val matches = visibleRecords.map { it.toDomainMatch() }
        val currentSeason = currentSeasonOf(plan.seasons, clock.instant().epochSecond)
        val tierScore = currentSeason?.let { season ->
            bits.tierScores.firstOrNull { it.seasonKey == season.seasonKey }?.endScore
        }
        return HomeUiState(
            selection = plan.selection,
            window = plan.window,
            ready = true,
            summary = summarize(matches, plan.window),
            records = visibleRecords,
            buckets = buildTrendBuckets(matches, plan.window, today(plan.window.boundaryHour), plan.window.boundaryHour),
            hasAnyLocalRecord = earliest != null,
            currentHour = currentHour(),
            seasons = plan.seasons,
            profileCard = buildProfileCard(gameUid, bits.profile, bits.latestStat, tierScore),
        )
    }

    /**
     * R-06 开关当前值，供 Screen 控制 FINISHED 图例/段位的可见性。
     * （HomeUiState 位于 HomeContract.kt，本单不允许改动该文件，故 flag 以独立流暴露。）
     */
    val ignoreFinished: StateFlow<Boolean> = settings.ignoreFinished.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = true,
    )

    val uiState: StateFlow<HomeUiState> = windowFlow
        .flatMapLatest { plan ->
            combine(
                localRepo.observeMatchesWindow(
                    gameUid,
                    plan.window.fromEpochSecond,
                    plan.window.toEpochSecond,
                ),
                earliestFlow,
                profileBitsFlow,
            ) { records, earliest, bits -> buildState(plan, records, earliest, bits) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = HomeUiState(
                selection = DEFAULT_WINDOW_SELECTION,
                window = resolveWindow(
                    DEFAULT_WINDOW_SELECTION,
                    gameDay(clock.instant().epochSecond, DEFAULT_BOUNDARY_HOUR),
                    null,
                    boundaryHour = DEFAULT_BOUNDARY_HOUR,
                ),
                ready = false,
                summary = null,
                records = emptyList(),
                buckets = emptyList(),
                hasAnyLocalRecord = false,
                currentHour = currentHour(),
            ),
        )

    /** 窗口条选中即持久化（§7.1：冷启动恢复上次选择）。 */
    fun setSelection(selection: WindowSelection) {
        viewModelScope.launch { windowPrefs.set(selection) }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(gameUid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T =
                    HomeViewModel(gameUid) as T
            }
    }
}

