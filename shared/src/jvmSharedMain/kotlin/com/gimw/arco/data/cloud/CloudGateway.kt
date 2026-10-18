package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity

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
 * 🔴 [nickname]/[avatarType]/[avatarThumbKey] 来自云端 `arco_profiles`（v3 起 LEFT JOIN 回榜单）。
 *    **可能为空**：该玩家还没在自己的客户端上过报过一次资料（或从未打开过新版本）。
 *    展示层必须能优雅退化 —— 不得编造昵称、不得自造色块头像（规格 §8.4.1）。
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

interface CloudGateway {
    suspend fun uploadNew(
        matches: List<MatchEntity>,
        levelStat: LevelStatEntity?,
        profile: ProfileEntity?,
        seasons: List<SeasonEntity> = emptyList(),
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
     * 上报**自己的**公开资料（昵称 + 千星头像），供天梯榜展示（v3，2026-10-18 新需求：
     * 「天梯显示的都是 UID，没什么信息量」）。
     *
     * 🔴 **只能报自己**：服务端 `arco_submit_profile` 用 claims.sub 反查 `arco_accounts` 校验归属，
     *    报别人的 gameUid 会 42501。所以别人的昵称/头像只能靠**他们各自的客户端**上报，
     *    本地侧只做「已有资料的就地补显」，不试图替他人写云。
     *
     * **失败语义**：与 [submitLadderScore] 一致——返回 `false` 而不抛；调用方 best-effort，不得阻塞同步。
     *
     * 接口给**默认空实现**（返回 false）：仅为不打破既有测试替身（FakeGateway）——
     * 生产实现 [CloudBaseGateway] 覆盖它。
     */
    suspend fun submitProfile(
        gameUid: String,
        nickname: String,
        avatarType: Int?,
        avatarThumbKey: String?,
    ): Boolean = false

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
     * **失败语义**：任何失败都返回 **emptyList**（UI 呈现空榜/失败态由上层判），不抛。
     */
    suspend fun fetchLadderRanking(
        seasonKey: String,
        limit: Int = 100,
        beforeScore: Long? = null,
        beforeUid: String? = null,
        includeUid: String? = null,
    ): List<LadderRow>
}
