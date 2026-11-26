package com.gimw.arco.ui.screens.records

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.stats.MatchResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 名次榜详情同玩索引（2026-10-28）：跨天行也必须取到同玩者。
 * 旧实现只从选中天的 groups 取 ⇒ 名次榜跨天行的详情框恒为空列表。
 * 本测试固定 peersByPlayAt 的判据：精确秒聚合、**只排除当前活跃 uid**（账号池不参与）、
 * 资料缺失置 null。
 */
class PeersByPlayAtTest {

    private val day1Sec = 1_760_000_000L
    private val day2Sec = day1Sec + 86_400L

    private fun row(uid: String, playAt: Long, result: String = MatchResults.WIN) = MatchEntity(
        gameUid = uid,
        playAt = playAt,
        kill = null,
        death = null,
        assist = null,
        result = result,
        resultRaw = null,
        schemaVersion = 2,
        syncedAt = 0L,
        cloudSynced = true,
    )

    private fun profile(uid: String, nickname: String?) = ProfileEntity(
        gameUid = uid,
        nickname = nickname,
        avatarType = 1,
        avatarFullKey = "full/$uid",
        avatarThumbKey = "thumb/$uid",
        fetchedAt = 0L,
    )

    @Test
    fun crossDayRows_allIndexedByExactSecond() {
        val map = peersByPlayAt(
            allRowsDesc = listOf(
                row(SELF, day2Sec),
                row(STRANGER, day2Sec),
                row(SELF, day1Sec),
                row(STRANGER, day1Sec),
                row(STRANGER, day1Sec + 1),
            ),
            selfUid = SELF,
            profileOf = { null },
        )
        // 两天都在索引里（不随选中天裁剪）——旧实现只可能拿到选中天那一天的 peers。
        assertEquals(listOf(STRANGER), map[day2Sec]?.map { it.gameUid })
        assertEquals(listOf(STRANGER), map[day1Sec]?.map { it.gameUid })
        // 精确秒聚合：晚 1 秒的别人的局是独立条目。
        assertEquals(listOf(STRANGER), map[day1Sec + 1]?.map { it.gameUid })
    }

    @Test
    fun otherLocalAccount_onSameSecond_isACoPlayer_currentUidNeverIs() {
        // 2026-10-28 用户纠正：同玩只看 play_at 同秒（公开数据）。本机另一个账号
        // （含已主动登出的）同秒有局 ⇒ 照常是同玩者；旧口径按 selfUids 排掉是错的。
        val map = peersByPlayAt(
            allRowsDesc = listOf(
                row(SELF, day1Sec),
                row(OTHER_ACCOUNT, day1Sec),
                row(STRANGER, day1Sec),
            ),
            selfUid = SELF,
            profileOf = { null },
        )
        assertEquals(setOf(OTHER_ACCOUNT, STRANGER), map.getValue(day1Sec).map { it.gameUid }.toSet())
    }

    @Test
    fun profilesAreInjected_missingProfileGivesNullFields() {
        val map = peersByPlayAt(
            allRowsDesc = listOf(row(SELF, day1Sec), row(STRANGER, day1Sec), row(UNKNOWN, day1Sec)),
            selfUid = SELF,
            profileOf = { uid -> if (uid == STRANGER) profile(STRANGER, "路人甲") else null },
        )
        val stranger = map.getValue(day1Sec).first { it.gameUid == STRANGER }
        assertEquals("路人甲", stranger.nickname)
        assertEquals("thumb/$STRANGER", stranger.avatarThumbKey)
        val unknown = map.getValue(day1Sec).first { it.gameUid == UNKNOWN }
        assertNull(unknown.nickname)
        assertNull(unknown.avatarType)
        assertNull(unknown.avatarThumbKey)
    }

    @Test
    fun ownRowOnlySecond_hasNoEntry_lookupFallsBackToEmpty() {
        val map = peersByPlayAt(
            allRowsDesc = listOf(row(SELF, day1Sec)),
            selfUid = SELF,
            profileOf = { null },
        )
        assertTrue(map.isEmpty())
        assertEquals(emptyList<PeerPlayer>(), map[day1Sec].orEmpty())
    }

    private companion object {
        const val SELF = "261958214"
        const val OTHER_ACCOUNT = "261958215"
        const val STRANGER = "888"
        const val UNKNOWN = "999"
    }
}
