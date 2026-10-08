// 首页「游玩」ViewModel（规格 §8.3）：把「窗口选择 → 窗口 → 窗口内记录 → 指标」串成一条流。
// 🔴 只读本地（Room Flow + DataStore）：同步一律走 LocalSyncActions（Gate 层），本类不碰网络 /
//    Orchestrator / AuthManager；gameUid 由外部参数传入（§8.3 铁律）。
// 🔴 指标全部交给纯函数 summarize / buildTrendBuckets 计算，本类不做任何统计口径。
package com.gimw.arco.ui.screens.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.settings.DEFAULT_BOUNDARY_HOUR
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.window.DEFAULT_WINDOW_SELECTION
import com.gimw.arco.data.window.SeasonShape
import com.gimw.arco.data.window.WindowPreferences
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.data.window.effectiveSelection
import com.gimw.arco.data.window.resolveWindow
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.stats.summarize
import com.gimw.arco.domain.time.gameDay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    app: Application,
    private val gameUid: String,
    private val clock: Clock = Clock.system(ArcoConstants.ZONE),
) : AndroidViewModel(app) {

    private val windowPrefs = WindowPreferences(app)
    private val settings = SettingsPreferences(app)
    private val localRepo = LocalRepository(app)

    /** 分区 D 已显示条数：上限=窗口记录数（在 buildState 里夹紧，这里只累加）。 */
    private val requestedCount = MutableStateFlow(HOME_PAGE_SIZE)

    /**
     * 「今天」= 游戏天口径（T9 §7）：取自 clock（Asia/Shanghai）的 epoch 秒按分界回拨，便于替换成固定时钟做测试。
     * 当前小时仍是绝对钟点（活跃时段图不受天分界影响）。
     */
    private fun today(boundaryHour: Int): LocalDate = gameDay(clock.instant().epochSecond, boundaryHour)

    private fun currentHour(): Int = LocalDateTime.now(clock).hour

    private val earliestFlow = localRepo.observeEarliest(gameUid, ArcoConstants.LEVEL_ID)

    private val seasonFlow = localRepo.observeSeasons()

    /** 一次 combine 出「生效选择 + 窗口 + 赛季列表」：默认窗口三规则（§7.2 / D-07）全在 effectiveSelection 里。 */
    private data class WindowPlan(
        val selection: WindowSelection,
        val window: TimeWindow,
        val seasons: List<SeasonEntity>,
    )

    private val windowFlow = combine(
        windowPrefs.explicitSelection,
        seasonFlow,
        earliestFlow,
        settings.dayBoundaryHour,
    ) { explicit, seasons, earliest, boundary ->
        val shapes = seasons.map { it.toShape() }
        val today = today(boundary)
        val selection = effectiveSelection(explicit, shapes, today, boundary)
        // 只把「这次选择真正指向的那个赛季」交给纯函数，其它赛季一概不参与窗口计算
        val picked = shapes.firstOrNull { it.seasonKey == selection.seasonKey }
        WindowPlan(selection, resolveWindow(selection, today, earliest, picked, boundary), seasons)
    }

    private fun buildState(
        plan: WindowPlan,
        records: List<MatchEntity>,
        requested: Int,
        earliest: Long?,
    ): HomeUiState {
        val matches = records.map { it.toDomainMatch() }
        return HomeUiState(
            selection = plan.selection,
            window = plan.window,
            ready = true,
            summary = summarize(matches, plan.window),
            records = records,
            buckets = buildTrendBuckets(matches, plan.window, today(plan.window.boundaryHour), plan.window.boundaryHour),
            visibleCount = minOf(requested, records.size),
            hasAnyLocalRecord = earliest != null,
            currentHour = currentHour(),
            seasons = plan.seasons,
        )
    }

    val uiState: StateFlow<HomeUiState> = windowFlow
        .flatMapLatest { plan ->
            combine(
                localRepo.observeMatchesWindow(
                    gameUid,
                    ArcoConstants.LEVEL_ID,
                    plan.window.fromEpochSecond,
                    plan.window.toEpochSecond,
                ),
                requestedCount,
                earliestFlow,
            ) { records, requested, earliest -> buildState(plan, records, requested, earliest) }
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
                visibleCount = HOME_PAGE_SIZE,
                hasAnyLocalRecord = false,
                currentHour = currentHour(),
            ),
        )

    fun loadMore() {
        requestedCount.update { it + HOME_PAGE_SIZE }
    }

    /** 窗口条选中即持久化（§7.1：冷启动恢复上次选择）。 */
    fun setSelection(selection: WindowSelection) {
        viewModelScope.launch { windowPrefs.set(selection) }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(app: Application, gameUid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.AndroidViewModelFactory(app) {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    HomeViewModel(app, gameUid) as T
            }
    }
}

/** 实体 → 纯函数入参（赛季窗口只关心这四个端点 + key，Room 类型到此为止）。 */
private fun SeasonEntity.toShape(): SeasonShape =
    SeasonShape(seasonKey, wholeStart, wholeEnd, playStart, playEnd)
