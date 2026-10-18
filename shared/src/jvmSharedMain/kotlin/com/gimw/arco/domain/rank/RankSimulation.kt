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

/**
 * 赛季入参。
 *
 * 🔴 **对局归属赛季必须按 [wholeStartSec]..[wholeEndSec] 判定，不能用游玩期**
 * （2026-10-18 用户裁决 + `arco_seasons` 全字段实证）：
 *
 * ```
 * 7.0 准备期  08-11 22:00 → 08-13 01:59
 * 7.0 游玩期  08-13 02:00 → 09-21 19:59   ← 旧实现只用这一段
 * 7.0 展示期  09-21 20:00 → 09-22 23:00   ← 漏
 * 7.1 准备期  09-22 23:00 → 09-24 01:59   ← 漏
 * 7.1 游玩期  09-24 02:00 → 11-02 19:59
 * ```
 * **赛季无缝衔接：`7.0.wholeEnd == 7.1.wholeStart == 1790118000`，gap = 0 秒。**
 * 若按游玩期取数，游玩期之外的准备期/展示期对局会掉进「无主区间」被整批丢弃
 * （线上实测 456 局里丢了 60 局，涉及 7 人，其中 `183375975` 因此被误判成「7.0 没玩」）。
 *
 * [playStartSec]/[playEndSec] 保留：它们仍是「赛季游玩期」的展示口径（§7.2 预设），
 * 只是**不参与对局归属判定**。
 */
data class SeasonInput(
    val seasonKey: String,
    val playStartSec: Long?,
    val playEndSec: Long?,
    val wholeStartSec: Long? = null,
    val wholeEndSec: Long? = null,
) {
    /** 对局归属窗口起点：优先 whole，退化到 play（老数据未抓全时段时仍可用）。 */
    val windowStartSec: Long? get() = wholeStartSec ?: playStartSec

    /** 对局归属窗口终点：优先 whole，退化到 play。 */
    val windowEndSec: Long? get() = wholeEndSec ?: playEndSec
}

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
 * 1. 赛季按 [SeasonInput.windowStartSec] 升序（null 排最前）；
 * 2. 「参与赛季」= 窗口两端齐全且该赛季内**至少有一局**
 *    （`windowStartSec <= playAt <= windowEndSec` 闭区间）；
 *    🔴 窗口 = **whole（准备期起 + 展示期止）**，不是游玩期，见 [SeasonInput]；
 *    🔴 **零对局赛季既不产出行、也不推进继承链**（理由见下）；
 * 3. 第一个参与赛季 startScore = [FIRST_TRACKED_SEASON_START_SCORE]（**初程 0 星 = 0 分**，见其 KDoc）；
 *    后续参与赛季 startScore = inheritedStartScore(locate(上一个参与赛季 endScore))；
 * 4. 每赛季按 playAt 升序**逐局模拟**：score += matchDelta(result, score)（禁止计数求和）；
 * 5. endScore = startScore + delta；结果顺序与赛季排序一致，**只含有对局的赛季**。
 *
 * 🔴 **零对局赛季必须整季跳过（2026-10-18 裁决，不可回退）**：
 *    旧实现「每季无条件产出一行」会引起两处系统性错误：
 *    ① **起点被污染**：赛季 0 局仍产出一行 endScore，该分被下一季继承，凭空抬高或压低本季起点；
 *    ② **虚构出榜记录**：那一行会被 [reportLadderScores] 当作真分数上报，
 *       天梯上出现「一场没打却有分」的条目；新赛季刚开启时全体老用户都会中招。
 *    与第一条裁决合起来的完整语义 = **没玩就是没玩**：
 *    上赛季零对局 ⇒ 不参与继承，本季从初程 0 星起步；上赛季打过 ⇒ 用残缺数据如实折算。
 *    ⚠️ 赛季切换一致性依赖本规则：新赛季第一局打完之前，旧赛季分数保持不变；
 *       第一局打完后自动按继承规则开新行，无需任何手工干预。
 */
fun simulate(
    seasons: List<SeasonInput>,
    matches: List<MatchInput>,
): List<SeasonRankResult> {
    val orderedSeasons = seasons.sortedWith(compareBy(nullsFirst()) { it.windowStartSec })
    val orderedMatches = matches.sortedBy { it.playAtSec }

    val results = ArrayList<SeasonRankResult>(orderedSeasons.size)
    var previousEndScore: Long? = null
    for (season in orderedSeasons) {
        val start = season.windowStartSec
        val end = season.windowEndSec
        if (start == null || end == null) continue

        // 先收齐本季对局；一局都没有 ⇒ 整季跳过（不产出、不推进继承链）。
        val seasonMatches = orderedMatches.filter { it.playAtSec in start..end }
        if (seasonMatches.isEmpty()) continue

        val startScore = if (previousEndScore == null) {
            FIRST_TRACKED_SEASON_START_SCORE.toLong()
        } else {
            inheritedStartScore(locate(previousEndScore))
        }
        var score = startScore
        for (m in seasonMatches) {
            score += matchDelta(m.result, score)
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
