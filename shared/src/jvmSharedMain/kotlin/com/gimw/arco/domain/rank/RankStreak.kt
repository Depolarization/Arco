package com.gimw.arco.domain.rank

import com.gimw.arco.domain.stats.MatchResults

/**
 * 最长连胜（数据文档 §6.4）：逐局按 playAt 升序，仅 "WIN" 延续胜段；
 * LOSE / UNFINISHED / FINISHED / null / UNKNOWN 等任何非 WIN 结果均中断；空列表 → 0。
 *
 * 注意：这是「记录内」最长连胜（官方留存约 30 天 + 本地累积），
 * 措辞红线（§6.4 / §11）：不得用暗示官方全量数据的说法，一律说「记录内最高」。
 */
fun longestWinStreak(matches: List<MatchInput>): Int {
    var current = 0
    var best = 0
    for (m in matches.sortedBy { it.playAtSec }) {
        if (m.result == MatchResults.WIN) {
            current++
            if (current > best) best = current
        } else {
            current = 0
        }
    }
    return best
}
