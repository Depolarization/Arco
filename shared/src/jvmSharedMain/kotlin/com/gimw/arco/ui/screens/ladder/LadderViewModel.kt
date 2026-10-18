// 端外天梯展示页 ViewModel（设计 §2.2）：本地 seasons 表出赛季选择器 + 云端 `arco_ladder_ranking` 出榜单。
// 🔴 本页**不下拉战绩、不触发同步**：[refresh] 只重拉榜单——榜单是社交功能，绝不该牵动备份链路。
// 🔴 「当前赛季」判据直接复用段位页的 [currentSeasonOf]（同判据，两处数字/选中项必须一致），本类不另写一套。
// 🔴 昵称/头像（v3，2026-10-18）：云侧 `arco_profiles` 只存「各人自己上报的那条」⇒ 可能为空。
//    补显分两级，**都只读不写云**（替他人写云会被归属闸 42501 拒）：
//      ① 本地 profiles 缓存（同玩者/本人）——同步返回，零网络；
//      ② 仍缺的逐個查 `creator/home_info`（每轮上限 [MAX_LADDER_PROFILE_FETCHES]），
//         结果落本地缓存供下次直接用；**后台渐进刷新**，不阻塞首屏。
package com.gimw.arco.ui.screens.ladder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.LadderRow
import com.gimw.arco.data.gateway.CreatorHomeInfo
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.sync.SyncOrchestrator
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

/**
 * 每轮补拉资料的家数上限。
 *
 * 一页榜最多 100 人，但昵称/头像属「锦上添花」：**不为了显示名字打一百次网关**。
 * 取 20 与本工程 `MAX_PEER_PROFILE_FETCHES` 同口径；超出的下次进页接着补（已有本地缓存的不再打）。
 */
private const val MAX_LADDER_PROFILE_FETCHES = 20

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
    /**
     * 查任意玩家的 `creator/home_info`（昵称 + 千星头像）。
     *
     * 默认实现借同步链路的**同一个** [SyncOrchestrator]（共享 token 缓存与官方节流预算，
     * 与 `createPeerRepository` 同口径）；单测可注入假实现。
     * 🔴 失败一律吞成 null：补名字是锦上添花，绝不能让它把榜单打失败。
     */
    private val homeInfo: suspend (Long) -> CreatorHomeInfo? = { uid ->
        try {
            SyncOrchestrator.get().fetchHomeInfo(uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "home_info failed uid=$uid", e)
            null
        }
    },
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

    /** 高亮判据 = 当前账号 gameUid。 */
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
            val fetched = cloud.fetchLadderRanking(
                seasonKey = seasonKey,
                limit = CloudBaseGateway.LADDER_RANKING_MAX_LIMIT,
                includeUid = gameUid,
            )
            // ① 先用本地已缓存的资料即时补显（零网络）。② 仍缺的后台渐进补拉。
            val seeded = applyLocalProfiles(fetched)
            _rows.value = seeded
            // 🔴 补拉必须**另起协程**，不能在 fetch 里 await：否则 loading 直到 20 次网关调用
            //    全部结束才转 false，用户会盯着菊花等十几秒才看到已经拿到的榜单。
            if (seeded.any { !it.hasNickname }) {
                viewModelScope.launch { resolveMissingProfiles(seasonKey) }
            }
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

    /** 用本地 profiles 缓存填昵称/头像（同玩者、本人）。纯映射，不写盘。 */
    private suspend fun applyLocalProfiles(rows: List<LadderRow>): List<LadderRow> {
        if (rows.isEmpty()) return rows
        val known = try {
            localRepo.listProfiles().associateBy { it.gameUid }
        } catch (e: Exception) {
            ArcoLog.w(TAG, "listProfiles failed", e)
            emptyMap()
        }
        if (known.isEmpty()) return rows
        return rows.map { row -> row.fillFrom(known[row.gameUid]) }
    }

    /**
     * 后台补拉缺失的昵称/头像：每轮最多 [MAX_LADDER_PROFILE_FETCHES] 个，**逐个**更新到 UI。
     *
     * 🔴 只在仍是当前选中赛季时才写 `_rows`（切榜后旧榜的结果不许回流覆盖新榜）。
     * 🔴 不写云端：服务端归属闸只允许上报自己，替他人写会被 42501 拒；结果只落本地缓存。
     */
    private suspend fun resolveMissingProfiles(seasonKey: String) {
        val targets = _rows.value
            .filter { !it.hasNickname }
            .map { it.gameUid }
            .distinct()
            .take(MAX_LADDER_PROFILE_FETCHES)
        if (targets.isEmpty()) return

        val learned = ArrayList<ProfileEntity>(targets.size)
        for (uid in targets) {
            val numeric = uid.toLongOrNull() ?: continue
            val info = homeInfo(numeric) ?: continue
            val nick = info.nickname.orEmpty()
            if (nick.isBlank()) continue
            learned += ProfileEntity(
                gameUid = uid,
                nickname = nick,
                avatarType = info.avatarType,
                avatarFullKey = info.avatarFullKey,
                avatarThumbKey = info.avatarThumbKey,
                fetchedAt = System.currentTimeMillis(),
            )
            if (_selectedSeason.value == seasonKey) {
                _rows.update { current ->
                    current.map { row ->
                        if (row.gameUid == uid) {
                            row.copy(
                                nickname = nick,
                                avatarType = info.avatarType,
                                avatarThumbKey = info.avatarThumbKey,
                            )
                        } else {
                            row
                        }
                    }
                }
            }
        }
        if (learned.isNotEmpty()) {
            try {
                localRepo.insertPeerProfiles(learned)
            } catch (e: Exception) {
                ArcoLog.w(TAG, "cache profiles failed", e)
            }
        }
    }

    private fun LadderRow.fillFrom(profile: ProfileEntity?): LadderRow {
        if (profile == null) return this
        val nick = profile.nickname.orEmpty()
        // 云端已有昵称时不被本地旧缓存覆盖（云端是各人自己报的，更新更权威）。
        if (hasNickname || nick.isBlank()) return this
        return copy(
            nickname = nick,
            avatarType = profile.avatarType ?: avatarType,
            avatarThumbKey = profile.avatarThumbKey ?: avatarThumbKey,
        )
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
