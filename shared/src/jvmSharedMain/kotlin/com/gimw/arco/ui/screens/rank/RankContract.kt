// 段位页纯展示契约（UI 设计 §3/§4）：把 tier_scores / seasons / matches / level_stats 组装成 UI 状态。
// 🔴 分数→段位一律走 domain/rank 的 [locate]，本文件不写任何分数→段位分支。
// 🔴 措辞红线（§11）：最高类指标一律说「记录内最高」，不得用暗示官方全量历史的措辞；拿不到的字段一律 null，由 UI 落「—」或省略片段。
package com.gimw.arco.ui.screens.rank

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.local.entity.TierScoreEntity
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.rank.MatchInput
import com.gimw.arco.domain.rank.Rank
import com.gimw.arco.domain.rank.RankTables
import com.gimw.arco.domain.rank.locate
import com.gimw.arco.domain.rank.longestWinStreak
import com.gimw.arco.domain.rank.scoreOfRankLowerBound
import com.gimw.arco.domain.stats.MatchResults

/** 传奇档下标（[RankTables] 七档的最后一档）。 */
const val LEGEND_TIER: Int = 6

/** 传奇 999 星的下界分 = 3000 + 999×100（§3.2），到这一步不再算「距下一星」。 */
const val LEGEND_CAP_SCORE: Long = 102_900L

/** 英雄区：当前赛季段位身份 + 赛季元信息；null 字段由 UI 落「—」或整段省略。 */
data class RankHero(
    val rank: Rank?,
    val score: Long?,
    val seasonName: String?,
    val versionLabel: String?,
    val seasonLeftSeconds: Long?,
)

/** 距下一星（§3.2）：[atCap] = 传奇满档，整块换成上限文案。 */
data class RankNextStar(
    val atCap: Boolean,
    val tier: Int,
    val target: Rank?,
    val remainingScore: Long?,
    val fraction: Float,
)

/** 历届赛季一行（设计 §3.4）：纯展示，不可点、不可展开。 */
data class RankHistoryEntry(
    val seasonKey: String,
    val seasonName: String?,
    val versionLabel: String?,
    val rank: Rank,
    val endScore: Long,
)

data class RankUiState(
    val ready: Boolean = false,
    val hasRecord: Boolean = false,
    val hero: RankHero? = null,
    val nextStar: RankNextStar? = null,
    val bestRank: Rank? = null,
    val longestWinStreak: Int? = null,
    val seasonDelta: Long? = null,
    val history: List<RankHistoryEntry> = emptyList(),
)

/**
 * 赛季排序键：**赛季完整阶段起点优先**，缺失退到游玩期起点（边界缺失赛季仍可比，退到 null）。
 *
 * 🔴 2026-10-18 用户裁决（规格 §2.3.1）：从逻辑到 UI 的赛季时间区间一律用「赛季完整阶段」。
 *    赛季首尾相接（`7.0.wholeEnd == 7.1.wholeStart`），whole 起点才是赛季真正的排序基准。
 */
private fun seasonTimeKey(season: SeasonEntity?): Long? =
    season?.wholeStart ?: season?.playStart

/**
 * 当前赛季判定：`wholeStart <= now <= wholeEnd` 者（**赛季完整阶段**，含准备期/展示期）；
 * 都不满足则取 [seasonTimeKey] 最大者（null 视作最小）。无赛季 → null。
 *
 * 🔴 2026-10-18 改为 whole 口径（规格 §2.3.1）。旧实现只看 `playStart..playEnd`，会在
 *    「本季展示期 + 下季准备期」这段空档里判错：例如 7.0 展示期（09-21 20:00 ~ 09-22 23:00）
 *    内没有赛季的 play 窗口覆盖今天 ⇒ 退化到「playStart 最大者」= 7.1，
 *    但此时 7.0 尚未结束（`7.0.whole_end` = 09-22 23:00），当前赛季应是 **7.0**。
 *    whole 口径下这段区间天然归 7.0，无空档、无错位。
 */
fun currentSeasonOf(seasons: List<SeasonEntity>, nowSec: Long): SeasonEntity? {
    if (seasons.isEmpty()) return null
    val active = seasons.filter { season ->
        val start = season.wholeStart ?: season.playStart
        val end = season.wholeEnd ?: season.playEnd
        start != null && end != null && nowSec in start..end
    }
    if (active.isNotEmpty()) {
        return active.maxByOrNull { seasonTimeKey(it) ?: Long.MIN_VALUE }
    }
    // 边界缺失的赛季排序键为 null，视作最小（注释口径）；显式给非空 Comparable 供 maxByOrNull 使用。
    return seasons.maxByOrNull { seasonTimeKey(it) ?: Long.MIN_VALUE }
}

/** 距下一星（§3.2）：进度 = (当前分 − 当前星下界分) / 100；目标 = 下界 +100 分换算出的段位星。 */
fun nextStarOf(rank: Rank, score: Long): RankNextStar {
    val capped = rank.tier == LEGEND_TIER &&
        (rank.star >= RankTables.TIER_MAX_STAR[LEGEND_TIER] || score >= LEGEND_CAP_SCORE)
    if (capped) {
        return RankNextStar(atCap = true, tier = rank.tier, target = null, remainingScore = null, fraction = 1f)
    }
    val lower = scoreOfRankLowerBound(rank.tier, rank.star)
    val targetScore = lower + 100L
    return RankNextStar(
        atCap = false,
        tier = rank.tier,
        target = locate(targetScore),
        remainingScore = (targetScore - score).coerceAtLeast(0L),
        fraction = ((score - lower).coerceAtLeast(0L) / 100f).coerceIn(0f, 1f),
    )
}

/**
 * 段位页状态组装（§3/§4）。
 *
 * @param window 「最长连胜」小卡的口径窗口：与首页总览同一 [window]（同一生效窗口），
 *   使两处数字由构造一致（设计 §3.3 卡 2「与我的页同口径」）。段位/历届等其它区块不受窗口影响。
 * @param ignoreFinished 「忽略完成对局」开关：开启时 FINISHED 局不进最长连胜口径（与首页同一处理）。
 */
fun buildRankUiState(
    tierScores: List<TierScoreEntity>,
    seasons: List<SeasonEntity>,
    matches: List<MatchEntity>,
    seasonLeftSeconds: Long?,
    window: TimeWindow,
    ignoreFinished: Boolean,
    nowSec: Long = System.currentTimeMillis() / 1000L,
): RankUiState {
    if (tierScores.isEmpty() && matches.isEmpty()) {
        return RankUiState(ready = true, hasRecord = false)
    }

    val seasonByKey = seasons.associateBy { it.seasonKey }
    val current = currentSeasonOf(seasons, nowSec)
    val currentRow = current?.let { c -> tierScores.firstOrNull { it.seasonKey == c.seasonKey } }
    val heroScore = currentRow?.endScore
    val heroRank = heroScore?.let { locate(it) }

    // 🔴 2026-12-13（赛季数据源，用户裁决）：倒计时的**主源是 `SeasonEntity.playEnd`**，
    //    `level/full/info.season_status_left_time`（以 [seasonLeftSeconds] 传入）只作 fallback。
    //
    //    为什么不能直接用官方字段：
    //      · 它是**全局当前赛季剩余秒数**，不是「该关卡的赛季」（猛弓官方 `rank_type=INVALID`，本就没有关卡赛季）；
    //      · 对新关卡还没玩过的账号它会返回 `UNSPECIFIED / 0` ⇒ 会把 0 渲染成「距赛季结束 0 小时」；
    //      · 旧实现把它当唯一来源，于是「没数据」和「赛季刚到点」在 UI 上不可区分。
    //
    //    规则（顺序即优先级）：
    //      ① playEnd 在未来 ⇒ 用 playEnd - nowSec；
    //      ② playEnd 已过（展示期）/ 等于 now ⇒ **null**，整段省略，**不得**回退到官方字段；
    //      ③ 只有 `SeasonEntity` 没抓到 / playEnd 为空（[current] 为 null 或 playEnd 为 null）时，
    //         才用官方字段，且必须 `> 0`（0/负数=该接口对该账号没值，不是「0 秒」）。
    // 🔴 不用 `wholeEnd`：它跨过展示期，用它算会显示「距赛季结束 N 小时」，与
    //    `docs/T11-段位系统-UI设计.md` §3.1「展示期省略该片段」直接冲突。
    val fromSeason = current?.playEnd?.let { it - nowSec }
    val seasonLeft = when {
        fromSeason != null && fromSeason > 0 -> fromSeason
        current?.playEnd != null -> null
        else -> seasonLeftSeconds?.takeIf { it > 0 }
    }

    // 与首页总览同口径（§3.3 卡 2）：先取窗口内的局，再按「忽略完成对局」开关滤掉 FINISHED，
    // 最后取最长连胜；窗口内无胜负局 → null（UI 落「—」，与首页一致）。
    val streakMatches = matches
        .filter { window.contains(it.playAt) }
        .filter { !ignoreFinished || it.result != MatchResults.FINISHED }
        .map { MatchInput(it.playAt, it.result) }
    val decidedInWindow = streakMatches.count {
        it.result == MatchResults.WIN || it.result == MatchResults.LOSE
    }

    return RankUiState(
        ready = true,
        hasRecord = true,
        hero = RankHero(
            rank = heroRank,
            score = heroScore,
            seasonName = current?.name,
            versionLabel = current?.versionLabel,
            seasonLeftSeconds = seasonLeft,
        ),
        nextStar = if (heroRank != null && heroScore != null) nextStarOf(heroRank, heroScore) else null,
        bestRank = tierScores.maxOfOrNull { it.endScore }?.let { locate(it) },
        longestWinStreak = if (decidedInWindow == 0) null else longestWinStreak(streakMatches),
        seasonDelta = currentRow?.delta,
        history = tierScores
            .sortedByDescending { row -> seasonTimeKey(seasonByKey[row.seasonKey]) ?: row.computedAtMs / 1000L }
            .map { row ->
                val season = seasonByKey[row.seasonKey]
                RankHistoryEntry(
                    seasonKey = row.seasonKey,
                    seasonName = season?.name,
                    versionLabel = season?.versionLabel,
                    rank = locate(row.endScore),
                    endScore = row.endScore,
                )
            },
    )
}
