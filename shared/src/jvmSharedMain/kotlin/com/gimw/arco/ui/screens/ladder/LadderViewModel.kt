// 端外天梯展示页 ViewModel（设计 §2.2）：本地 seasons 表出赛季选择器 + 云端 `arco_ladder_ranking` 出榜单。
// 🔴 本页**不下拉战绩、不触发同步**：[refresh] 只重拉榜单——榜单是社交功能，绝不该牵动备份链路。
// 🔴 「当前赛季」判据直接复用段位页的 [currentSeasonOf]（同判据，两处数字/选中项必须一致），本类不另写一套。
// 🔴 榜单只认 game_uid：展示层不给昵称位（决议：仅 UID）。
package com.gimw.arco.ui.screens.ladder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.LadderRow
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.ui.screens.rank.currentSeasonOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

private const val TAG = "ArcoLadder"

/** 赛季选择器的一行：全部赛季（含已结束），按 playStart 升序。 */
data class SeasonRow(
    val key: String,
    val label: String,
    /** playEnd 已过 ⇒ 已结束（标签后加「（已结束）」小标，设计 §2.2）。边界缺失一律当作未结束，不编造。 */
    val ended: Boolean,
    /** 赛季时间区间（epoch 秒，取自 [SeasonEntity] 同名字段，供顶部区间卡渲染）。🔴 缺失即 null，展示层不编造边界。 */
    val playStartSec: Long?,
    val playEndSec: Long?,
    val wholeStartSec: Long?,
    val wholeEndSec: Long?,
)

class LadderViewModel(
    private val gameUid: String,
    private val cloud: CloudGateway = CloudBaseGateway(CloudBaseHttpImpl()),
) : ViewModel() {

    private val localRepo = LocalRepository()

    private val _seasons = MutableStateFlow<List<SeasonRow>>(emptyList())
    val seasons: StateFlow<List<SeasonRow>> = _seasons.asStateFlow()

    private val _selectedSeason = MutableStateFlow<String?>(null)
    val selectedSeason: StateFlow<String?> = _selectedSeason.asStateFlow()

    /** 刷新计数：只当「再拉一次」的信号位用，不携带任何数据。 */
    private val _refreshTicks = MutableStateFlow(0)

    private val _rows = MutableStateFlow<List<LadderRow>>(emptyList())
    val rows: StateFlow<List<LadderRow>> = _rows.asStateFlow()

    private val _loading = MutableStateFlow(true)

    /** 拉榜中（首帧 / 切榜 / 下拉刷新）。🔴 与「战绩同步中」无关——本页不触发同步。 */
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /**
     * 拉榜抛异常才为 true。🔴 常态失败（网络/协议/未启用）由 [CloudGateway.fetchLadderRanking]
     * 吞成**空榜**返回（上游已定稿的失败语义），那种情况呈现空态而非错误态——本页不重复造一个判据。
     */
    private val _error = MutableStateFlow(false)
    val error: StateFlow<Boolean> = _error.asStateFlow()

    /** 高亮判据 = 当前账号 gameUid（榜单只有 UID，没有昵称可对）。 */
    val myUid: String? = gameUid

    init {
        // 赛季源 = 本地 seasons 表全量（设计 §2.2）。列表会随补抓而变，选中项掉出列表时重选。
        viewModelScope.launch {
            localRepo.observeSeasons().collect { entities ->
                _seasons.value = entities.toSeasonRows()
                val current = _selectedSeason.value
                if (current == null || _seasons.value.none { it.key == current }) {
                    _selectedSeason.value = currentSeasonOf(entities, nowSec())?.seasonKey
                }
            }
        }
        // 🔴 首帧、切榜、刷新**共用这一条**拉取路径（collectLatest 取消上一次在飞的请求）——
        //    绝不让两条路径并发写同一个 rows，否则旧榜会盖掉新榜。
        viewModelScope.launch {
            combine(_selectedSeason, _refreshTicks) { key, ticks -> key to ticks }
                .collectLatest { (key, _) -> if (key != null) fetch(key) }
        }
    }

    /** 下拉刷新 / 错误态重试：**只重拉榜单**，不碰战绩同步（设计 §2.2）。 */
    fun refresh() {
        _refreshTicks.update { it + 1 }
    }

    fun selectSeason(key: String) {
        _selectedSeason.value = key
    }

    /**
     * 拉一榜。`limit` 取服务端上限（[CloudBaseGateway.LADDER_RANKING_MAX_LIMIT]）——
     * 🔴 本页**不做分页加载更多**：上限之外的名次对玩家没有可操作性（YAGNI）。
     * `includeUid` 让服务端把本人追加到结果尾部（不在本页时才追加），避免「我的排名」查不到。
     */
    private suspend fun fetch(seasonKey: String) {
        _loading.value = true
        _error.value = false
        try {
            _rows.value = cloud.fetchLadderRanking(
                seasonKey = seasonKey,
                limit = CloudBaseGateway.LADDER_RANKING_MAX_LIMIT,
                includeUid = gameUid,
            )
        } catch (e: CancellationException) {
            // 🔴 取消必须重抛：兜底 catch 会把它一并吞掉，切榜/退页的协程取消就失效了。
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "ladder fetch failed", e)
            _rows.value = emptyList()
            _error.value = true
        } finally {
            _loading.value = false
        }
    }

    private fun List<SeasonEntity>.toSeasonRows(): List<SeasonRow> {
        val now = nowSec()
        // 🔴 排序与「已结束」判定一律用**赛季完整阶段**（2026-10-18 用户裁决，规格 §2.3.1）：
        //    赛季首尾相接（7.0.wholeEnd == 7.1.wholeStart），whole 才是真基准；
        //    用 play 排序会在「本季展示期 + 下季准备期」错位。whole 缺失才退化到 play。
        return sortedWith(compareBy(nullsLast()) { it.wholeStart ?: it.playStart }).map { entity ->
            SeasonRow(
                key = entity.seasonKey,
                label = entity.name.ifBlank { entity.seasonKey },
                // 结束判定同理：whole_end 过了才算真正结束（展示期仍属本季）。
                ended = (entity.wholeEnd ?: entity.playEnd)?.let { now > it } ?: false,
                playStartSec = entity.playStart,
                playEndSec = entity.playEnd,
                wholeStartSec = entity.wholeStart,
                wholeEndSec = entity.wholeEnd,
            )
        }
    }

    private fun nowSec(): Long = System.currentTimeMillis() / 1000L

    companion object {
        fun factory(gameUid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T =
                    LadderViewModel(gameUid) as T
            }
    }
}
