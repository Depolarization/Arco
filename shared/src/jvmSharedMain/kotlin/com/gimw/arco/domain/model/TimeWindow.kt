package com.gimw.arco.domain.model

import com.gimw.arco.domain.ArcoConstants
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 时间窗口（规格 §7.1）：闭区间，最小单位「天」，按游戏天口径取端点。
 * boundaryHour = 天的分界小时（0=自然日；4=凌晨 4 点换日）。
 * 时区写死 Asia/Shanghai（ArcoConstants.ZONE，全工程唯一），禁止本机默认时区。
 */
data class TimeWindow(val from: LocalDate, val to: LocalDate, val boundaryHour: Int = 0) {

    private val zone get() = ArcoConstants.ZONE

    /** from 游戏天起点 = 当日 00:00 + boundaryHour。 */
    val fromEpochSecond: Long get() = from.atStartOfDay(zone).plusHours(boundaryHour.toLong()).toEpochSecond()

    /** to 游戏天终点 = 次日 00:00 + boundaryHour − 1 秒。 */
    val toEpochSecond: Long get() = to.atStartOfDay(zone).plusHours(boundaryHour.toLong()).plusDays(1).minusSeconds(1).toEpochSecond()

    val fromEpochMilli: Long get() = fromEpochSecond * 1000L

    val toEpochMilli: Long get() = toEpochSecond * 1000L

    /** 窗口天数（含首尾两天）。 */
    val days: Int get() = ChronoUnit.DAYS.between(from, to).toInt() + 1

    /** epoch 秒是否落在闭区间内。 */
    fun contains(epochSecond: Long): Boolean = epochSecond in fromEpochSecond..toEpochSecond
}
