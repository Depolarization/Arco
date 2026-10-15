// 首页「游玩」的展示契约（规格 §8.3）：UI 状态 + 纯计算件（趋势分桶 / 按天分组 / 数字格式化 / rawKv 美化）。
// 🔴 全部纯函数、不碰 Room / 网络 / Context：数字一律来自 summarize 或实体本身（§6.1 可追溯），
//    本文件不产生任何 §6.2 禁止指标。中文文案一律不在此（走 strings.xml，由 HomeScreen 传参）。
package com.gimw.arco.ui.screens.home

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.rank.Rank
import com.gimw.arco.domain.rank.locate
import com.gimw.arco.domain.stats.Match
import com.gimw.arco.domain.stats.MatchStatsSummary
import com.gimw.arco.domain.stats.summarize
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** 「—」：指标不可得（分母 0 / 无胜负局 / 最新一局非胜负局），§8.3.1 禁止用 0 或更早连段充数。 */
const val EM_DASH = "—"

/** 实体 → 分析层入参（§4.3 语义已在上游落库时定稿，这里只是换壳）。 */
fun MatchEntity.toDomainMatch(): Match = Match(playAt, kill, death, assist, result)

/** 分区 B 的一桶：桶标签 + 该桶的（场次 N, 胜率, KDA, 胜数, 负数）。胜/负数供 Wilson 区间（T9 §4.2）。 */
data class TrendBucket(
    val label: String,
    val matchCount: Int,
    val winRate: Double?,
    val kda: Double?,
    val winCount: Int,
    val loseCount: Int,
)

/** §8.0.4 自适应粒度：窗口 ≤60 天按天、≤365 按周、>365 按月。 */
enum class TrendGranularity { DAY, WEEK, MONTH }

fun granularityFor(windowDays: Int): TrendGranularity = when {
    windowDays <= 60 -> TrendGranularity.DAY
    windowDays <= 365 -> TrendGranularity.WEEK
    else -> TrendGranularity.MONTH
}

private val labelDay = DateTimeFormatter.ofPattern("MM-dd", Locale.US)
// 月桶标签用两位年（yy-MM）：跨年窗口（如「全部」）下比 yyyy-MM 窄 2 字符，
// 配合 ArcoCharts 的「按实测标签宽定标签数」才不会相叠（2026-10-15 用户裁决）。
private val labelMonth = DateTimeFormatter.ofPattern("yy-MM", Locale.US)
private val labelClock = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

fun formatClock(epochSecond: Long): String =
    Instant.ofEpochSecond(epochSecond).atZone(ArcoConstants.ZONE).format(labelClock)

/**
 * 分区 B 分桶（§8.0.4）：逐桶调 summarize，桶窗口左边界不外溢（周/月桶首日早于窗口首日时按窗口首日裁剪）。
 * 桶区间上界取 min(窗口末, 今天)：未来日期不铺空桶。
 * 桶端点按 boundaryHour 游戏天取 epoch（§7）；周/月锚点仍是日历周（周一）/日历月（1 日），换日分界不改锚点定义。
 */
fun buildTrendBuckets(
    matches: List<Match>,
    window: TimeWindow,
    today: LocalDate,
    boundaryHour: Int,
): List<TrendBucket> {
    val spanEnd = minOf(window.to, today)
    if (window.from > spanEnd) return emptyList()
    val out = ArrayList<TrendBucket>()
    when (granularityFor(window.days)) {
        TrendGranularity.DAY -> {
            var cursor = window.from
            while (cursor <= spanEnd) {
                addBucket(out, matches, window, cursor, cursor, cursor.format(labelDay), boundaryHour)
                cursor = cursor.plusDays(1)
            }
        }

        TrendGranularity.WEEK -> {
            var cursor = window.from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            while (cursor <= spanEnd) {
                addBucket(out, matches, window, cursor, cursor.plusDays(6), cursor.format(labelDay), boundaryHour)
                cursor = cursor.plusDays(7)
            }
        }

        TrendGranularity.MONTH -> {
            var cursor = window.from.withDayOfMonth(1)
            while (cursor <= spanEnd) {
                val end = cursor.with(TemporalAdjusters.lastDayOfMonth())
                addBucket(out, matches, window, cursor, end, cursor.format(labelMonth), boundaryHour)
                cursor = cursor.plusMonths(1)
            }
        }
    }
    return out
}

private fun addBucket(
    out: MutableList<TrendBucket>,
    matches: List<Match>,
    window: TimeWindow,
    bucketStart: LocalDate,
    bucketEnd: LocalDate,
    label: String,
    boundaryHour: Int,
) {
    val sub = TimeWindow(maxOf(bucketStart, window.from), bucketEnd, boundaryHour)
    val summary = summarize(matches.filter { sub.contains(it.playAt) }, sub)
    out += TrendBucket(label, summary.matchCount, summary.winRate, summary.kda, summary.win, summary.lose)
}

// ── 显示格式化（§8.0.3：等宽由 TextStyle.tabularNumbers 负责，这里只管口径与小数位） ──

/** 胜率：百分号 + 1 位小数；null（胜+负=0）→ 「—」。 */
fun formatWinRate(rate: Double?): String =
    rate?.let { String.format(Locale.US, "%.1f%%", it * 100) } ?: EM_DASH

/** 带符号净胜/连胜：正数补 +，0 就是 0（§6.1 净胜场负数带 - 号）。 */
fun formatSigned(value: Int?): String = when (value) {
    null -> EM_DASH
    0 -> "0"
    else -> if (value > 0) "+$value" else value.toString()
}

/** 1 位小数（场均 K/D/A 单值）。 */
fun formatOneDecimal(value: Double?): String =
    value?.let { String.format(Locale.US, "%.1f", it) } ?: EM_DASH

/** 2 位小数（KDA）。 */
fun formatTwoDecimal(value: Double?): String =
    value?.let { String.format(Locale.US, "%.2f", it) } ?: EM_DASH

/** 场均 K/D/A 一行："7.0/6.4/5.9"；n=0（三项都不可得）→ 「—」。 */
fun formatAvgKda(kill: Double?, death: Double?, assist: Double?): String =
    if (kill == null && death == null && assist == null) {
        EM_DASH
    } else {
        "${formatOneDecimal(kill)}/${formatOneDecimal(death)}/${formatOneDecimal(assist)}"
    }

/** 四态图例的百分比（分母 = N，0% 照样出）。 */
fun formatShare(summary: MatchStatsSummary, count: Int): String {
    val share = summary.share(count) ?: return "0%"
    return String.format(Locale.US, "%.0f%%", share * 100)
}

// ── 个人信息卡（官方权威量：累计时长 / 官方总局数） ────────────────

private const val SECONDS_PER_HOUR = 3600L
private const val SECONDS_PER_MINUTE = 60L

/** 累计时长的展示拆分：≥1h 走整小时、不足 1h 走整分钟（一律向下取整）；null ⇒ UI 落「—」。 */
data class PlayTimeParts(val amount: Long, val inHours: Boolean)

fun playTimePartsOf(seconds: Long?): PlayTimeParts? = seconds?.let {
    val safe = it.coerceAtLeast(0L)
    if (safe >= SECONDS_PER_HOUR) PlayTimeParts(safe / SECONDS_PER_HOUR, inHours = true)
    else PlayTimeParts(safe / SECONDS_PER_MINUTE, inHours = false)
}

/**
 * 顶部卡片的数据：昵称/头像读本地 profiles、时长与总局数读本地最新一行 level_stats（都是同步链现拉的官方量，
 * 展示层绝不另打网络）；[tierScore] = 当前赛季派生分，段位一律由 [locate] 换算，本层不写分数分支。
 */
data class HomeProfileCard(
    val gameUid: String,
    val nickname: String?,
    val avatarType: Int?,
    val avatarThumbKey: String?,
    val totalPlaySeconds: Long?,
    val officialMatchCount: Long?,
    val tierScore: Long?,
) {
    val rank: Rank? get() = tierScore?.let { locate(it) }
}

fun buildProfileCard(
    gameUid: String,
    profile: ProfileEntity?,
    latestStat: LevelStatEntity?,
    tierScore: Long?,
): HomeProfileCard = HomeProfileCard(
    gameUid = gameUid,
    nickname = profile?.nickname?.takeIf { it.isNotEmpty() },
    avatarType = profile?.avatarType,
    avatarThumbKey = profile?.avatarThumbKey,
    totalPlaySeconds = latestStat?.totalPlaySeconds,
    officialMatchCount = latestStat?.officialPlayedCnt,
    tierScore = tierScore,
)

private val prettyJson = Json { prettyPrint = true }

/** 分区 D 展开的原始 kv：解析成功就 pretty-print，失败原样回显（透明性优先，不编造、不吞数据）。 */
fun prettyRawKv(raw: String): String = runCatching {
    prettyJson.encodeToString(JsonElement.serializer(), prettyJson.parseToJsonElement(raw))
}.getOrDefault(raw)

/** 首页 UI 状态（§8.3 状态表的输入）。 */
data class HomeUiState(
    val selection: WindowSelection,
    val window: TimeWindow,
    /** 首帧数据（窗口记录 + 最早记录）是否已到位；false 时除窗口条外什么都不画，避免把「还没查到」当成「没有」。 */
    val ready: Boolean,
    val summary: MatchStatsSummary?,
    /** 窗口内记录，playAt 降序（DAO 原序）。 */
    val records: List<MatchEntity>,
    val buckets: List<TrendBucket>,
    /** 全库（当前 uid + 关卡）是否有任意记录：区分「从未同步」与「窗口内无数据」两种空态。 */
    val hasAnyLocalRecord: Boolean,
    /** Asia/Shanghai 当前小时（活跃时段图高亮桶）。 */
    val currentHour: Int,
    /** 已捕获赛季（§7.2 赛季预设的数据源）；空 ⇒ 窗口选择表里不出现赛季区。 */
    val seasons: List<SeasonEntity> = emptyList(),
    /** 顶部个人信息卡；null = 首帧未到（此时 HomeScreen 画等高骨架占位，不画「—」，也不让窗口条顶成首项）。 */
    val profileCard: HomeProfileCard? = null,
) {
    /** 窗口内记录的原始结果串，时间升序（对局色块条从左到右）。 */
    val timelineResults: List<String?> get() = records.asReversed().map { it.result }
}
