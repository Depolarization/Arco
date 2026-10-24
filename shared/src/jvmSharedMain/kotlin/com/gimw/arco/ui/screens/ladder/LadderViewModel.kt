// 端外天梯展示页 ViewModel（设计 §2.2）：本地 seasons 表出赛季选择器 + 云端 `arco_ladder_ranking` 出榜单。
// 🔴 本页**不下拉战绩、不触发同步**：[refresh] 只重拉榜单——榜单是社交功能，绝不该牵动备份链路。
// 🔴 「当前赛季」判据直接复用段位页的 [currentSeasonOf]（同判据，两处数字/选中项必须一致），本类不另写一套。
// 🔴 昵称/头像（v3，2026-10-18）：**不在云端**——`arco_ladder_ranking` 只返回
//    game_uid/score/updated_at，云端不存这两样。展示数据来自
//    **本地 `profiles` 缓存 + `creator/home_info` 补拉**：
//      ① 本地 profiles 缓存（同玩者/本人）——同步返回，零网络；
//      ② 仍缺的查 `creator/home_info`——**分批 + 有限并发**（v4，2026-10-19），
//         每批结束才一次性刷 UI 并落盘；结果落本地缓存供下次直接用；**后台渐进刷新**，不阻塞首屏。
//    （补拉只读不写云：替他人写云会被归属闸 42501 拒。）
// 🔴 v4 修了旧实现的两个病：`.take(20)` 硬上限（26 人里后 6 个永远不解析）
//    + 串行 await（昵称涓流式出现，像要反复滑才刷新）。现在**没有家数上限**，
//    并发度 [LADDER_PROFILE_CONCURRENCY]，另有 [ensureProfiles] 兜底轮补漏网的人。
// 🔴 v5（2026-10-19）stale-while-revalidate：① 先用本地缓存照常显示（陈旧值先用，不闪白）；
//    ② 缓存超过 [LocalRepository.PROFILE_METADATA_TTL_MS]（现为 **24 小时**，用户 2026-10-19 选定「乙」）
//    的人进重拉名单，且**允许覆盖**行上的旧值（云侧 v3 不返回昵称，「行上有昵称」并不代表云端权威）。
// 🔴 v6（2026-10-19）榜单刷新策略 = 方案 B：重入页面**一律不重拉整表**；可见性开关只上行云侧字段 +
//    本地控制「自己那行」是否渲染（[selfVisible]）；唯一例外 = 从不可见变为可见时补拉一次。
//    服务端 `arco_ladder_ranking` 的 SQL 是 `WHERE visible = 1`，隐藏期间传 `p_include_uid`
//    也拿不到自己那行；但只要客户端不重拉，缓存里的旧榜单仍带着自己那行。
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
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.ui.screens.rank.currentSeasonOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.reflect.KClass

private const val TAG = "ArcoLadder"

/**
 * 一轮补拉里每批的人数（v4）。
 *
 * 🔴 旧实现是「串行逐个 + `.take(20)` 硬上限」：一页 26 人里后 6 个**永远**不解析，
 *    而串行 await 又让昵称一个一个往外冒（看起来像要来回滑才刷新）。
 *    现在改成**分批 + 有限并发**：一批一批来，每批结束才刷一次 UI。
 *    取 10 = 一页正常人数（26）≈ 3 批，既能在几秒内补完，又不会一次打满网关。
 */
private const val LADDER_PROFILE_BATCH_SIZE = 25

/**
 * 批内并发度（v4）。
 *
 * 🔴 不做成 20 路全并发：`creator/home_info` 走官方网关，过快会被节流/限流，
 *    而并发拉的是**别人**的资料，失败只是昵称晚点出现，不值得赌。
 *    4 路足够把「串行 ≈26s」压到「≈2s 一批」。
 */
private const val LADDER_PROFILE_CONCURRENCY = 8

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

/**
 * 「榜是空的」的三种原因（T10）。
 *
 * 🔴 存在的意义：T2 之前网关把失败吞成空榜，于是「云挂了 / 赛季没同步 / 真的没人上榜」
 *    在页面上是同一句话（「本赛季暂无排名数据」）——用户被误导。失败现在走错误态，
 *    这里只分类**拉取成功但为空**和**根本没赛季可查**两种情况。
 */
enum class EmptyReason {
    /** 本地没有 seasons，且服务端兜底也问不到当前赛季 ⇒ 先去同步战绩，不是网络问题。 */
    NoSeasonData,

    /** 查的这个赛季在服务端不存在（`season_found=false`）⇒ 榜单尚未同步上来。 */
    SeasonNotSynced,

    /** 赛季存在但确实没人上榜；**以及**「探针也失败」时的保守取值。 */
    ReallyEmpty,
}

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

    private val settings = SettingsPreferences()

    private val _seasons = MutableStateFlow<List<SeasonRow>>(emptyList())
    val seasons: StateFlow<List<SeasonRow>> = _seasons.asStateFlow()

    private val _selectedSeason = MutableStateFlow<String?>(null)
    val selectedSeason: StateFlow<String?> = _selectedSeason.asStateFlow()

    /**
     * **最近一次加载完成**的赛季（成功或失败都算完成）。
     * 🔴 2026-10-20：供 UI 判断「这一榜的数据真的到了」再回顶。
     *    只用 rows 判断会失效——切榜瞬间 rows 还是上一榜的非空数据。
     */
    private val _lastLoadedSeason = MutableStateFlow<String?>(null)
    val lastLoadedSeason: StateFlow<String?> = _lastLoadedSeason.asStateFlow()

    /** 刷新计数：只当「再拉一次」的信号位用，不携带任何数据。 */
    private val _refreshTicks = MutableStateFlow(0)

    private val _rows = MutableStateFlow<List<LadderRow>>(emptyList())
    val rows: StateFlow<List<LadderRow>> = _rows.asStateFlow()

    private val _loading = MutableStateFlow(true)

    /** 拉榜中（首帧 / 切榜 / 下拉刷新）。🔴 与「战绩同步中」无关——本页不触发同步。 */
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /**
     * 拉榜失败才为 true。🔴 T2 起 [CloudGateway.fetchLadderRanking] **任何失败都抛**（网络/状态码/协议变了），
     * 不再吞成空榜 ⇒ 「云请求失败」显示为错误态，**绝不伪装成「本赛季暂无排名数据」**。
     * 空榜只在「拉取成功但确实为空」时出现，由 [emptyReason] 三分类。
     */
    private val _error = MutableStateFlow(false)
    val error: StateFlow<Boolean> = _error.asStateFlow()

    /** 空榜分类（仅当 `_rows` 为空时才有展示意义）。默认 [EmptyReason.ReallyEmpty] = 沿用旧文案。 */
    private val _emptyReason = MutableStateFlow(EmptyReason.ReallyEmpty)
    val emptyReason: StateFlow<EmptyReason> = _emptyReason.asStateFlow()

    /** 高亮判据 = 当前账号 gameUid。 */
    val myUid: String? = gameUid

    /**
     * 🔴 有效可见性 = 云端备份开 ∧ 上榜开（与 MyScreen 的 `ladderEffective` 同口径）。
     *
     * 只用于**本地**控制「自己那行」是否渲染 + 判断补拉时机；云侧可见性字段由设置页直连网关上行。
     * 🔴 初值给 `true`：宁可先显示自己，也不要进页面时闪一下消失。
     */
    /** 当前账号 uid；由页面在拿到 `LocalAccounts` 后调用 [bindSelfUid] 注入（账号可能晚于 VM 就绪）。 */
    private val selfUid = MutableStateFlow<String?>(null)

    fun bindSelfUid(uid: String?) {
        selfUid.value = uid
    }

    /**
     * 🔴 2026-10-20 用户反馈（回归）：在「我的」页拨「参与端外天梯」后，天梯列表不会自动更新。
     *    根因：本页从未订阅 `selfVisible`，开关变化对榜单的影响没人接。
     *    🔴 监听必须放在 **ViewModel**（作用域跨 tab 存活），不能放页面：
     *       放在页面时，用户切到「我的」拨开关，天梯页的组合已被销毁、收集器被取消，
     *       切回来时 `drop(1)` 又会跳过当前值 ⇒ 依然不刷新。
     *    `drop(1)` 只跳过 StateFlow 的初值，避免进页面多拉一次。
     */
    val selfVisible: StateFlow<Boolean> = selfUid.flatMapLatest { uid ->
        // 🔴 2026-10-19：两个开关按账号独立 ⇒ 必须带 uid 读；uid 未就绪时先按「可见」处理（不闪消失）。
        if (uid == null) {
            kotlinx.coroutines.flow.flowOf(true)
        } else {
            combine(settings.cloudBackupEnabled(uid), settings.ladderVisible(uid)) { backup, ladder -> backup && ladder }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = true)

    /** 补拉轮单飞闸：滚到底会反复触发，只允许一个轮次在跑（见 [ensureProfiles]）。 */
    private val profileRoundRunning = AtomicBoolean(false)

    /**
     * 是否正在补拉玩家资料（头像/昵称）。
     * 🔴 2026-10-20 用户实测反馈（新设备）：占位头像阶段停留过久且**没有加载动画**，
     *    用户看不出「是在加载还是就这样了」。暴露该状态让行上能画一个 loading 指示。
     */
    private val _profilesLoading = MutableStateFlow(false)
    val profilesLoading: StateFlow<Boolean> = _profilesLoading.asStateFlow()

    init {
        // 🔴 开关变化 ⇒ 榜单内容会变（自己上榜/下榜），自动重拉一次。
        //    ⚠️ 必须放在 `selfVisible` 声明**之后**的 init 里：Kotlin 按声明顺序初始化，
        //       放在前面会在运行时拿到未初始化的属性（NPE）。
        viewModelScope.launch {
            selfVisible.drop(1).collect { refresh() }
        }
        // 赛季源 = 本地 seasons 表全量（设计 §2.2）。列表会随补抓而变，选中项掉出列表时重选。
        viewModelScope.launch {
            localRepo.observeSeasons().collect { entities ->
                _seasons.value = entities.toSeasonRows()
                val current = _selectedSeason.value
                if (current == null || _seasons.value.none { it.key == current }) {
                    val local = currentSeasonOf(entities, nowSec())?.seasonKey
                    // 🔴 T9：本地一条赛季都没有 ⇒ 问服务端「当前赛季是哪个」兜底。
                    //    ⚠️ 只在 local == null 时才发这一枪：本地已有赛季 ⇒ 一个额外请求都不发，
                    //    不许把兜底做成阻塞首屏的第二次往返。
                    // 🔴 T11-c：兜底探针失败（云服务连不上）必须落到「失败 + 重试」，
                    //    不能再与「服务端没有这个赛季」一起退化成 NoSeasonData ——
                    //    那正是把故障伪装成没数据（本次客诉的原始症状）。
                    var fallbackFailed = false
                    val fallbackKey = if (local != null) {
                        local
                    } else {
                        try {
                            cloud.fetchLadderSeasonStatus(null)?.currentSeasonKey
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            ArcoLog.w(TAG, "ladder season fallback failed", e)
                            fallbackFailed = true
                            null
                        }
                    }
                    _selectedSeason.value = fallbackKey
                    if (_selectedSeason.value == null) {
                        // 撤 loading：拉取路径（只认非空 key）永不进，否则页面会卡在菊花。
                        _rows.value = emptyList()
                        _loading.value = false
                        if (fallbackFailed) {
                            // 云服务不可达 ⇒ 走既有 ErrorBody（「同步失败，请稍后重试」+ [重试]），
                            // 复用已批准文案，不新增用户可见文案。
                            _error.value = true
                        } else {
                            // 兜底问到了但确实没有赛季 = 还没同步过，不是网络错误。
                            _error.value = false
                            _emptyReason.value = EmptyReason.NoSeasonData
                        }
                    }
                }
            }
        }
        // 🔴 首帧、切榜、刷新**共用这一条**拉取路径（collectLatest 取消上一次在飞的请求）——
        //    绝不让两条路径并发写同一个 rows，否则旧榜会盖掉新榜。
        viewModelScope.launch {
            combine(_selectedSeason, _refreshTicks) { key, ticks -> key to ticks }
                .collectLatest { (key, _) -> if (key != null) fetch(key) }
        }
        // 🔴 方案 B：可见性只本地控制「自己那行」是否渲染，重入**不重拉整表**。
        //    唯一例外 = 从不可见变为可见（false → true）的那一瞬间补拉一次——
        //    隐藏期间服务端 `WHERE visible = 1` 不会返回自己那行，重新上榜后得补拉才有最新分数/名次。
        viewModelScope.launch {
            var last: Boolean? = null
            // 🔴 不要加 `.distinctUntilChanged()`：StateFlow 本身已按值去重，再套一层会被 Kotlin
            //    判为 deprecated 并**当错误**（`Applying 'distinctUntilChanged' to StateFlow has no effect`）。
            selfVisible.collect { visible ->
                val previous = last
                last = visible
                // 🔴 previous == null = 首帧初值（或首次收集到的持久值），不算上升沿；
                //    否则每次进页面都会拉一次，等于回到旧的「重入重拉」行为。
                // 🔴 下降沿（true → false）只把缓存里自己那行本地剔除，**不发任何网络请求**
                //    （云侧字段由设置页上行；服务端隐藏后本来也查不到自己）。
                // 🔴 单飞：refresh() 走上面那条 collectLatest 拉取路径，重复触发会取消上一次在飞的请求，
                //    不会叠出两个并发请求。
                when {
                    previous == false && visible -> refresh()
                    previous == true && !visible -> _rows.update { applySelfVisibility(it) }
                }
            }
        }
    }

    /** 下拉刷新 / 错误态重试：**只重拉榜单**，不碰战绩同步（设计 §2.2）。 */
    fun refresh() {
        _refreshTicks.update { it + 1 }
    }

    fun selectSeason(key: String) {
        if (_selectedSeason.value == key) return
        _selectedSeason.value = key
        // 🔴 2026-10-20 根因修复（用户第五次反馈「切榜不回顶」）：
        //    拉取路径 `fetch()` **不清空 rows**，于是切榜后短时间内列表仍是上一季的数据；
        //    等新数据到达、items 变化时，LazyColumn 会按 **item key 重锚定**（保证原先可见的 key 还在原地），
        //    而两个赛季的榜单**共用大量 uid** ⇒ 列表被拽回相近下标，表现为「停在榜中部」。
        //    同时 `isRefreshing = loading && rows.isNotEmpty()` 在旧数据还在时为 true，
        //    PullToRefreshBox 转圈 ⇒ 用户看到「被强制刷新了一下」。
        //    清空后列表只剩 `item(key = "loading")`：新数据到达时没有可锚定的 key ⇒ 必然从顶部开始；
        //    且 rows 空 ⇒ 不会误触发下拉刷新的转圈，改走整页 loading 分支。
        //    「下拉刷新」路径不经这里，仍保留滚动位置（常规预期）。
        _rows.value = emptyList()
        _lastLoadedSeason.value = null
    }

    /**
     * 拉一榜。`limit` 取服务端上限（[CloudBaseGateway.LADDER_RANKING_MAX_LIMIT]）——
     * 🔴 本页**不做分页加载更多**：上限之外的名次对玩家没有可操作性（YAGNI）。
     * `includeUid` 让服务端把本人追加到结果尾部（不在本页时才追加），避免「我的排名」查不到。
     */
    private suspend fun fetch(seasonKey: String) {
        _loading.value = true
        _error.value = false
        // 每次拉取先回到「保守文案」，成功且为空时再按服务端证据分类。
        _emptyReason.value = EmptyReason.ReallyEmpty
        try {
            val fetched = cloud.fetchLadderRanking(
                seasonKey = seasonKey,
                limit = CloudBaseGateway.LADDER_RANKING_MAX_LIMIT,
                includeUid = gameUid,
            )
            // ① 先用本地已缓存的资料即时补显（零网络）。② 仍缺的后台渐进补拉。
            val seeded = applyLocalProfiles(fetched)
            // 🔴 2026-10-24（Task 1-C）：本人那行的分数一律用**本地现算值**覆盖云端值，
            //    保证段位页与排行榜对本人显示同一个分（云端可能被服务端钳位压低，见 [patchSelfScoreWithLocal]）。
            val patched = patchSelfScoreWithLocal(seeded, seasonKey)
            // 🔴 取到数据之后、写 `_rows` 之前按有效可见性过滤「自己那行」。
            _rows.value = applySelfVisibility(patched)
            // 🔴 补拉必须**另起协程**，不能在 fetch 里 await：否则 loading 直到整轮网关调用
            //    全部结束才转 false，用户会盯着菊花等十几秒才看到已经拿到的榜单。
            // 🔴 2026-10-19：闸门从「有缺昵称的」放宽为「**有行**」——本轮多了 stale-while-revalidate，
            //    「有昵称但已过 TTL」的人也要重问 home_info，光看 hasNickname 会漏掉整类。
            //    放宽**不增加网关流量**：真正没活干时 [resolveMissingProfiles] 会算完目标集合直接返回。
            if (seeded.isEmpty()) {
                // 🔴 T10：拉取成功却是空榜 ⇒ 问一次服务端「这个赛季到底有没有」，
                //    区分「榜单未同步」与「真的没人上榜」，不再一律说「本赛季暂无排名数据」。
                _emptyReason.value = classifyEmptyRanking(seasonKey)
            } else {
                ensureProfiles()
            }
        } catch (e: CancellationException) {
            // 🔴 取消必须重抛：兜底 catch 会把它一并吞掉，切榜/退页的协程取消就失效了。
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "ladder fetch failed", e)
            _rows.value = applySelfVisibility(emptyList())
            _error.value = true
        } finally {
            // 🔴 不论成败都标记「这一榜加载过了」，UI 据此回顶（失败也要回，否则停在半空）。
            _lastLoadedSeason.value = seasonKey
            _loading.value = false
        }
    }

    /**
     * 「拉榜成功但榜为空」的分类（T10）：问一次服务端赛季状态。
     *
     * 🔴 探针失败时**保守**取 [EmptyReason.ReallyEmpty]——没证据就不宣称「未同步」，维持原文案。
     *    （2026-10-22 T11-c 起探针会抛 [com.gimw.arco.data.cloud.CloudException]，
     *     这里必须自己兜住：能走到本函数说明拉榜本身已成功，探针再失败只是少一条证据，
     *     不该因此把已经拉到的空榜改判成「失败」。）
     *    `season_found=false` ⇒ 这个赛季在服务端根本没有榜数据 = [EmptyReason.SeasonNotSynced]。
     */
    private suspend fun classifyEmptyRanking(seasonKey: String): EmptyReason {
        val status = try {
            cloud.fetchLadderSeasonStatus(seasonKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "ladder empty: season status probe failed, keep ReallyEmpty", e)
            null
        } ?: return EmptyReason.ReallyEmpty
        ArcoLog.i(TAG, "ladder empty: season=$seasonKey found=${status.seasonFound} visible=${status.visiblePlayers}")
        return if (status.seasonFound) EmptyReason.ReallyEmpty else EmptyReason.SeasonNotSynced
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

    /** 与 UI 的高亮判据 `mine` 同源：`row.gameUid == vm.myUid`。 */
    private fun LadderRow.isMine(): Boolean = myUid != null && gameUid == myUid

    /**
     * 🔴 **所有**写 [_rows] 的路径都必须过这里：首榜 / 下拉刷新 / 切赛季 / 补拉批次无一例外，
     * 否则会出现「刷新后自己又冒出来」。
     *
     * 不可见 ⇒ 从列表里本地剔除自己那行（不下云、不发请求）；可见 ⇒ 原样保留。
     * 🔴 只控制渲染：云侧可见性字段由设置页直连网关上行，本函数不碰网络。
     */
    private fun applySelfVisibility(rows: List<LadderRow>): List<LadderRow> =
        if (selfVisible.value) rows else rows.filterNot { it.isMine() }

    /**
     * Task 1-C：把「本人那行」的分数换成本地现算值（`tier_scores.endScore`）。
     *
     * 🔴 为什么需要：云端分可能被服务端**钳位**压低了 —— `arco_submit_ladder_score` 把分数钳到
     *    `base + 80 * greatest(服务端已知该赛季局数, 天数*60)`，而分数是在战绩上传**之前**上报的
     *    （见 `SyncOrchestrator` 里 Task 1-B 的注释），服务端局数偏旧 ⇒ 上限偏低 ⇒ 云端分被压低。
     *    段位页读本地现算值、排行榜读云端值 ⇒ **两台页面对本人显示不同分**。
     *    这里让本人那一行**永远显示本地值**，与段位页同源，彻底消除不一致。
     * 🔴 只改自己那一行：别人的行没有本地权威值，仍以云端为准。
     * 🔴 取不到本地值（uid 未就绪 / 无 tier_scores / 赛季不匹配 / 读库异常）⇒ **原样返回**，
     *    绝不用 0 或猜测值覆盖（宁可不改，也不显示错值）。
     * ⚠️ 已知边界：只改**分值**、不重排行序 —— 排序仍以云端为准（本地重排会与服务端名次脱节，
     *    且 `includeUid` 追加到尾部的行本就不在云端序里）。若本地分高于云端分，
     *    该行可能停在比「按本地分」更低的位置；这是可接受的取舍（分值正确 > 位置正确）。
     */
    private suspend fun patchSelfScoreWithLocal(rows: List<LadderRow>, seasonKey: String): List<LadderRow> {
        val uid = selfUid.value ?: return rows
        if (rows.none { it.gameUid == uid }) return rows
        val localEnd = try {
            localRepo.observeTierScores(uid).first().firstOrNull { it.seasonKey == seasonKey }?.endScore
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "patchSelfScore: read tier_scores failed", e)
            null
        } ?: return rows
        ArcoLog.i(TAG, "ladder self score patched to local: season=$seasonKey endScore=$localEnd")
        return rows.map { if (it.gameUid == uid) it.copy(score = localEnd) else it }
    }

    /**
     * 后台补拉昵称/头像：**分批 + 批内有限并发**，每批结束一次性刷 UI + 落盘。
     *
     * 🔴 **没有家数上限**（v4）：旧实现的 `.take(20)` 会让 26 人榜的后 6 人**永远**是占位头像。
     *    「不打一百次网关」那个顾虑改用**并发度**控制（[LADDER_PROFILE_CONCURRENCY]），而不是砍人数。
     *
     * 🔴 **每批只 `_rows.update` 一次**：旧实现每个 uid 更新一次状态 ⇒ 每次都重组整张榜。
     *
     * 🔴 只在仍是当前选中赛季时才写 `_rows`（切榜后旧榜的结果不许回流覆盖新榜）。
     * 🔴 不写云端：服务端归属闸只允许上报自己，替他人写会被 42501 拒；结果只落本地缓存。
     * 🔴 单个 uid 失败（`homeInfo` 内部已吞成 null）静默跳过，**不中断整轮**。
     *
     * 🔴 数据来源：昵称/头像来自**本地 `profiles` 缓存 + `creator/home_info` 补拉**；
     *    云端不存这两样（`arco_ladder_ranking` 只返回 game_uid/score/updated_at）。
     *
     * 🔴 2026-10-19 **stale-while-revalidate**：目标集合不再只有「`!hasNickname`」，还包括
     *    **本地已过 TTL**（[LocalRepository.PROFILE_METADATA_TTL_MS]，现为 **24 小时**，
     *    用户 2026-10-19 选定「乙」）的人；过期者会在本轮重新进补拉目标。
     *    用户真机反馈「别人换了头像/昵称，本机永远旧值」——补显分级的第一级（本地缓存）原来永不失效。
     *    这类人走 [applyRefreshed]（**允许**覆盖行上的旧值），未命中 TTL 的人仍走 [applyLearned]
     *    保持原值（行上的旧值只来自更早的本地缓存/补拉；云侧 v3 **不返回**昵称）。
     */
    private suspend fun resolveMissingProfiles(seasonKey: String) {
        val stale = try {
            localRepo.staleProfileUids(System.currentTimeMillis() - LocalRepository.PROFILE_METADATA_TTL_MS).toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "staleProfileUids failed", e)
            emptySet()
        }
        val targets = _rows.value
            .filter { !it.hasNickname || it.gameUid in stale }
            .map { it.gameUid }
            .distinct()
        if (targets.isEmpty()) return

        for (batch in targets.chunked(LADDER_PROFILE_BATCH_SIZE)) {
            // 批内按并发度切小组，组内 async、组间 awaitAll ⇒ 任何时刻最多 N 个在飞的网关请求。
            val learned = ArrayList<ProfileEntity>(batch.size)
            for (group in batch.chunked(LADDER_PROFILE_CONCURRENCY)) {
                val fetched = coroutineScope {
                    group.map { uid -> async { uid to uid.toLongOrNull()?.let { homeInfo(it) } } }
                        .awaitAll()
                }
                for ((uid, info) in fetched) {
                    if (info == null) continue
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
                }
            }
            if (learned.isEmpty()) continue

            // 落盘 + 刷 UI 都按批做一次（单 uid 失败只少一条，不牵连整批）。
            // 🔴 insertPeerProfiles = IGNORE 建行 + 刷新昵称/头像/缩略图/抓取时刻，**不动** avatarFullKey。
            try {
                localRepo.insertPeerProfiles(learned)
            } catch (e: Exception) {
                ArcoLog.w(TAG, "cache profiles failed", e)
            }
            if (_selectedSeason.value != seasonKey) continue
            val byUid = learned.associateBy { it.gameUid }
            _rows.update { current ->
                applySelfVisibility(
                    current.map { row ->
                        val profile = byUid[row.gameUid] ?: return@map row
                        if (row.gameUid in stale) row.applyRefreshed(profile) else row.applyLearned(profile)
                    },
                )
            }
        }
    }

    /**
     * 兜底轮：再补一轮缺失资料（补首轮漏掉/超时的人）。**幂等 + 单飞**，可反复调。
     *
     * 🔴 单飞：滚到底/反复触发只允许一个补拉轮在跑（`compareAndSet` 抢占，结束必释放）。
     * 🔴 幂等：命中目标只取「`_rows` 里仍没有昵称」**或**「本地已过 TTL」的人——上一轮补到的已进 `_rows`
     *    且已落本地缓存（`fetchedAt` 刷成当前时刻 ⇒ 不再是 stale），下一轮不会再打网络；
     *    仍失败的才会被重试（这正是兜底轮存在的意义）。
     * 🔴 没有选中赛季时直接返回（无从判断「当前榜」是谁）。
     */
    fun ensureProfiles() {
        val seasonKey = _selectedSeason.value ?: return
        if (!profileRoundRunning.compareAndSet(false, true)) return
        viewModelScope.launch {
            _profilesLoading.value = true
            try {
                resolveMissingProfiles(seasonKey)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ArcoLog.w(TAG, "resolve profiles failed", e)
            } finally {
                profileRoundRunning.set(false)
                _profilesLoading.value = false
            }
        }
    }

    /** 把本轮补拉到的资料贴到行上（行上已有昵称且未过 TTL 时保持原值，交给 [applyRefreshed] 刷新）。 */
    private fun LadderRow.applyLearned(profile: ProfileEntity): LadderRow {
        if (hasNickname) return this
        return copy(
            nickname = profile.nickname.orEmpty(),
            avatarType = profile.avatarType ?: avatarType,
            avatarThumbKey = profile.avatarThumbKey ?: avatarThumbKey,
        )
    }

    /**
     * 「本地已过 TTL ⇒ 这一轮是来刷新它」的贴法：**无条件**写入昵称/头像。
     *
     * 🔴 为什么不能沿用 [applyLearned] 的 `if (hasNickname) return this`：
     *    云侧 v3 的 `arco_ladder_ranking` **已经不带昵称了**，昵称/头像只来自
     *    **本地 `profiles` 缓存 + `creator/home_info` 补拉**；行上的 `hasNickname` 就是**本地旧缓存**——
     *    拿它当「权威」就会把「刷新」变成「永远不刷新」，正是本单要修的病。
     *    行上的 nickname 本来就没权威可言：能被 `staleUids` 命中 ⇒ 它要么没昵称、要么已过 TTL。
     *
     * 🔴 只写这三个字段，**不动 avatarFullKey**（LadderRow 上也没有这个字段）。
     */
    private fun LadderRow.applyRefreshed(profile: ProfileEntity): LadderRow = copy(
        nickname = profile.nickname.orEmpty(),
        avatarType = profile.avatarType ?: avatarType,
        avatarThumbKey = profile.avatarThumbKey ?: avatarThumbKey,
    )

    private fun LadderRow.fillFrom(profile: ProfileEntity?): LadderRow {
        if (profile == null) return this
        val nick = profile.nickname.orEmpty()
        // 行上已有昵称（来自本地缓存）时不拿缓存旧值覆盖；刷新交给 TTL 分支。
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
