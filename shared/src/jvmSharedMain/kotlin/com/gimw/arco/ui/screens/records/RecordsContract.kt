// 逐局记录页契约（T9 §6）：天列表 / 同秒跨 uid 分组 / 星期标签 / 钟点标签，全纯函数。
// 🔴 不碰 Android / Room / Context；昵称与头像由调用方经 profileOf 注入（本层只认回调，可单测）。
// 例外说明：weekdayLabel 的中文集中在本文件（派单 §6 指定），其余展示文案仍走 strings.xml。
package com.gimw.arco.ui.screens.records

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.stats.MatchResults
import com.gimw.arco.domain.time.dayBoundsEpoch
import com.gimw.arco.domain.time.gameDay
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** palette 一行：一个游戏天 + 该天自己（仅自己）的局数。 */
data class DayEntry(val day: LocalDate, val count: Int)

/** 同玩的别人：K/D/A 云端视图不暴露，故这里只有结果与资料引用。 */
data class PeerPlayer(
    val gameUid: String,
    val nickname: String?,
    val avatarType: Int?,
    val avatarThumbKey: String?,
    val result: String?,
)

/**
 * 一个 playAt 秒 = 一行：自己的那行 + 同秒的别人。
 * 🔴 [scoreAfter] = 该局「结算后」的 Arco 逐局推算分（自研非官方，见 domain/rank/ScoreAfterMatch.kt）；
 *    null = 不属任何赛季 / 数据不足 ⇒ 分数列显示 `/`。分组纯函数不算分（保持职责单一），
 *    由 ViewModel 经 scoreAfterEachMatch 算好后 copy(scoreAfter=…) 注入。
 */
data class GameGroup(
    val playAt: Long,
    val own: MatchEntity,
    val peers: List<PeerPlayer>,
    val scoreAfter: Long? = null,
)

/** palette 天列表：按游戏天去重、计自己的局数、天倒序（入参本就 playAt DESC，分组后仍需显式排序）。 */
fun dayEntries(ownMatchesDesc: List<MatchEntity>, boundaryHour: Int): List<DayEntry> =
    ownMatchesDesc.groupBy { gameDay(it.playAt, boundaryHour) }
        .map { (day, rows) -> DayEntry(day, rows.size) }
        .sortedByDescending { it.day }

/**
 * R-06 可见性过滤：忽略完成对局时，只移除**当前活跃账号**（[selfUid]）的 FINISHED 行（整卡随之消失）。
 * 他人（peer）任何结果一律保留（完成局仍上云，他人侧不受影响）。
 *
 * 🔴 2026-10-28 起**只按当前活跃 uid**过滤，不再按账号池：账号池内其他账号（含已登出）的行
 *    只以公开同玩者身份出现，同玩者数据始终可见，不受第一人称可见性开关影响。
 */
fun filterVisibleRows(
    allRowsDesc: List<MatchEntity>,
    selfUid: String,
    ignoreFinished: Boolean,
): List<MatchEntity> =
    if (!ignoreFinished) allRowsDesc
    else allRowsDesc.filterNot { it.gameUid == selfUid && it.result == MatchResults.FINISHED }

/**
 * 选定天的对局分组（§6.3 精确秒、无容差）：先按 dayBoundsEpoch 闭区间裁行，再按 playAt 相等聚合。
 * own = 当前 uid（selfUid）那一行；peers = 同秒的**所有其他人**。
 *
 * 🔴 同玩者的定义（2026-10-28 用户纠正）：只看「同一 play_at 秒」这一条公开事实，
 *    与多账号系统无必然关系。本机登录过别人的号 ≠ 与他始终同玩；反过来，登出的账号
 *    （从多账户系统不可见）仍是这次对局的公开同玩者，必须照常出现。
 *    ⇒ 这里**只排除当前活跃 uid**（[selfUid]，就是 own 本人），绝不按账号池排除。
 *    旧实现按 selfUids 排除，会把同秒真同玩过的另一个自己账号整行抹掉（本地实证 1 局）。
 *
 * 资料查不到 ⇒ 三字段全 null，组照旧成立。
 * 没有 own 行（当前 uid 缺席）的秒不产出（防御：own 只会被自己写入，理论不会缺）。
 */
fun groupGames(
    selectedDay: LocalDate,
    boundaryHour: Int,
    selfUid: String,
    allRowsDesc: List<MatchEntity>,
    profileOf: (String) -> ProfileEntity?,
): List<GameGroup> {
    val (from, to) = dayBoundsEpoch(selectedDay, boundaryHour)
    return allRowsDesc
        .filter { it.playAt in from..to }
        .groupBy { it.playAt }
        .mapNotNull { (playAt, rows) ->
            val own = rows.firstOrNull { it.gameUid == selfUid } ?: return@mapNotNull null
            val peers = rows
                .filter { it.gameUid != selfUid }
                .map { it.toPeerPlayer(profileOf) }
            GameGroup(playAt, own, peers)
        }
        .sortedByDescending { it.playAt }
}

/** 行 → 同玩者视图；资料查不到 ⇒ 三字段全 null（组/条目照旧成立）。 */
private fun MatchEntity.toPeerPlayer(profileOf: (String) -> ProfileEntity?): PeerPlayer {
    val profile = profileOf(gameUid)
    return PeerPlayer(
        gameUid = gameUid,
        nickname = profile?.nickname,
        avatarType = profile?.avatarType,
        avatarThumbKey = profile?.avatarThumbKey,
        result = result,
    )
}

/**
 * **全史** playAt → 同玩者（名次榜行详情用；时间视图仍看 [groupGames] 的当天分组）。
 * 判据与 [groupGames] 的 peers 逐字一致：只排除当前活跃 uid（同秒公开事实，账号池不参与判定），
 * 资料缺失三字段为 null。
 * 🔴 不按选中天裁剪——名次榜跨天，旧实现只从当天分组取 ⇒ 跨天行的同玩恒为空。
 */
fun peersByPlayAt(
    allRowsDesc: List<MatchEntity>,
    selfUid: String,
    profileOf: (String) -> ProfileEntity?,
): Map<Long, List<PeerPlayer>> =
    allRowsDesc
        .asSequence()
        .filter { it.gameUid != selfUid }
        .groupBy({ it.playAt }, { it.toPeerPlayer(profileOf) })

// ── 详情对话框 · 队友/对手分组（2026-10-28 可行性报告 §2 获批；纯函数供单测）──────────

/** 分组结果：三组并集 = 入参 peers，互不相交；各组长保持原顺序。 */
data class ClassifiedPeers(
    val teammates: List<PeerPlayer>,
    val opponents: List<PeerPlayer>,
    val unclassified: List<PeerPlayer>,
)

/**
 * 队友/对手判定（用户 2026-10-28 裁决：对方与自己胜负一致 = 队友，否则 = 对手）。
 *
 * 数据基础（ARCO-好友关系拓扑-可行性报告 §2 实测）：PeerPlayer.result 与自己行 result 同为
 * 官方第一方结果按 play_at 精确对齐；房间半边制（8 人局 9/9 全部 4/4 分割）⇒ 同值 = 同队。
 * 边界：自己行不在 {WIN, LOSE}（完成/未完成/未知）⇒ 全体不标注；
 * 对方为 FINISHED/UNFINISHED/null 时无胜负语义 ⇒ 同样不标注（不误判成对手）。
 */
fun classifyPeers(ownResult: String?, peers: List<PeerPlayer>): ClassifiedPeers {
    if (ownResult != MatchResults.WIN && ownResult != MatchResults.LOSE) {
        return ClassifiedPeers(emptyList(), emptyList(), peers)
    }
    val teammates = peers.filter { it.result == ownResult }
    val opponents = peers.filter {
        it.result != ownResult && (it.result == MatchResults.WIN || it.result == MatchResults.LOSE)
    }
    val unclassified = peers.filterNot { it in teammates || it in opponents }
    return ClassifiedPeers(teammates, opponents, unclassified)
}

// ── 详情对话框 · 上下两段（2026-10-28 用户裁决；纯函数供单测）──────────────

/**
 * 对局详情对话框的名单分段：[upperPeers] 与「自己」同段（自己行渲染在其上方），
 * [lowerPeers] 在 1dp 分隔线之后。
 *
 * 规则（设计报告 §4.1）：
 *  • 自己 WIN/LOSE ⇒ upper = 同胜负 peer，lower = 对手 + 无胜负语义；`showDivider = lower 非空`；
 *  • 自己 FINISHED / UNFINISHED / null ⇒ 分组没有依据：全部 peer 进 upper，不画线；
 *  • peers 为空 ⇒ 两段皆空、不画线。
 */
data class DetailSections(
    val upperPeers: List<PeerPlayer>,
    val lowerPeers: List<PeerPlayer>,
    val showDivider: Boolean,
)

fun detailSections(ownResult: String?, peers: List<PeerPlayer>): DetailSections {
    if (ownResult != MatchResults.WIN && ownResult != MatchResults.LOSE) {
        return DetailSections(upperPeers = peers, lowerPeers = emptyList(), showDivider = false)
    }
    val classified = classifyPeers(ownResult, peers)
    val lower = classified.opponents + classified.unclassified
    return DetailSections(
        upperPeers = classified.teammates,
        lowerPeers = lower,
        showDivider = lower.isNotEmpty(),
    )
}

private val clockLabel = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/** 卡片首行 / 详情标题的钟点（Asia/Shanghai 绝对钟点，与天分界无关）。 */
fun formatClock(epochSecond: Long): String =
    Instant.ofEpochSecond(epochSecond).atZone(ArcoConstants.ZONE).format(clockLabel)

/** 分数列展示：null（不属任何赛季 / 数据不足）⇒ `/`（自研推算分，非官方，见 domain/rank/ScoreAfterMatch.kt）。 */
fun scoreCell(scoreAfter: Long?): String = scoreAfter?.toString() ?: "/"

/** K/D/A 单元格展示：null ⇒ `/`（用户口径，与规格 §6.1 的 `—` 差异已在 F8 设计稿标注）。 */
fun kdaCell(value: Int?): String = value?.toString() ?: "/"

private val dayClockLabel = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.US)

/**
 * 名次榜的跨天时间戳：`10/17 22:31`（带日期，因为排序后不再以「天」为轴）。
 * 🔴 与 [formatClock] 的分工：时间视图卡片用 [formatClock]（同一天，只显钟点），名次榜用本函数。
 */
fun formatDayClock(epochSecond: Long): String =
    Instant.ofEpochSecond(epochSecond).atZone(ArcoConstants.ZONE).format(dayClockLabel)

// ─────────────────────────────────────────────────────────────────────────────
// 排序视图(方案 B,用户 2026-10-17 批准)。全部纯函数,不碰 Room / 网络 / 资源。
// 🔴 口径:只有「有胜负」的对局参与排名(完成/未完成行本就无 K/D/A ⇒ 整行不进列表,不是排末尾)。
//    「有 K/D/A」= kill/death/assist 三字段全非 null。
// ─────────────────────────────────────────────────────────────────────────────

/**
 * 排序指标。
 * 🔴 [KDA] 仅保留口径(被 ui/screens/report 的既有测试/战报引用),排行榜 UI 不暴露该列、也不提供该排序项。
 */
enum class SortMetric { KILL, DEATH, ASSIST, KDA }

/** 排序方向。 */
enum class SortDirection { DESC, ASC }

/**
 * 每个指标的**默认方向**(设计报告 §3.2):阵亡越低越好 ⇒ 升序;其余越高越好 ⇒ 降序。
 * 仅作切换指标时的初值,用户可再手动翻转。
 */
fun defaultDirection(metric: SortMetric): SortDirection =
    if (metric == SortMetric.DEATH) SortDirection.ASC else SortDirection.DESC

/** 逐局记录页的页签：按时间（既有，翻日为轴，带 dock）/ 排行榜（名次榜，跨天，无 dock）。 */
enum class RecordsViewMode { TIME, RANK }

/**
 * 名次榜一行：只装「有胜负」的局 ⇒ [rank] 恒非空（1..n 连续编号，无空洞）。
 * [scoreAfter] 可为 null；由 ViewModel 经 scoreAfterEachMatch 注入(同 GameGroup)。
 */
data class RankedRow(
    val rank: Int,
    val playAt: Long,
    val result: String?,
    val kill: Int?,
    val death: Int?,
    val assist: Int?,
    val scoreAfter: Long? = null,
)

/** 该局「有 K/D/A」判据:三字段全非 null(与规格 §6.1「有战绩局」在实测数据上等价)。 */
fun MatchEntity.hasStats(): Boolean = kill != null && death != null && assist != null

/**
 * 单局 KDA = (K + A) / max(D, 1)。🔴 与 MatchStats.kt:143 的 bestMatchKda 逐字同构,不得另造口径。
 * 🔴 仅供 report 口径(战报 KDA)，排行榜 UI 不暴露 KDA 列。
 */
fun singleMatchKda(kill: Int, death: Int, assist: Int): Double =
    (kill + assist).toDouble() / maxOf(death, 1)

/** 续排固定优先级：K → D → A。 */
private val tieBreakChain = listOf(SortMetric.KILL, SortMetric.DEATH, SortMetric.ASSIST)

private fun metricValue(row: MatchEntity, metric: SortMetric): Double = when (metric) {
    SortMetric.KILL -> (row.kill ?: 0).toDouble()
    SortMetric.DEATH -> (row.death ?: 0).toDouble()
    SortMetric.ASSIST -> (row.assist ?: 0).toDouble()
    SortMetric.KDA -> singleMatchKda(row.kill ?: 0, row.death ?: 0, row.assist ?: 0)
}

private fun directedMetric(metric: SortMetric, direction: SortDirection): Comparator<MatchEntity> {
    val ascending = compareBy<MatchEntity> { metricValue(it, metric) }
    return if (direction == SortDirection.DESC) ascending.reversed() else ascending
}

/**
 * 比较链（用户 2026-10-17 逐字裁决）：
 *  1. 主指标 = 用户点的那列表头，按该列当前方向；
 *  2. 续排 = 固定优先级 K → D → A，把主指标提到最前（与主指标同名的那项剔除），
 *     **其余两个各按自己的默认方向**（K↓ D↑ A↓）—— 不随主指标方向翻转，也不跟随用户手动翻转；
 *  3. 最终 tie-break = playAt 新 → 旧。
 */
private fun comparatorFor(metric: SortMetric, direction: SortDirection): Comparator<MatchEntity> =
    tieBreakChain
        .filterNot { it == metric }
        .fold(directedMetric(metric, direction)) { acc, next ->
            acc.then(directedMetric(next, defaultDirection(next)))
        }
        .thenByDescending { it.playAt }

/**
 * 名次榜：**只排「有胜负」的对局**（[rows] 里的完成/未完成行整行不进列表，不是排末尾）。
 * 有值行按 [comparatorFor] 排序 → 依次编号 rank = 1..n。
 * 🔴 tie-break 恒为 playAt 新→旧(不随 direction 翻转),保证同值顺序确定、列表不跳动。
 * [rows] 应是**已完成范围与可见性过滤**的自己行(范围与 ignoreFinished 由调用方处理)。
 */
fun rankMatches(
    rows: List<MatchEntity>,
    metric: SortMetric,
    direction: SortDirection,
): List<RankedRow> =
    rows.filter { it.hasStats() }
        .sortedWith(comparatorFor(metric, direction))
        .mapIndexed { index, row ->
            RankedRow(
                rank = index + 1,
                playAt = row.playAt,
                result = row.result,
                kill = row.kill,
                death = row.death,
                assist = row.assist,
            )
        }

/** 中文星期(palette 副文本用)。 */
fun weekdayLabel(day: LocalDate): String = when (day.dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}
