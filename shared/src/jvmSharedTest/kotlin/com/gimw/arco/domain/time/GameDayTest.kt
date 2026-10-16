package com.gimw.arco.domain.time

import com.gimw.arco.domain.ArcoConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 游戏天口径单测（规格 §6）：boundaryHour 归属、窗口端点与端点反推窗口，全部只认 Asia/Shanghai。
 * 断言一律用 LocalDateTime 经 ZONE 换算出的 epoch 对比，禁止 17 位魔数。
 */
class GameDayTest {

    /** 口径换算只在这一处：本机默认时区不参与，避免测试环境漂移。 */
    private fun sec(dt: LocalDateTime): Long = dt.atZone(ArcoConstants.ZONE).toEpochSecond()

    /** boundaryHour=0：与 Asia/Shanghai 自然日一致。 */
    @Test
    fun gameDayBoundaryZeroMatchesNaturalDay() {
        val day = LocalDate.of(2026, 3, 1)
        assertEquals(day, gameDay(sec(LocalDateTime.of(2026, 3, 1, 0, 0, 0)), 0))
        assertEquals(day, gameDay(sec(LocalDateTime.of(2026, 3, 1, 12, 34, 56)), 0))
        assertEquals(day, gameDay(sec(LocalDateTime.of(2026, 3, 1, 23, 59, 59)), 0))
    }

    /** boundaryHour=4：04:00:00 归当天、03:59:59 归前一天；跨月落在 2 月末（2026 非闰年 → 2-28）。 */
    @Test
    fun gameDayBoundaryFourOwnership() {
        assertEquals(LocalDate.of(2026, 3, 1), gameDay(sec(LocalDateTime.of(2026, 3, 2, 3, 59, 59)), 4))
        assertEquals(LocalDate.of(2026, 3, 2), gameDay(sec(LocalDateTime.of(2026, 3, 2, 4, 0, 0)), 4))
        assertEquals(LocalDate.of(2026, 3, 2), gameDay(sec(LocalDateTime.of(2026, 3, 2, 23, 59, 59)), 4))
        assertEquals(LocalDate.of(2026, 2, 28), gameDay(sec(LocalDateTime.of(2026, 3, 1, 0, 0, 0)), 4))
    }

    /** 窗口端点：b=0 为当日自然日首尾秒；b=4 为当日起点至次日分界前一秒。 */
    @Test
    fun dayBoundsEpochZeroAndFour() {
        val day = LocalDate.of(2026, 3, 1)

        val bounds0 = dayBoundsEpoch(day, 0)
        assertEquals(sec(LocalDateTime.of(2026, 3, 1, 0, 0, 0)), bounds0.first)
        assertEquals(sec(LocalDateTime.of(2026, 3, 1, 23, 59, 59)), bounds0.second)

        val bounds4 = dayBoundsEpoch(day, 4)
        assertEquals(sec(LocalDateTime.of(2026, 3, 1, 4, 0, 0)), bounds4.first)
        assertEquals(sec(LocalDateTime.of(2026, 3, 2, 3, 59, 59)), bounds4.second)
    }

    /** 区间长度守恒：止 − 起 == 86400 − 1，与 boundaryHour 取值无关。 */
    @Test
    fun dayBoundsSpanIsOneDayMinusOneSecond() {
        val day = LocalDate.of(2026, 3, 2)
        val bounds0 = dayBoundsEpoch(day, 0)
        assertEquals(86399L, bounds0.second - bounds0.first)
        val bounds4 = dayBoundsEpoch(day, 4)
        assertEquals(86399L, bounds4.second - bounds4.first)
    }

    /** 端点反推窗口（b=4）：一整游戏天两端同属一天、闭区间首尾含入而外侧不含；跨端点则止落到次日。 */
    @Test
    fun windowOfEndpointsWithBoundaryFour() {
        val fromSec = sec(LocalDateTime.of(2026, 3, 1, 4, 0, 0))
        val toSec = sec(LocalDateTime.of(2026, 3, 2, 3, 59, 59))

        val w = windowOfEndpoints(fromSec, toSec, 4)
        assertEquals(LocalDate.of(2026, 3, 1), w.from)
        assertEquals(LocalDate.of(2026, 3, 1), w.to)
        assertEquals(4, w.boundaryHour)
        assertEquals(1, w.days)
        assertTrue(w.contains(fromSec))
        assertTrue(w.contains(toSec))
        assertFalse(w.contains(fromSec - 1))
        assertFalse(w.contains(toSec + 1))

        val nextDay = windowOfEndpoints(fromSec, sec(LocalDateTime.of(2026, 3, 2, 4, 0, 0)), 4)
        assertEquals(LocalDate.of(2026, 3, 2), nextDay.to)
    }
}
