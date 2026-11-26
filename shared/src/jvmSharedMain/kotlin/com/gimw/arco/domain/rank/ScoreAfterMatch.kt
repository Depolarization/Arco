package com.gimw.arco.domain.rank

import com.gimw.arco.domain.rank.RankTables.FIRST_TRACKED_SEASON_START_SCORE

/**
 * 逐局分数游标（F8 逐局记录「分数」列数据源）：按 playAt 升序逐局累加，返回每局「结算后」的分数。
 * key = playAt（epoch 秒），value = 该局结算后的 Arco 推算分。
 *
 * 🔴 **自研（非官方）**：分数是 Arco 自己的推算口径（同 [simulate]），**不得对外表述为官方数据**；
 *    段位页已在展示同一派生分，本页只是把「每季一个 endScore」摊成「每局一个 score」。
 *
 * 🔴 **精度边界（随 [simulate] 传播，数据文档 §4.7）**：服务端逐局窗口 ≈ 30 天，出窗记录永久消失 ⇒
 *    任何赛季的 delta 都可能是「偏小的下界」；上季 delta 不完整 ⇒ 上季末分偏低 ⇒ 本季继承的初值偏低 ⇒
 *    **每个逐局分都继承同一有误差的初值**。只有单季内的 delta 序列是干净的。
 *
 * 规则与 [simulate] **同源**（复用 [matchDelta] 唯一规则源 + 新手保护 + [inherit] 继承，不复制实现）：
 * - 赛季按 [SeasonInput.windowStartSec] 升序（null 排最前）；首季 startScore = [FIRST_TRACKED_SEASON_START_SCORE]（初程 0 星 = 0 分）；
 *   后续季 startScore = [inheritedStartScore]([locate](上季末分))；
 * - 每局若落在某赛季 [SeasonInput.windowStartSec]..[SeasonInput.windowEndSec] **闭区间**
 *   → score += [matchDelta](result, score)，记 playAt -> score；
 *   🔴 窗口 = **whole（准备期起 + 展示期止）**，不是游玩期 —— 赛季无缝衔接，
 *      游玩期之外的准备期/展示期对局属于该赛季（见 [SeasonInput]）；
 * - 🔴 **零对局赛季仍推进继承链**（与 [simulate] 同一裁决，2026-11-04）：首个有对局赛季之后，
 *   空季按继承表降一档并成为下一季的继承基准（否则本页的逐局分与段位页的赛季分会分叉）；
 *   首个有对局赛季之前不参与（0 场账号不产出任何分）；
 * - 🔴 **边界局不出列（不猜值）**：窗口缺、或该局不属任何赛季 → 不进 map（调用方显示 `/`）。
 *
 * 同一 playAt 若命中多局（同一账号 playAt 唯一，理论上不会）以最后写入为准。
 */
fun scoreAfterEachMatch(
    seasons: List<SeasonInput>,
    matches: List<MatchInput>,
): Map<Long, Long> {
    val orderedSeasons = seasons.sortedWith(compareBy(nullsFirst()) { it.windowStartSec })
    val orderedMatches = matches.sortedBy { it.playAtSec }

    val scores = LinkedHashMap<Long, Long>()
    var previousEndScore: Long? = null
    // 🔴 2026-11-04：与 simulate 同款 started 守卫。
    //    首个有对局赛季之前不参与；之后空季也推进继承链（只是不产局、不写 map）。
    var started = false
    for (season in orderedSeasons) {
        val start = season.windowStartSec
        val end = season.windowEndSec
        if (start == null || end == null) continue

        val seasonMatches = orderedMatches.filter { it.playAtSec in start..end }
        if (!started && seasonMatches.isEmpty()) continue

        val startScore = if (previousEndScore == null) {
            FIRST_TRACKED_SEASON_START_SCORE.toLong()
        } else {
            inheritedStartScore(locate(previousEndScore))
        }
        var score = startScore
        for (m in seasonMatches) {
            score += matchDelta(m.result, score)
            scores[m.playAtSec] = score
        }
        previousEndScore = score
        started = true
    }
    return scores
}
