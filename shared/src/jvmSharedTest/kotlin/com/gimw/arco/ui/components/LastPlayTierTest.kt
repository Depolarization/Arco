package com.gimw.arco.ui.components

import com.gimw.arco.domain.ArcoConstants
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * 「最近战绩」时刻档位（2026-10-29 v4 新增行的边界契约）。
 *
 * 🔴 档位按 Asia/Shanghai **本地日界**判定，不是滚动 24 小时：
 *    同一场局在 23:59 与次日 00:01 打开必须落在不同档，且差值恰好是 1 天而非 0/2。
 *    文案本体在 lastPlayLabel（Composable，取 stringResource），这里只钉纯判定。
 */
class LastPlayTierTest {

    private val today = LocalDate.of(2026, 10, 29)

    /** 把「上海时区某一天某时刻」换算成 epoch 秒，与生产代码同一时区口径。 */
    private fun sec(date: LocalDate, time: LocalTime = LocalTime.of(12, 0)): Long =
        date.atTime(time).atZone(ArcoConstants.ZONE).toEpochSecond()

    private fun tier(epochSec: Long, today: LocalDate = this.today) = lastPlayTierOf(epochSec, today)

    // ── 今天档：含设备时钟落后导致的负差值 ──

    @Test
    fun sameDayIsClock() = assertEquals(LastPlayTier.Clock, tier(sec(LocalDate.of(2026, 10, 29))))

    @Test
    fun lastSecondOfTodayIsClock() =
        assertEquals(LastPlayTier.Clock, tier(sec(today, LocalTime.of(23, 59, 59))))

    @Test
    fun futureTimestampIsClockNotNegativeDays() =
        assertEquals(LastPlayTier.Clock, tier(sec(LocalDate.of(2026, 11, 2))))

    // ── 昨天档 ──

    @Test
    fun oneDayAgoIsYesterday() = assertEquals(LastPlayTier.Yesterday, tier(sec(LocalDate.of(2026, 10, 28))))

    @Test
    fun midnightCrossingSplitsTwoMinutesOfRealTimeIntoAdjacentTiers() {
        // 23:59 → 昨天，00:01 → 今天：两条只隔 2 分钟，档位差 1 天（本地日界的预期行为）。
        assertEquals(LastPlayTier.Yesterday, tier(sec(LocalDate.of(2026, 10, 28), LocalTime.of(23, 59))))
        assertEquals(LastPlayTier.Clock, tier(sec(LocalDate.of(2026, 10, 29), LocalTime.of(0, 1))))
    }

    // ── N 天前档：2..6，且优先级高于跨年判断 ──

    @Test
    fun twoDaysAgoIsDaysAgo() = assertEquals(LastPlayTier.DaysAgo, tier(sec(LocalDate.of(2026, 10, 27))))

    @Test
    fun sixDaysAgoIsDaysAgo() = assertEquals(LastPlayTier.DaysAgo, tier(sec(LocalDate.of(2026, 10, 23))))

    @Test
    fun threeDaysAgoAcrossYearEndStillIsDaysAgo() =
        assertEquals(LastPlayTier.DaysAgo, tier(sec(LocalDate.of(2025, 12, 31)), LocalDate.of(2026, 1, 3)))

    // ── 月日档：≥7 天且同年 ──

    @Test
    fun sevenDaysAgoIsMonthDay() = assertEquals(LastPlayTier.MonthDay, tier(sec(LocalDate.of(2026, 10, 22))))

    @Test
    fun sameYearEarlierMonthIsMonthDay() = assertEquals(LastPlayTier.MonthDay, tier(sec(LocalDate.of(2026, 10, 1))))

    // ── 年月日档：≥7 天且跨年 ──

    @Test
    fun crossYearIsYearMonthDay() =
        assertEquals(LastPlayTier.YearMonthDay, tier(sec(LocalDate.of(2025, 12, 20)), LocalDate.of(2026, 1, 3)))

    @Test
    fun farPastIsYearMonthDay() = assertEquals(LastPlayTier.YearMonthDay, tier(sec(LocalDate.of(2020, 1, 1))))
}

/**
 * 日期文本格式化（2026-11-01 崩溃回归）。
 *
 * 🔴 事故：`Clock` 档曾用 `LocalDate.format("HH:mm")` —— LocalDate 没有时间字段，
 *    必抛 `Unsupported field: HourOfDay`，把「看玩家详情」直接崩掉；
 *    因为只在该玩家**最近一局就在今天**时触发，表现成「某些账号下看谁都闪退」。
 *    这组断言逐档跑一遍格式化，确保每一档都不会抛、且形状对。
 */
class LastPlayDateFormatTest {

    private val today = LocalDate.of(2026, 11, 1)

    private fun sec(date: LocalDate, time: LocalTime = LocalTime.of(21, 3)): Long =
        date.atTime(time).atZone(ArcoConstants.ZONE).toEpochSecond()

    @Test
    fun `今天档给出 HH mm 而不是抛异常`() {
        val epoch = sec(today, LocalTime.of(9, 7))
        assertEquals(LastPlayTier.Clock, lastPlayTierOf(epoch, today))
        // 崩溃回归点：这一行过去会抛 Unsupported field: HourOfDay
        assertEquals("09:07", formatLastPlayDate(epoch, LastPlayTier.Clock))
    }

    @Test
    fun `同月更早给出 M d`() {
        val epoch = sec(LocalDate.of(2026, 10, 17))
        assertEquals("10/17", formatLastPlayDate(epoch, LastPlayTier.MonthDay))
    }

    @Test
    fun `跨年给出 yyyy M d`() {
        val epoch = sec(LocalDate.of(2025, 12, 31))
        assertEquals("2025/12/31", formatLastPlayDate(epoch, LastPlayTier.YearMonthDay))
    }

    @Test
    fun `资源串两档不返回日期文本`() {
        val epoch = sec(today.minusDays(1))
        assertEquals(null, formatLastPlayDate(epoch, LastPlayTier.Yesterday))
        assertEquals(null, formatLastPlayDate(epoch, LastPlayTier.DaysAgo))
    }

    @Test
    fun `四档全部不抛`() {
        listOf(
            sec(today) to LastPlayTier.Clock,
            sec(today.minusDays(1)) to LastPlayTier.Yesterday,
            sec(today.minusDays(3)) to LastPlayTier.DaysAgo,
            sec(LocalDate.of(2026, 10, 1)) to LastPlayTier.MonthDay,
            sec(LocalDate.of(2025, 6, 1)) to LastPlayTier.YearMonthDay,
        ).forEach { (epoch, tier) -> formatLastPlayDate(epoch, tier) }
    }
}
