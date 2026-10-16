package com.gimw.arco.data.window

import com.gimw.arco.domain.ArcoConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 窗口解析纯函数单测（T9 §2.4 / §7）：预设兼容、0/4 点端点、全部与赛季降级、默认三规则。
 * 断言一律用 LocalDate 与「LocalDateTime 经 ZONE 换算的 epoch」对比，本机默认时区不参与。
 */
class WindowResolveTest {

    private val today = LocalDate.of(2026, 3, 2)

    private fun sec(dt: LocalDateTime): Long = dt.atZone(ArcoConstants.ZONE).toEpochSecond()

    private fun season(key: String, start: Long?, end: Long): SeasonShape =
        SeasonShape(key, start, end, null, null)

    /** 远期哨兵端点：只保证「不早于今天」，具体日期不参与断言。 */
    private val farFuture = sec(LocalDateTime.of(2026, 6, 1, 0, 0, 0))

    /** 新枚举名逐一命中；已下线的 CUSTOM / SEASON_WHOLE / SEASON_PLAY 与脏串一律 null。 */
    @Test
    fun mapPresetOrNullAcceptsOnlyNewNames() {
        listOf(
            "TODAY" to WindowPreset.TODAY,
            "YESTERDAY" to WindowPreset.YESTERDAY,
            "LAST_7" to WindowPreset.LAST_7,
            "LAST_30" to WindowPreset.LAST_30,
            "ALL" to WindowPreset.ALL,
            "SEASON" to WindowPreset.SEASON,
        ).forEach { (raw, expected) -> assertEquals(expected, mapPresetOrNull(raw)) }
        listOf("CUSTOM", "SEASON_WHOLE", "SEASON_PLAY", "/XXX", "").forEach { raw ->
            assertNull(raw, mapPresetOrNull(raw))
        }
    }

    /** b=0：今天/昨天就是自然日首尾秒，近 7 / 近 30 的下界按天回退。 */
    @Test
    fun resolveWindowBoundaryZero() {
        val t = resolveWindow(WindowSelection(WindowPreset.TODAY), today, null, boundaryHour = 0)
        assertEquals(today, t.from)
        assertEquals(today, t.to)
        assertEquals(sec(LocalDateTime.of(2026, 3, 2, 0, 0, 0)), t.fromEpochSecond)
        assertEquals(sec(LocalDateTime.of(2026, 3, 2, 23, 59, 59)), t.toEpochSecond)

        val y = resolveWindow(WindowSelection(WindowPreset.YESTERDAY), today, null, boundaryHour = 0)
        assertEquals(LocalDate.of(2026, 3, 1), y.from)
        assertEquals(LocalDate.of(2026, 3, 1), y.to)
        assertEquals(sec(LocalDateTime.of(2026, 3, 1, 23, 59, 59)), y.toEpochSecond)

        assertEquals(LocalDate.of(2026, 2, 24), resolveWindow(WindowSelection(WindowPreset.LAST_7), today, null, boundaryHour = 0).from)
        val last30 = resolveWindow(WindowSelection(WindowPreset.LAST_30), today, null, boundaryHour = 0)
        assertEquals(LocalDate.of(2026, 2, 1), last30.from)
        assertEquals(30, last30.days)
    }

    /** b=4：单天窗口 = 当天 04:00 起、次日 03:59:59 止；昨天落在「今天凌晨 3:59:59」。 */
    @Test
    fun resolveWindowBoundaryFour() {
        val t = resolveWindow(WindowSelection(WindowPreset.TODAY), today, null, boundaryHour = 4)
        assertEquals(4, t.boundaryHour)
        assertEquals(sec(LocalDateTime.of(2026, 3, 2, 4, 0, 0)), t.fromEpochSecond)
        assertEquals(sec(LocalDateTime.of(2026, 3, 3, 3, 59, 59)), t.toEpochSecond)

        val y = resolveWindow(WindowSelection(WindowPreset.YESTERDAY), today, null, boundaryHour = 4)
        assertEquals(LocalDate.of(2026, 3, 1), y.from)
        assertEquals(sec(LocalDateTime.of(2026, 3, 1, 4, 0, 0)), y.fromEpochSecond)
        assertEquals(sec(LocalDateTime.of(2026, 3, 2, 3, 59, 59)), y.toEpochSecond)
    }

    /** 全部：下界 = 最早记录的游戏天；无记录时退化成今天。 */
    @Test
    fun allWindowLowerBoundIsEarliestGameDay() {
        val earliest = sec(LocalDateTime.of(2026, 1, 15, 3, 0, 0))
        assertEquals(
            LocalDate.of(2026, 1, 14),
            resolveWindow(WindowSelection(WindowPreset.ALL), today, earliest, boundaryHour = 4).from,
        )
        assertEquals(
            LocalDate.of(2026, 1, 15),
            resolveWindow(WindowSelection(WindowPreset.ALL), today, earliest, boundaryHour = 0).from,
        )

        val empty = resolveWindow(WindowSelection(WindowPreset.ALL), today, null, boundaryHour = 4)
        assertEquals(today, empty.from)
        assertEquals(today, empty.to)
    }

    /** 赛季：全程端点反推游戏天窗口；端点缺失或赛季不存在 ⇒ 降级近 30 天。 */
    @Test
    fun seasonWindowUsesWholeEndpointsWithFallback() {
        val whole = season(
            "s1",
            sec(LocalDateTime.of(2026, 2, 1, 4, 0, 0)),
            sec(LocalDateTime.of(2026, 3, 10, 3, 59, 59)),
        )
        val w = resolveWindow(WindowSelection(WindowPreset.SEASON, seasonKey = "s1"), today, null, whole, 4)
        assertEquals(LocalDate.of(2026, 2, 1), w.from)
        assertEquals(LocalDate.of(2026, 3, 9), w.to)
        assertEquals(4, w.boundaryHour)

        val missingEnds = resolveWindow(
            WindowSelection(WindowPreset.SEASON, seasonKey = "s2"),
            today,
            null,
            season("s2", null, 0L),
            0,
        )
        assertEquals(LocalDate.of(2026, 2, 1), missingEnds.from)
        assertEquals(today, missingEnds.to)

        val noSeasonRow = resolveWindow(WindowSelection(WindowPreset.SEASON, seasonKey = "gone"), today, null, null, 0)
        assertEquals(30, noSeasonRow.days)
    }

    /** 默认三规则：显式选择优先；赛季 key 失效 ⇒ 覆盖今天的赛季接管；无赛季 ⇒ 近 30 天。 */
    @Test
    fun effectiveSelectionPrefersExplicitThenSeasonThenLast30() {
        val covering = season("s1", sec(LocalDateTime.of(2026, 2, 1, 0, 0, 0)), farFuture)
        val seasons = listOf(covering)

        val last7 = WindowSelection(WindowPreset.LAST_7)
        assertEquals(last7, effectiveSelection(last7, seasons, today, 0))
        assertEquals(last7, effectiveSelection(last7, emptyList(), today, 0))

        val staleSeason = WindowSelection(WindowPreset.SEASON, seasonKey = "gone")
        assertEquals(WindowSelection(WindowPreset.SEASON, seasonKey = "s1"), effectiveSelection(staleSeason, seasons, today, 0))

        assertEquals(DEFAULT_WINDOW_SELECTION, effectiveSelection(staleSeason, emptyList(), today, 0))
        // 从没手动选过（explicit = null）也要走规则 1：有覆盖今天的赛季就选它
        assertEquals(WindowSelection(WindowPreset.SEASON, seasonKey = "s1"), effectiveSelection(null, seasons, today, 0))
    }

    /** 游戏天口径的覆盖判定：凌晨 2 点的止端归昨天 ⇒ 不覆盖今天，5 点则覆盖；缺端点视为不覆盖。 */
    @Test
    fun seasonCoversTodayUsesGameDayOwnership() {
        val start = sec(LocalDateTime.of(2026, 2, 1, 0, 0, 0))
        val endAtTwo = sec(LocalDateTime.of(2026, 3, 2, 2, 0, 0))
        val endAtFive = sec(LocalDateTime.of(2026, 3, 2, 5, 0, 0))

        assertFalse(seasonCoversToday(start, endAtTwo, today, 4))
        assertTrue(seasonCoversToday(start, endAtFive, today, 4))
        // 同一端点在自然日口径下归今天 ⇒ 分界小时确实改变了覆盖结论
        assertTrue(seasonCoversToday(start, endAtTwo, today, 0))

        // 起端侧：今天凌晨 2 点按 b=4 属于昨天的游戏天，仍然覆盖今天；换成 b=0 也覆盖
        assertTrue(seasonCoversToday(endAtTwo, farFuture, today, 4))
        // 明天凌晨 3 点：b=4 归今天（覆盖），b=0 归明天（不覆盖）
        val startTomorrowAtThree = sec(LocalDateTime.of(2026, 3, 3, 3, 0, 0))
        assertTrue(seasonCoversToday(startTomorrowAtThree, farFuture, today, 4))
        assertFalse(seasonCoversToday(startTomorrowAtThree, farFuture, today, 0))

        assertFalse(seasonCoversToday(null, farFuture, today, 4))
        assertFalse(seasonCoversToday(start, null, today, 4))
    }
}
