package com.gimw.arco.ui.screens.records

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.time.dayBoundsEpoch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 逐局记录契约单测（T9 §6）：天列表随分界翻转、精确秒跨 uid 分组、缺资料的 peer、纯 peer 秒不产出。
 * 时刻一律走 LocalDateTime × Asia/Shanghai 换算 epoch，本机默认时区不参与。
 */
class RecordsContractTest {

    private val self = "100000001"
    private val day1 = LocalDate.of(2026, 4, 10)
    private val day2 = LocalDate.of(2026, 4, 11)

    private fun sec(day: LocalDate, hour: Int, minute: Int = 0, second: Int = 0): Long =
        day.atTime(hour, minute, second).atZone(ArcoConstants.ZONE).toEpochSecond()

    private fun match(
        uid: String,
        playAt: Long,
        kill: Int? = null,
        result: String? = null,
    ): MatchEntity = MatchEntity(
        gameUid = uid,
        levelId = ArcoConstants.LEVEL_ID,
        playAt = playAt,
        kill = kill,
        death = null,
        assist = null,
        result = result,
        resultRaw = null,
        rawKv = "",
        schemaVersion = ArcoConstants.MAPPING_SCHEMA_VERSION,
        syncedAt = 0L,
        cloudSynced = true,
    )

    private fun profile(uid: String, nickname: String?): ProfileEntity = ProfileEntity(
        gameUid = uid,
        nickname = nickname,
        avatarType = 900001,
        avatarFullKey = null,
        avatarThumbKey = "thumb_$uid",
        fetchedAt = 0L,
    )

    private val noProfile: (String) -> ProfileEntity? = { null }

    // ── dayEntries ────────────────────────────────────────────────

    /** 分界 0：凌晨 1 点的两局归自然日当天；跨天两局 ⇒ 倒序两天，各计自己的局数。 */
    @Test
    fun dayEntriesCountsOwnMatchesAndSortsDesc() {
        val rows = listOf(
            match(self, sec(day2, 1)),
            match(self, sec(day2, 20)),
            match(self, sec(day1, 9)),
        )
        val days = dayEntries(rows, boundaryHour = 0)
        assertEquals(2, days.size)
        assertEquals(day2, days[0].day)
        assertEquals(2, days[0].count)
        assertEquals(day1, days[1].day)
        assertEquals(1, days[1].count)
    }

    /** 分界 4：day1 凌晨 3:30 回拨 4h 归 day1−1；分界 0 归 day1 自然日 ⇒ 归属随分界翻转。 */
    @Test
    fun dayEntriesFlipsOwnershipAcrossBoundaryHour() {
        val earlyMorning = sec(day1, 3, 30)
        val rows = listOf(match(self, earlyMorning))
        assertEquals(1, dayEntries(rows, boundaryHour = 0).size)
        assertEquals(day1, dayEntries(rows, boundaryHour = 0)[0].day)
        assertEquals(day1.minusDays(1), dayEntries(rows, boundaryHour = 4)[0].day)
    }

    @Test
    fun dayEntriesEmptyInputGivesEmptyList() {
        assertTrue(dayEntries(emptyList(), boundaryHour = 4).isEmpty())
    }

    // ── groupGames ────────────────────────────────────────────────

    /** 同秒 own + 2 peers 合为一组，peers 数正确；另一秒单独成组，组按 playAt 倒序。 */
    @Test
    fun groupGamesMergesSameSecondAcrossUidsAndSortsDesc() {
        val t1 = sec(day1, 20)
        val t2 = sec(day1, 18)
        val rows = listOf(
            match(self, t1, kill = 5, result = "WIN"),
            match("p1", t1, result = "LOSE"),
            match("p2", t1, result = "FINISHED"),
            match(self, t2, kill = 1),
            match("p3", t2),
        )
        val groups = groupGames(day1, boundaryHour = 0, self, rows, noProfile)
        assertEquals(2, groups.size)
        assertEquals(t1, groups[0].playAt)
        assertEquals(self, groups[0].own.gameUid)
        assertEquals(2, groups[0].peers.size)
        assertEquals(t2, groups[1].playAt)
        assertEquals(1, groups[1].peers.size)
    }

    /** profileOf 命中 ⇒ 昵称/头像来自 profile；profile 缺失 ⇒ 三字段全 null 但 peer 行仍成立。 */
    @Test
    fun groupGamesInjectsProfileFieldsAndKeepsGroupWhenProfileMissing() {
        val t = sec(day1, 19)
        val rows = listOf(
            match(self, t),
            match("p1", t),
            match("p2", t),
        )
        val groups = groupGames(day1, boundaryHour = 0, self, rows) { uid ->
            if (uid == "p1") profile(uid, "小明") else null
        }
        assertEquals(1, groups.size)
        val first = groups[0].peers.first { it.gameUid == "p1" }
        assertEquals("小明", first.nickname)
        assertEquals(Integer.valueOf(900001), first.avatarType)
        assertEquals("thumb_p1", first.avatarThumbKey)
        val second = groups[0].peers.first { it.gameUid == "p2" }
        assertNull(second.nickname)
        assertNull(second.avatarThumbKey)
        assertNull(second.avatarType)
    }

    /** PeerPlayer 只有 result 来自对局行本身（K/D/A 视图不暴露，不构造、不展示）。 */
    @Test
    fun groupGamesCarriesPeerResultFromMatchRow() {
        val t = sec(day1, 12)
        val rows = listOf(match(self, t), match("p1", t, result = "UNFINISHED"))
        val groups = groupGames(day1, boundaryHour = 0, self, rows, noProfile)
        val g = groups.firstOrNull()
        assertNotNull(g)
        assertEquals("UNFINISHED", g!!.peers[0].result)
    }

    /** 纯 peer 秒（没有自己的行）不产出组 —— own 缺失即视为噪声。 */
    @Test
    fun groupGamesSkipsSecondsWithoutOwnRow() {
        val t = sec(day1, 21)
        val rows = listOf(match("p1", t), match("p2", t))
        assertTrue(groupGames(day1, boundaryHour = 0, self, rows, noProfile).isEmpty())
    }

    /** 区间外的行被裁掉：以 dayBoundsEpoch 闭区间为准（含端点）。 */
    @Test
    fun groupGamesOnlyTakesRowsInsideDayBounds() {
        val (from, to) = dayBoundsEpoch(day1, boundaryHour = 4)
        val rows = listOf(
            match(self, from),          // 起端点：含
            match(self, to),            // 止端点：含
            match(self, to + 1),        // 越界一秒：排除
            match(self, sec(day2, 12)),
        )
        val groups = groupGames(day1, boundaryHour = 4, self, rows, noProfile)
        assertEquals(listOf(to, from), groups.map { it.playAt })
    }

    /** 分界 4 时，day1 的窗口 = day1 04:00 .. day2 03:59:59；凌晨 3 点的 own 局落上一游戏天。 */
    @Test
    fun groupGamesUsesBoundaryAwareDayBounds() {
        val t = sec(day1, 3)
        val rows = listOf(match(self, t), match("p1", t))
        assertTrue(groupGames(day1, boundaryHour = 4, self, rows, noProfile).isEmpty())
        val groups = groupGames(day1.minusDays(1), boundaryHour = 4, self, rows, noProfile)
        assertEquals(1, groups.size)
    }

    // ── weekdayLabel / prettyRaw ─────────────────────────────────

    @Test
    fun weekdayLabelMatchesDayOfWeek() {
        assertEquals("周五", weekdayLabel(LocalDate.of(2026, 4, 10)))
        assertEquals("周日", weekdayLabel(LocalDate.of(2026, 4, 12)))
    }

    @Test
    fun prettyRawFormatsJsonAndFallsBackToOriginal() {
        assertEquals("{\n    \"a\": 1\n}", prettyRaw("""{"a":1}"""))
        assertEquals("not json", prettyRaw("not json"))
        assertEquals("", prettyRaw(""))
    }
}
