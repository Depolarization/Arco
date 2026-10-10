package com.gimw.arco.domain.rank

import com.gimw.arco.domain.rank.RankTables.FIRST_TRACKED_SEASON_START_SCORE
import com.gimw.arco.domain.stats.MatchResults

/**
 * 逐局计分与赛季模拟（数据文档 §4 / §6.1），零 Android 依赖纯 Kotlin。
 *
 * 🔴 精度边界（§4.7，必须随代码传播）：
 * - 服务端逐局窗口 ≈ 30 天，出窗永久消失 ⇒ 任何赛季的 delta 都可能是「偏小的下界」；
 * - 上赛季 delta 必然不完整 ⇒ 上赛季末分偏低 ⇒ 本赛季初分偏低 ⇒
 *   **本赛季的绝对分继承了一个有误差的初值**；只有本赛季的 delta 是干净的。
 *
 * 🔴 §6.1 两条实现约束：
 * 1. 分数必须按时间顺序「逐局模拟」，禁止计数求和——「新手保护」依赖当前分数；
 * 2. 新手保护仅覆盖 LOSE；**UNFINISHED 不豁免**（创作者原文只写「对局失败」不扣分）。
 */

private const val DELTA_WIN = 80L
private const val DELTA_LOSE = -20L
private const val DELTA_UNFINISHED = -80L

/** 新手保护分数线：当前分 < 800 时 LOSE 不扣分（§6.1）。 */
private const val NEWBIE_PROTECT_SCORE = 800L

/** 逐局记录入参（语义对应本地 matches 表一行）。 */
data class MatchInput(val playAtSec: Long, val result: String?)

/** 赛季入参：赛季 key + 游玩期两端（epoch 秒）；null = 边界缺失赛季。 */
data class SeasonInput(val seasonKey: String, val playStartSec: Long?, val playEndSec: Long?)

/** 单赛季段位计算结果。 */
data class SeasonRankResult(
    val seasonKey: String,
    val startScore: Long,
    val delta: Long,
    val endScore: Long,
)

/**
 * 单局分值（§4.2 / §6.1 已裁决）：
 * - WIN → +80；
 * - LOSE → if (currentScore < 800) 0 else -20（新手保护，仅 LOSE）；
 * - UNFINISHED → -80（🔴 新手保护不豁免 UNFINISHED，§6.1 约束2）；
 * - FINISHED / null / UNKNOWN / 其他未知值 → 0（未知一律按 FINISHED）。
 */
fun matchDelta(result: String?, currentScore: Long): Long = when (result) {
    MatchResults.WIN -> DELTA_WIN
    MatchResults.LOSE -> if (currentScore < NEWBIE_PROTECT_SCORE) 0L else DELTA_LOSE
    MatchResults.UNFINISHED -> DELTA_UNFINISHED
    else -> 0L
}

/**
 * 分赛季逐局模拟（§4.3 / §4.4）：
 * 1. 赛季按 playStartSec 升序（null 排最前；null 边界赛季 delta=0，仍出现在结果里）；
 * 2. 最早赛季 startScore = [FIRST_TRACKED_SEASON_START_SCORE]（1100，§6.2）；
 *    后续赛季 startScore = inheritedStartScore(locate(上赛季 endScore))；
 * 3. 每赛季仅计入两端点齐全且 playStart <= playAt <= playEnd（闭区间）的局，
 *    按 playAt 升序**逐局模拟**：score += matchDelta(result, score)（禁止计数求和）；
 * 4. endScore = startScore + delta；结果顺序与赛季排序一致。
 */
fun simulate(
    seasons: List<SeasonInput>,
    matches: List<MatchInput>,
): List<SeasonRankResult> {
    val orderedSeasons = seasons.sortedWith(compareBy(nullsFirst()) { it.playStartSec })
    val orderedMatches = matches.sortedBy { it.playAtSec }

    val results = ArrayList<SeasonRankResult>(orderedSeasons.size)
    var previousEndScore: Long? = null
    for (season in orderedSeasons) {
        val startScore = if (previousEndScore == null) {
            FIRST_TRACKED_SEASON_START_SCORE.toLong()
        } else {
            inheritedStartScore(locate(previousEndScore))
        }
        var score = startScore
        val start = season.playStartSec
        val end = season.playEndSec
        if (start != null && end != null) {
            for (m in orderedMatches) {
                if (m.playAtSec in start..end) {
                    score += matchDelta(m.result, score)
                }
            }
        }
        results.add(
            SeasonRankResult(
                seasonKey = season.seasonKey,
                startScore = startScore,
                delta = score - startScore,
                endScore = score,
            )
        )
        previousEndScore = score
    }
    return results
}
