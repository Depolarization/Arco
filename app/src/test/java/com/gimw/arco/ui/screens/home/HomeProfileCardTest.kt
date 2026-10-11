// 首页个人信息卡的纯逻辑单测：官方累计时长的取整口径 + 三源拼装（资料 / level_stats 最新一行 / 派生分）。
package com.gimw.arco.ui.screens.home

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.rank.locate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class HomeProfileCardTest {

    // ------------------------------------------------------------------ 时长格式化

    @Test
    fun playTimeParts_overOneHour_floorsToWholeHours() {
        // 用户实测值：1,409,324 s = 391.48 h ⇒ 391 小时（向下取整，不进位）
        val parts = playTimePartsOf(1_409_324L)!!
        assertEquals(391L, parts.amount)
        assertEquals(true, parts.inHours)
    }

    @Test
    fun playTimeParts_hourBoundary_switchesUnitAtExactly3600s() {
        assertEquals(PlayTimeParts(1L, inHours = true), playTimePartsOf(3_600L))
        assertEquals(PlayTimeParts(59L, inHours = false), playTimePartsOf(3_599L))
        assertEquals(PlayTimeParts(1L, inHours = false), playTimePartsOf(60L))
    }

    @Test
    fun playTimeParts_belowOneMinute_andZero_showAsZeroMinutes() {
        assertEquals(PlayTimeParts(0L, inHours = false), playTimePartsOf(59L))
        assertEquals(PlayTimeParts(0L, inHours = false), playTimePartsOf(0L))
    }

    @Test
    fun playTimeParts_null_staysNullSoUiShowsDash() {
        assertNull(playTimePartsOf(null))
    }

    @Test
    fun playTimeParts_negative_clampsToZeroInsteadOfInventing() {
        val parts = playTimePartsOf(-5_000L)!!
        assertEquals(0L, parts.amount)
        assertFalse(parts.inHours)
    }

    // ------------------------------------------------------------------ 三源拼装

    @Test
    fun buildProfileCard_withoutAnyData_leavesEveryFieldNull() {
        val card = buildProfileCard("261958214", null, null, null)
        assertNull(card.nickname)
        assertNull(card.totalPlaySeconds)
        assertNull(card.officialMatchCount)
        assertNull(card.tierScore)
        assertNull(card.rank)
    }

    @Test
    fun buildProfileCard_blankNickname_isTreatedAsMissing() {
        val card = buildProfileCard("1", profile(nickname = ""), null, null)
        assertNull(card.nickname)
    }

    @Test
    fun buildProfileCard_officialCounts_comeFromLatestLevelStatRow() {
        val stat = LevelStatEntity(
            gameUid = "1",
            capturedAt = 2_000L,
            totalPlaySeconds = 1_409_324L,
            lastPlayAt = 1_999L,
            officialTotalMatches = null,
            isFavorited = true,
            officialPlayedCnt = 3_678L,
        )
        val card = buildProfileCard("1", profile("阿柯"), stat, 1_150L)
        assertEquals(1_409_324L, card.totalPlaySeconds)
        assertEquals("3678 局的官方口径 = full/info played_cnt", 3_678L, card.officialMatchCount)
        assertEquals(locate(1_150L), card.rank)
    }

    private fun profile(nickname: String?) = ProfileEntity(
        gameUid = "1",
        nickname = nickname,
        avatarType = 900001,
        avatarFullKey = null,
        avatarThumbKey = "thumb",
        fetchedAt = 1L,
    )
}
