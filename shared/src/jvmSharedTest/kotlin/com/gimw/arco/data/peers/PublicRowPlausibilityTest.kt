package com.gimw.arco.data.peers

import com.gimw.arco.data.cloud.PublicGameRow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 公开行落库前的合理性闸（纯函数，不碰网络/DB）。
 *
 * 🔴 守的是「最近战绩」：读路径取该 uid 的 MAX(playAt)，一条未来行就能把它永久顶到「刚刚」。
 */
class PublicRowPlausibilityTest {

    /** 只填闸关心的两个字段，其余按「视图已瘦身」的 null 形状给。 */
    private fun row(uid: String, playAt: Long) = PublicGameRow(
        playAt = playAt,
        gameUid = uid,
        resultRaw = 1,
        nickname = null,
        avatarType = null,
        avatarThumbKey = null,
    )

    @Test
    fun nineDigitUid_withRecentPlayAt_isPlausible() {
        val now = 1_730_000_000L
        assertTrue(isPlausiblePublicRow(row("261958214", now - 60), now))
    }

    @Test
    fun uidWithinSixToTwelveDigits_isAccepted() {
        val now = 1_730_000_000L
        assertTrue("6 位下界", isPlausiblePublicRow(row("261958", now - 60), now))
        assertTrue("9 位（现网常见）", isPlausiblePublicRow(row("261958214", now - 60), now))
        assertTrue("12 位上界", isPlausiblePublicRow(row("261958214012", now - 60), now))
    }

    @Test
    fun uidOutsideSixToTwelveDigits_isRejected() {
        val now = 1_730_000_000L
        assertFalse("5 位", isPlausiblePublicRow(row("26195", now - 60), now))
        assertFalse("13 位", isPlausiblePublicRow(row("2619582140123", now - 60), now))
        assertFalse("空串", isPlausiblePublicRow(row("", now - 60), now))
    }

    @Test
    fun uidWithNonDigit_isRejected() {
        val now = 1_730_000_000L
        assertFalse("含字母", isPlausiblePublicRow(row("26195821a", now - 60), now))
        assertFalse("含符号", isPlausiblePublicRow(row("261-58214", now - 60), now))
        assertFalse("含空格", isPlausiblePublicRow(row("2619582 4", now - 60), now))
    }

    @Test
    fun playAtFarInTheFuture_isRejected() {
        val now = 1_730_000_000L
        assertFalse("now+2h", isPlausiblePublicRow(row("261958214", now + 7_200), now))
    }

    @Test
    fun playAtWithinOneHourAhead_isAccepted() {
        val now = 1_730_000_000L
        assertTrue("now+30min", isPlausiblePublicRow(row("261958214", now + 1_800), now))
        assertTrue("恰在 now+1h 边界", isPlausiblePublicRow(row("261958214", now + 3_600), now))
    }

    @Test
    fun playAtNotPositive_isRejected() {
        val now = 1_730_000_000L
        assertFalse("0", isPlausiblePublicRow(row("261958214", 0L), now))
        assertFalse("负数", isPlausiblePublicRow(row("261958214", -1L), now))
    }
}
