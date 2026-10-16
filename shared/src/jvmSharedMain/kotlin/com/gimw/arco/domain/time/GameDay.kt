package com.gimw.arco.domain.time

import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import java.time.Instant
import java.time.LocalDate

/**
 * 游戏天 = epoch 秒按 ZONE 换算后整体回拨 boundaryHour 小时再取日期；0=自然日，4=凌晨 4 点换日。
 */
fun gameDay(epochSecond: Long, boundaryHour: Int): LocalDate =
    Instant.ofEpochSecond(epochSecond).atZone(ArcoConstants.ZONE)
        .minusHours(boundaryHour.toLong()).toLocalDate()

/**
 * 游戏天窗口端点（epoch 秒）：闭区间端点，止 = 次日起点 − 1 秒。
 */
fun dayBoundsEpoch(day: LocalDate, boundaryHour: Int): Pair<Long, Long> {
    val start = day.atStartOfDay(ArcoConstants.ZONE).plusHours(boundaryHour.toLong())
        .toEpochSecond()
    val end = day.atStartOfDay(ArcoConstants.ZONE).plusHours(boundaryHour.toLong())
        .plusDays(1).minusSeconds(1).toEpochSecond()
    return start to end
}

/**
 * 由窗口内任意两个 epoch 秒端点（如赛季全程 whole_start/whole_end、全部窗口下界）反推游戏天窗口；
 * boundaryHour 必须透传，否则 TimeWindow 端点会算错。
 */
fun windowOfEndpoints(fromSec: Long, toSec: Long, boundaryHour: Int = 0): TimeWindow =
    TimeWindow(gameDay(fromSec, boundaryHour), gameDay(toSec, boundaryHour), boundaryHour)
