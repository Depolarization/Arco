// 逐局记录页契约（T9 §6）：天列表 / 同秒跨 uid 分组 / 星期标签 / 钟点标签 / raw 美化，全纯函数。
// 🔴 不碰 Android / Room / Context；昵称与头像由调用方经 profileOf 注入（本层只认回调，可单测）。
// 例外说明：weekdayLabel 的中文集中在本文件（派单 §6 指定），其余展示文案仍走 strings.xml。
package com.gimw.arco.ui.screens.records

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.stats.MatchResults
import com.gimw.arco.domain.time.dayBoundsEpoch
import com.gimw.arco.domain.time.gameDay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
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

/** 一个 playAt 秒 = 一张卡片：自己的那行 + 同秒的别人。 */
data class GameGroup(
    val playAt: Long,
    val own: MatchEntity,
    val peers: List<PeerPlayer>,
)

/** palette 天列表：按游戏天去重、计自己的局数、天倒序（入参本就 playAt DESC，分组后仍需显式排序）。 */
fun dayEntries(ownMatchesDesc: List<MatchEntity>, boundaryHour: Int): List<DayEntry> =
    ownMatchesDesc.groupBy { gameDay(it.playAt, boundaryHour) }
        .map { (day, rows) -> DayEntry(day, rows.size) }
        .sortedByDescending { it.day }

/**
 * R-06 可见性过滤：忽略完成对局时，只移除「自己的 FINISHED 行」（整卡随之消失）；
 * 他人（peer）任何结果一律保留（完成局仍上云，他人侧不受影响）。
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
 * 组内自己的行是 own；同秒其它 uid 出 PeerPlayer（资料查不到 ⇒ 三字段全 null，组照旧成立）。
 * 没有 own 行的纯 peer 秒不产出（防御：own 只会被自己写入，理论不会缺）。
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
            val peers = rows.filter { it.gameUid != selfUid }.map { row ->
                val profile = profileOf(row.gameUid)
                PeerPlayer(
                    gameUid = row.gameUid,
                    nickname = profile?.nickname,
                    avatarType = profile?.avatarType,
                    avatarThumbKey = profile?.avatarThumbKey,
                    result = row.result,
                )
            }
            GameGroup(playAt, own, peers)
        }
        .sortedByDescending { it.playAt }
}

private val clockLabel = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/** 卡片首行 / 详情标题的钟点（Asia/Shanghai 绝对钟点，与天分界无关）。 */
fun formatClock(epochSecond: Long): String =
    Instant.ofEpochSecond(epochSecond).atZone(ArcoConstants.ZONE).format(clockLabel)

/** 中文星期（palette 副文本用）。 */
fun weekdayLabel(day: LocalDate): String = when (day.dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

private val prettyJson = Json { prettyPrint = true }

/** 详情的原始 kv：解析成功就 pretty-print，失败原样回显（home 那份是包内私有，本包自带一份）。 */
fun prettyRaw(raw: String): String = runCatching {
    prettyJson.encodeToString(JsonElement.serializer(), prettyJson.parseToJsonElement(raw))
}.getOrDefault(raw)
