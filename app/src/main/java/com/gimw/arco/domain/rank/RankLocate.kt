package com.gimw.arco.domain.rank

import com.gimw.arco.domain.rank.RankTables.TIER_BASE
import com.gimw.arco.domain.rank.RankTables.TIER_MAX_STAR

/**
 * 分数 → 段位+星（数据文档 §3.2 唯一换算表，已与官方接口交叉验证）。
 *
 * 规则（逐字）：
 * - score < 0 → 钳到 0；
 * - tier = 最后一个满足 TIER_BASE[i] <= score 的 i；
 * - star = (score - TIER_BASE[tier]) / 100 整除（向下取整），再 coerceAtMost(TIER_MAX_STAR[tier])。
 *
 * 🔴 全工程所有分数→段位展示只许走这一个函数。
 * 例：7360 → (7360-3000)/100 = 43 → 传奇 43 星（官方对照关卡实测值）。
 */
fun locate(score: Long): Rank {
    val s = if (score < 0L) 0L else score
    var tier = 0
    for (i in TIER_BASE.indices) {
        if (TIER_BASE[i] <= s) tier = i else break
    }
    val rawStar = ((s - TIER_BASE[tier]) / 100L).toInt()
    return Rank(tier, rawStar.coerceAtMost(TIER_MAX_STAR[tier]))
}

/**
 * 段位+星的分数区间下界（§3.3 约定）：继承表给的是区间，落分时取下界。
 * 如「中坚 3 星」→ 800 + 3*100 = 1100。
 */
fun scoreOfRankLowerBound(tier: Int, star: Int): Long =
    TIER_BASE[tier] + star * 100L
