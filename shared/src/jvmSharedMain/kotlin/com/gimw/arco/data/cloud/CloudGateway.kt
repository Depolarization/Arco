package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity

/**
 * 端外天梯「上榜状态」的云侧取值（对应 `arco_ladder_scores.visible smallint` + `CHECK IN (0,1)`）。
 *
 * 🔴 云侧是 **smallint 0/1，不是 boolean**（2026-10-18 v2 迁移）；`arco_set_ladder_visibility`
 *    的主版签名是 `p_visible smallint`，曾经的 `p_visible boolean` 兼容重载**已按用户裁决删除**
 *    （客户端仍在内测，无历史包需要兼容）⇒ 传布尔会被 PostgREST 判「找不到候选函数」（42883/PGRST202）。
 */
const val LADDER_VISIBLE_LISTED: Int = 1

/** 下榜：该玩家全部赛季行不进榜，也不占榜索引（见 partial index `WHERE visible = 1`）。 */
const val LADDER_VISIBLE_UNLISTED: Int = 0

data class CloudUploadResult(
    val ok: Boolean,
    val uploadedMatches: Int = 0,
    val message: String? = null,
    val code: Long? = null,
    /**
     * 🔴 失败来自 [CloudTokens.isCoolingDown] 的**负缓存重放**（本轮一个请求都没发）。
     * 调用方不得把它当新失败：不得刷新回执时间戳（否则「切号就出现 1 分钟前」的幽灵报错复现），
     * 也不得据此弹 Snackbar。成功结果恒为 false。
     */
    val replayed: Boolean = false,
)

/** 云端公开对局视图（arco_public_games）的一行：只有胜负与昵称/头像，无 K/D/A。 */
data class PublicGameRow(
    val playAt: Long,
    val gameUid: String,
    val resultRaw: Int?,
    val nickname: String?,
    val avatarType: Int?,
    val avatarThumbKey: String?,
)

data class PublicGamesResult(
    val ok: Boolean,
    val message: String? = null,
    val rows: List<PublicGameRow> = emptyList(),
) {
    companion object {
        val DISABLED = PublicGamesResult(false, CloudBaseGateway.MESSAGE_DISABLED)
    }
}

/**
 * 端外天梯榜单的一行（云侧 `arco_ladder_scores` 的只读投影，设计方案 §2.1）。
 *
 * 🔴 只含对外可公开字段：**没有** K/D/A、没有昵称（与 `arco_public_games` 同口径按 game_uid 现拉）。
 * [updatedAtIso] 是服务端 `timestamptz` 的原文（ISO-8601），展示层负责相对时间换算，解析失败可为空。
 */
/**
 * 榜单一行。
 *
 * 🔴 [nickname]/[avatarType]/[avatarThumbKey] **不来自云端**（2026-10-19 线上直查订正）：
 *    `arco_ladder_ranking` 只返回 `(game_uid, score, updated_at)`；`arco_public_games` 只有
 *    `(play_at, game_uid, result_raw)`；`arco_profiles` 表在库里**根本不存在**，客户端也从不调用
 *    `arco_submit_profile`。⇒ 这三个字段由**本地 `profiles` 缓存 + `creator/home_info` 实时补拉**填充，
 *    云端一个昵称、一个头像都没存（符合用户「只存 UID」的裁决）。
 *    **可能为空**：本地还没补到这个人（首屏首批未回来 / home_info 失败）。
 *    展示层必须能优雅退化 —— 不得编造昵称、不得自造色块头像（规格 §8.4.1）。
 *
 * ⚠️ 旧注释曾写「v3 起 LEFT JOIN arco_profiles 回榜单」，与线上实现不符，已作废。
 */
data class LadderRow(
    val gameUid: String,
    val score: Long,
    val updatedAtIso: String?,
    val nickname: String = "",
    val avatarType: Int? = null,
    val avatarThumbKey: String? = null,
) {
    /** 昵称去空白后可用；空串/全空白一律视为「暂无昵称」。 */
    val hasNickname: Boolean get() = nickname.isNotBlank()
}

/**
 * 云端「某个赛季在天梯上的上榜状态」（只读 RPC `arco_ladder_season_status` 的一行，anon 可调）。
 *
 * 用途只有两个：**①** 本地没有 seasons 数据时，问服务端「当前赛季是哪个」（[currentSeasonKey]）做兜底；
 * **②** 榜单拉到空时，区分「这个赛季服务端根本没有（未同步）」与「有赛季但确实没人上榜」。
 * 🔴 字段名是 camelCase，但 PostgREST 返回**蛇形**（`requested_key` / `season_is_ongoing` …），
 *    映射在 `mapLadderSeasonStatus` 里做，别在这里想当然。
 */
data class LadderSeasonStatus(
    /** 本次询问的赛季键（[CloudGateway.fetchLadderSeasonStatus] 传 null 时这里也是 null）。 */
    val requestedKey: String?,
    /** 服务端是否存在该赛季的榜数据；false ⇒ 榜单为空是「没同步」，不是「没人上榜」。 */
    val seasonFound: Boolean,
    val seasonName: String?,
    val seasonIsOngoing: Boolean,
    /** 该赛季 visible=1 的人数（seasonFound=false 时为 0）。 */
    val visiblePlayers: Long,
    /** 服务端判定的当前赛季键（season_found 与否都会给出，是本地无赛季时的兜底依据）。 */
    val currentSeasonKey: String?,
    val currentSeasonName: String?,
)

interface CloudGateway {
    suspend fun uploadNew(
        matches: List<MatchEntity>,
        levelStat: LevelStatEntity?,
        profile: ProfileEntity?,
    ): CloudUploadResult

    suspend fun downloadCloudData(gameUid: String): CloudSnapshot

    /**
     * 增量下行：只拉 `play_at >= sincePlayAtSec` 的行；[sincePlayAtSec]=null ⇒ 全量。
     * 默认委托全量实现（换机/新账号本机无数据时上层传 null）；[CloudBaseGateway] 覆写为带水位过滤的真实现。
     */
    suspend fun downloadCloudData(gameUid: String, sincePlayAtSec: Long?): CloudSnapshot =
        downloadCloudData(gameUid)

    /** 用「自己的」gameUid 登录，拉 [fromSec, toSec] 内所有人的对局（闭区间，秒）。 */
    suspend fun fetchPublicGames(gameUid: String, fromSec: Long, toSec: Long): PublicGamesResult

    /**
     * 定向拉取**单个** peer 的公开对局（2026-11-14 P0-4，玩家信息对话框自愈；服务端过滤 `game_uid=eq.[peerUid]`）。
     *
     * - [fromSec] != null ⇒ **增量**：`play_at >= fromSec`（升序）——水位 = 该 peer 本地 MAX(play_at)，
     *   只拉本地还没有的新行；
     * - [fromSec] == null ⇒ **最新 [limit] 局**（降序）——本地无该玩家任何行时的首拉，
     *   「最近 N 局」对任意不活跃玩家都能给出真实的最晚一局，负载恒有硬上界。
     *
     * 🔴 单请求、不翻页：[limit] 由调用方钳在 [CloudBaseGateway.PAGE_SIZE] 内。
     * 🔴 带本人票与 [fetchPublicGames] 同姿势：票用于请求归因，公开行本身 anon 可读。
     */
    suspend fun fetchPeerGames(gameUid: String, peerUid: String, fromSec: Long?, limit: Int): PublicGamesResult

    // ------------------------------------------------------------------ 端外天梯（方案 A：客户端自算上报）

    /**
     * 上报本人在 [seasonKey] 赛季的段位分数（云侧 `arco_submit_ladder_score`，唯一写入口）。
     *
     * **何时调**：合并上行成功之后，把本地 `tier_scores` 的**全部有分赛季**逐行报一次
     *   （同步挂点见设计方案 §2.2；服务端是幂等 upsert，重复上报同一分数无副作用）。
     *
     * **失败语义**：best-effort，返回 `false` 即「没报成」。
     *   🔴 不抛异常、不写 [CloudResultStore]（UI 的云状态行只代表战绩备份，绝不被榜单污染）、
     *   不改变本轮 `SyncOutcome`；调用方只记一条 `ArcoLog.w`。
     *   判据 **HTTP 200|204 都算成功**（void RPC：2026-10-18 热度 workflow 踩过「只认 200」的坑）。
     *
     * @param seasonKey 赛季键（与本地 `seasons.seasonKey` 同源）
     * @param score 分数，服务端 CHECK 兜 0..1000000
     */
    suspend fun submitLadderScore(gameUid: String, seasonKey: String, score: Long): Boolean

    /**
     * 静默上报「我的好友中玩过该关卡」的 uid 列表（好友关系拓扑，ARCO-好友关系拓扑-可行性报告 §4；
     * 🔴 PII 口径变更 2026-10-28 用户批准：云端持久化好友 uid，不含昵称/头像）。
     *
     * **何时调**：同步主链路内、云端备份总闸之后、24h 节流（SettingsPreferences `friend_report_at_<uid>`）。
     * 云侧 `arco_submit_friend_reports` 为**覆盖式刷新**（同报告者先删后插，保留 first_seen）。
     *
     * **失败语义**：best-effort，返回 `false` 即「没报成」——不抛、不写 [CloudResultStore]、
     * 不改变本轮 `SyncOutcome`（与 [submitLadderScore] 同纪律）。
     *
     * 🔴 2026-11-01 用户裁决：**不再上报 levelId**。云端该列实测全表只有一个取值，是冗余列，已删；
     *   关卡维度只保留在本地（friend_rate 查询与快照比对仍按关卡），云侧只有「谁的好友里有谁」。
     */
    suspend fun submitFriendReports(gameUid: String, friendUids: List<String>): Boolean

    /**
     * 好友数据差分上报：只提交相对上次成功快照的增删，云侧 RPC 幂等。
     * 无快照时不得调用本方法，必须先用 [submitFriendReports] 覆盖式 bootstrap。
     * 失败语义同 [submitFriendReports]。同样不再上报 levelId（见上）。
     */
    suspend fun submitFriendReportDelta(
        gameUid: String,
        added: List<String>,
        removed: List<String>,
    ): Boolean

    /**
     * 切换本人在端外天梯的上榜状态（云侧 `arco_set_ladder_visibility`，方案 §2.5 可见性专线）。
     *
     * **何时调**：用户在「我的」页拨动上榜开关时——**直连、不受同步窗口/合并上行/云端备份总闸门控**，
     *   可见性随时可改，与分数上报是两段式。关 ⇒ 把本人**全部**赛季行的 `visible` 置 false。
     *
     * 🔴 **入参是 `Int`（0/1），不是 `Boolean`**（2026-10-18 用户裁决）：
     *   云侧 `visible` 列已迁移为 `smallint(0/1)`，RPC 主版签名是 `p_visible smallint`。
     *   曾经的 `p_visible boolean` 兼容重载**已按用户裁决删除**（客户端仍在内测，无历史包需要兼容）。
     *   ⇒ PostgREST 按 JSON 值类型挑重载，传 `true/false` 会「找不到候选函数」（42883/PGRST202）。
     *   调用方负责把 UI 的开关状态映射成 [visible] = 1 / 0。
     *
     * **失败语义**：同 [submitLadderScore]——返回 `false` 而不抛，调用方负责提示/重试。
     *
     * @param visible `1` = 上榜，`0` = 下榜；其它值会被服务端 CHECK 拒绝
     */
    suspend fun setLadderVisibility(gameUid: String, visible: Int): Boolean

    /**
     * 回读**云端**的当前赛季上榜可见性（跨端一致性）。
     *
     * 🔴 为什么需要：本地开关是按账号分键的 DataStore 值，云端只有 `arco_ladder_scores.visible`。
     *    没有回读路径时，A 端改了、B 端不知道，B 端下次发布还会用旧值覆盖 ⇒ **永不同步**。
     *    这里让「云端」成为唯一事实来源，本地只做缓存。
     *
     * @return `(season_key, 是否上榜)`；无行 / 未登录 / 失败返回 null（调用方保持本地值不动）。
     */
    suspend fun fetchLadderVisibility(gameUid: String): Pair<String, Boolean>?

    /**
     * 读榜（云侧 `arco_ladder_ranking`）。
     *
     * **何时调**：天梯页展示 / 刷新。🔴 读榜是**公开**的（RLS `select=true`，anon 可读）⇒
     *   本方法**不带用户票**，只用 anon（apikey）头——未登录也能看公榜。
     *
     * **分页**：keyset 游标，[beforeScore]/[beforeUid] 取上一页末行的 (score, game_uid)；
     *   首屏传 null。[limit] 客户端与服务端**双双钳到 1..100**，超过 100 传什么都没用。
     * [includeUid] 是「我的排名」优化：非空时若该 uid 不在本页结果里，服务端会**追加到结果尾部**
     *   （不改排序、不受 limit 约束）；已经在本页里则不重复追加。
     *
     * 🔴 **失败语义（T2 起改）**：任何失败都**抛出**，不再返回空列表——
     *   网络/状态码 ⇒ `CloudException.Transport`，响应体不是数组（协议变了）⇒
     *   `CloudException.ProtocolChanged`。**空列表只可能是「真的没人上榜」**。
     *   上层 `LadderViewModel.fetch` 的 catch 分支据此置错误态；返回空则走空态三分类（[fetchLadderSeasonStatus]）。
     */
    suspend fun fetchLadderRanking(
        seasonKey: String,
        limit: Int = 100,
        beforeScore: Long? = null,
        beforeUid: String? = null,
        includeUid: String? = null,
    ): List<LadderRow>

    /**
     * 问服务端「这个赛季在天梯上是什么状态」（云侧 `arco_ladder_season_status`，只读、anon 可调）。
     *
     * **何时调**（两处，都在天梯页）：
     *   ① 本地 `seasons` 表为空 ⇒ [seasonKey] 传 null，用返回的 `currentSeasonKey` 兜底选榜；
     *   ② 拉榜**成功但为空** ⇒ 用 `seasonFound` 区分「未同步」与「真的没人上榜」。
     *
     * 🔴 **失败语义（2026-10-22 修订，T11-c）**：返回 `null` 只表示「RPC 成功但没有行」；
     *   **网络/HTTP/协议失败一律抛 [CloudException]**，与 [fetchLadderRanking] 一致。
     *   理由：原设计「任何失败返回 null、绝不抛」会让「云服务连不上」与「服务端没有这个赛季」
     *   完全不可区分 ⇒ 故障再次伪装成空态（T2 的老毛病）。
     *   ⚠️ 调用方**必须**各自 try/catch：兜底路径失败要落到「失败 + 重试」，不许再退化成空态。
     */
    suspend fun fetchLadderSeasonStatus(seasonKey: String?): LadderSeasonStatus?
}
