package com.gimw.arco.domain.model

import com.gimw.arco.domain.ArcoConstants
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * 时间窗口（规格 §7.1）：闭区间，最小单位「天」。
 * 时区写死 Asia/Shanghai（ArcoConstants.ZONE，全工程唯一），禁止本机默认时区。
 */
data class TimeWindow(val from: LocalDate, val to: LocalDate) {

    private val zone get() = ArcoConstants.ZONE

    /** from 当日 00:00:00。 */
    val fromEpochSecond: Long get() = from.atStartOfDay(zone).toEpochSecond()

    /** to 当日 23:59:59。 */
    val toEpochSecond: Long get() = to.atTime(LocalTime.of(23, 59, 59)).atZone(zone).toEpochSecond()

    val fromEpochMilli: Long get() = fromEpochSecond * 1000L

    val toEpochMilli: Long get() = toEpochSecond * 1000L

    /** 窗口天数（含首尾两天）。 */
    val days: Int get() = ChronoUnit.DAYS.between(from, to).toInt() + 1

    /** epoch 秒是否落在闭区间内。 */
    fun contains(epochSecond: Long): Boolean = epochSecond in fromEpochSecond..toEpochSecond
}
