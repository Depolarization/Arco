package com.gimw.arco.ui.screens.rank

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.stats.MatchResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 段位页契约单测（T11e）：0 场空态 + 「最长连胜」窗口口径（与首页总览同口径）。
 * 时刻一律走 Asia/Shanghai 换算 epoch，本机默认时区不参与。
 */
class RankContractTest {

    private val uid = "100000001"

    private fun sec(day: LocalDate, hour: Int, minute: Int = 0): Long =
        day.atTime(hour, minute).atZone(ArcoConstants.ZONE).toEpochSecond()

    private fun match(playAt: Long, result: String?): MatchEntity = MatchEntity(
        gameUid = uid,
        levelId = ArcoConstants.LEVEL_ID,
        playAt = playAt,
        kill = 1,
        death = 1,
        assist = 1,
        result = result,
        resultRaw = null,
        rawKv = "",
        schemaVersion = ArcoConstants.MAPPING_SCHEMA_VERSION,
        syncedAt = 0L,
        cloudSynced = true,
    )

    /** 分界 4：窗口「近 7 天」= 10-04 04:00 ~ 10-10 次日 03:59:59（此处用 10-04..10-10 的 TimeWindow）。 */
    private val window = TimeWindow(LocalDate.of(2026, 10, 4), LocalDate.of(2026, 10, 10), boundaryHour = 4)

    private fun state(matches: List<MatchEntity>, ignoreFinished: Boolean) = buildRankUiState(
        tierScores = emptyList(),
        seasons = emptyList(),
        matches = matches,
        seasonLeftSeconds = null,
        window = window,
        ignoreFinished = ignoreFinished,
    )

    // ── 0 场空态（事项 3：无空态账号可实测，用纯函数证明代码路径） ────────────

    /** 无逐局记录、无补录 ⇒ hasRecord=false（UI 落「尚无游玩记录」空态）。 */
    @Test
    fun emptyAccountHasNoRecord() {
        val s = state(emptyList(), ignoreFinished = true)
        assertTrue(s.ready)
        assertFalse(s.hasRecord)
        assertNull(s.longestWinStreak)
        assertNull(s.hero)
        assertTrue(s.history.isEmpty())
    }

    // ── 「最长连胜」= 首页总览同口径（窗口 + 忽略完成局开关） ─────────────────

    /** 窗口外的 5 连胜不计入：窗口内 3 连胜才是结果（证明按窗口过滤，而非全量）。 */
    @Test
    fun streakCountsOnlyInsideWindow() {
        val outside = listOf(
            match(sec(LocalDate.of(2026, 10, 1), 20), MatchResults.WIN),
            match(sec(LocalDate.of(2026, 10, 1), 21), MatchResults.WIN),
            match(sec(LocalDate.of(2026, 10, 1), 22), MatchResults.WIN),
            match(sec(LocalDate.of(2026, 10, 2), 20), MatchResults.WIN),
            match(sec(LocalDate.of(2026, 10, 2), 21), MatchResults.WIN),
        )
        val inside = listOf(
            match(sec(LocalDate.of(2026, 10, 5), 20), MatchResults.WIN),
            match(sec(LocalDate.of(2026, 10, 5), 21), MatchResults.WIN),
            match(sec(LocalDate.of(2026, 10, 5), 22), MatchResults.WIN),
        )
        assertEquals(3, state(outside + inside, ignoreFinished = true).longestWinStreak)
    }

    /** 忽略完成局开关：ON 时 FINISHED 被滤掉（连胜延续=3）；OFF 时 FINISHED 中断连段（=2）。 */
    @Test
    fun ignoreFinishedToggleControlsStreak() {
        val matches = listOf(
            match(sec(LocalDate.of(2026, 10, 5), 20), MatchResults.WIN),
            match(sec(LocalDate.of(2026, 10, 5), 21), MatchResults.FINISHED),
            match(sec(LocalDate.of(2026, 10, 5), 22), MatchResults.WIN),
            match(sec(LocalDate.of(2026, 10, 5), 23), MatchResults.WIN),
        )
        assertEquals(3, state(matches, ignoreFinished = true).longestWinStreak)
        assertEquals(2, state(matches, ignoreFinished = false).longestWinStreak)
    }

    /** 窗口内无胜负局（只有完成/未完成）⇒ null（UI 落「—」，与首页一致）。 */
    @Test
    fun noDecidedInWindowYieldsNull() {
        val matches = listOf(
            match(sec(LocalDate.of(2026, 10, 5), 20), MatchResults.FINISHED),
            match(sec(LocalDate.of(2026, 10, 5), 21), MatchResults.UNFINISHED),
        )
        assertNull(state(matches, ignoreFinished = true).longestWinStreak)
    }
}
