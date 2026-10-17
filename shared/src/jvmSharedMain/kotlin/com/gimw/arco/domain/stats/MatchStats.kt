package com.gimw.arco.domain.stats

import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.time.gameDay
import java.time.Instant
import java.time.ZonedDateTime

/** 一局的结果分类四态；未识别的 result 一律归入 FINISHED（D9：「未知」态整体删除，与未完成同样不进胜率与场均分母，规格 §4.3 规则 4）。 */
enum class MatchOutcome { WIN, LOSE, FINISHED, UNFINISHED }

/** 把一局归入四态。 */
fun Match.outcome(): MatchOutcome = when (result) {
    MatchResults.WIN -> MatchOutcome.WIN
    MatchResults.LOSE -> MatchOutcome.LOSE
    MatchResults.FINISHED -> MatchOutcome.FINISHED
    MatchResults.UNFINISHED -> MatchOutcome.UNFINISHED
    else -> MatchOutcome.FINISHED
}

/** 分出胜负的局（= 规格 §6.1「有战绩的局」口径：胜 + 负；完成 / 未完成都不算）。 */
fun Match.isDecided(): Boolean = outcome() == MatchOutcome.WIN || outcome() == MatchOutcome.LOSE

private fun Match.shanghaiTime(): ZonedDateTime = Instant.ofEpochSecond(playAt).atZone(ArcoConstants.ZONE)

/**
 * 规格 §6.1 指标字典的一次性计算结果（纯函数产物，不做任何显示口径格式化）。
 * 可空指标为 null 时 UI 显示 `—`（§8.3.1：禁止显示 0、禁止沿用更早的连段）。
 * 🔴 本类不含 §6.2 任何禁止指标。
 */
data class MatchStatsSummary(
    val window: TimeWindow,
    /** 场次 N：窗口内四态全部计入。 */
    val matchCount: Int,
    val win: Int,
    val lose: Int,
    val finished: Int,
    val unfinished: Int,
    /** 胜率 = 胜 / (胜 + 负)；胜+负=0 → null。 */
    val winRate: Double?,
    /** 净胜场 = 胜 − 负。 */
    val netWins: Int,

    /** 有战绩局数 n = 胜 + 负（完成 / 未完成既不计 Σ 也不进分母）。 */
    val statsMatchCount: Int,
    val totalKill: Int,
    val totalDeath: Int,
    val totalAssist: Int,
    val avgKill: Double?,
    val avgDeath: Double?,
    val avgAssist: Double?,
    /** KDA = (ΣK + ΣA) / max(ΣD, 1)；n=0 → null。 */
    val kda: Double?,

    /** 最长连胜 / 最长连败；窗口内无胜负局 → null。 */
    val longestWinStreak: Int?,
    val longestLoseStreak: Int?,
    /** 当前连胜（正）/ 连败（负）；最新一局非胜负局 → null。 */
    val currentStreak: Int?,

    /** 单局最高击杀（并列取最早）。 */
    val maxSingleKill: Int?,
    val maxSingleKillPlayAt: Long?,
    /** 最少阵亡局（并列取最早；min 前缀与取值一致，避免与 maxSingleKill 混淆）。 */
    val minSingleDeath: Int?,
    val minSingleDeathPlayAt: Long?,
    /** 最高助攻局（并列取最早）。 */
    val maxSingleAssist: Int?,
    val maxSingleAssistPlayAt: Long?,
    /** 最佳 KDA 局 = max((K+A)/max(D,1))（并列取最早）。 */
    val bestMatchKda: Double?,
    val bestMatchKdaPlayAt: Long?,

    /** 活跃天数：窗口 boundaryHour 界定的游戏天里，有 ≥1 局的天数。 */
    val activeDays: Int,
    /** 日均场次 = N / 选定窗口天数（含 0 场的天）。 */
    val matchesPerDay: Double,
    /** 活跃时段：Asia/Shanghai 小时 0..23 分桶。 */
    val hourCounts: List<Int>,
    /** 周内分布：周一..周日。 */
    val weekdayCounts: List<Int>,
    /** 每局间隔：时间升序相邻 playAt 之差（秒）。🔴 只叫「间隔」，不是「时长」。 */
    val gapSeconds: List<Long>,
) {
    /** 四态占比（§6.1：分母 = N）。N=0 → null。 */
    fun share(count: Int): Double? = if (matchCount == 0) null else count.toDouble() / matchCount
}

/**
 * 规格 §6.1 全部窗口内指标：先按窗口 epoch 边界过滤，再按时间升序计算。
 * 空集不抛异常，所有可空指标返回 null。
 * 缺值局（胜负局里某个 K/D/A 为 null）按「有值汇总、分母仍为有战绩局数」处理：null 计 0 进 Σ，n 不变。
 */
fun summarize(matches: List<Match>, window: TimeWindow): MatchStatsSummary {
    val inWindow = matches.filter { window.contains(it.playAt) }.sortedBy { it.playAt }
    val localTimes = inWindow.map { it.shanghaiTime() }
    val outcomes = inWindow.map { it.outcome() }
    val win = outcomes.count { it == MatchOutcome.WIN }
    val lose = outcomes.count { it == MatchOutcome.LOSE }
    val finished = outcomes.count { it == MatchOutcome.FINISHED }
    val unfinished = outcomes.count { it == MatchOutcome.UNFINISHED }

    val decided = win + lose
    val withStats = inWindow.filter { it.isDecided() }
    val n = withStats.size
    val totalKill = withStats.sumOf { it.kill ?: 0 }
    val totalDeath = withStats.sumOf { it.death ?: 0 }
    val totalAssist = withStats.sumOf { it.assist ?: 0 }

    var winRun = 0
    var loseRun = 0
    var longestWin = 0
    var longestLose = 0
    for (outcome in outcomes) {
        when (outcome) {
            MatchOutcome.WIN -> {
                winRun++
                loseRun = 0
            }
            MatchOutcome.LOSE -> {
                loseRun++
                winRun = 0
            }
            else -> {
                winRun = 0
                loseRun = 0
            }
        }
        if (winRun > longestWin) longestWin = winRun
        if (loseRun > longestLose) longestLose = loseRun
    }
    val currentStreak = when (outcomes.lastOrNull()) {
        MatchOutcome.WIN -> winRun
        MatchOutcome.LOSE -> -loseRun
        else -> null
    }

    var maxKill: Int? = null
    var maxKillPlayAt: Long? = null
    var minDeath: Int? = null
    var minDeathPlayAt: Long? = null
    var maxAssist: Int? = null
    var maxAssistPlayAt: Long? = null
    var bestKda: Double? = null
    var bestKdaPlayAt: Long? = null
    for (match in withStats) {
        val k = match.kill
        val currentMax = maxKill
        if (k != null && (currentMax == null || k > currentMax)) {
            maxKill = k
            maxKillPlayAt = match.playAt
        }
        val d = match.death
        val currentMinDeath = minDeath
        if (d != null && (currentMinDeath == null || d < currentMinDeath)) {
            minDeath = d
            minDeathPlayAt = match.playAt
        }
        val a = match.assist
        val currentMaxAssist = maxAssist
        if (a != null && (currentMaxAssist == null || a > currentMaxAssist)) {
            maxAssist = a
            maxAssistPlayAt = match.playAt
        }
        val ratio = ((match.kill ?: 0) + (match.assist ?: 0)).toDouble() / maxOf(match.death ?: 0, 1)
        val currentBest = bestKda
        if (currentBest == null || ratio > currentBest) {
            bestKda = ratio
            bestKdaPlayAt = match.playAt
        }
    }

    return MatchStatsSummary(
        window = window,
        matchCount = inWindow.size,
        win = win,
        lose = lose,
        finished = finished,
        unfinished = unfinished,
        winRate = if (decided == 0) null else win.toDouble() / decided,
        netWins = win - lose,
        statsMatchCount = n,
        totalKill = totalKill,
        totalDeath = totalDeath,
        totalAssist = totalAssist,
        avgKill = if (n == 0) null else totalKill.toDouble() / n,
        avgDeath = if (n == 0) null else totalDeath.toDouble() / n,
        avgAssist = if (n == 0) null else totalAssist.toDouble() / n,
        kda = if (n == 0) null else (totalKill + totalAssist).toDouble() / maxOf(totalDeath, 1),
        longestWinStreak = if (decided == 0) null else longestWin,
        longestLoseStreak = if (decided == 0) null else longestLose,
        currentStreak = currentStreak,
        maxSingleKill = maxKill,
        maxSingleKillPlayAt = maxKillPlayAt,
        minSingleDeath = minDeath,
        minSingleDeathPlayAt = minDeathPlayAt,
        maxSingleAssist = maxAssist,
        maxSingleAssistPlayAt = maxAssistPlayAt,
        bestMatchKda = bestKda,
        bestMatchKdaPlayAt = bestKdaPlayAt,
        activeDays = localTimes.map { gameDay(it.toEpochSecond(), window.boundaryHour) }.distinct().size,
        matchesPerDay = inWindow.size.toDouble() / window.days,
        hourCounts = List(24) { h -> localTimes.count { it.hour == h } },
        weekdayCounts = List(7) { d -> localTimes.count { it.dayOfWeek.value - 1 == d } },  // 周一=0
        gapSeconds = inWindow.zipWithNext { a, b -> b.playAt - a.playAt },
    )
}
