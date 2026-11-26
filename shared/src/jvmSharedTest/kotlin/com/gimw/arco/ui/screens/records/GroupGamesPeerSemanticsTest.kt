package com.gimw.arco.ui.screens.records

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.stats.MatchResults
import com.gimw.arco.domain.time.dayBoundsEpoch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 同玩者判据（2026-10-28 用户纠正）：同玩 = 同一 play_at 秒双方各有一局，
 * 这是**公开数据**，与多账号系统没有必然关系。读路径只排除**当前活跃 uid**：
 *  - 本机其他曾登录/已主动登出的账号，同秒有局 ⇒ 必须作为同玩者出现
 *    （登录过某人 ≠ 与他始终同玩；登出只让他从多账户系统不可见）；
 *  - 当前 uid 自己的行永远是 own，绝不进 peers。
 *
 * 旧口径（按 selfUids 排除本机全部账号）会把同秒真同玩过的另一个自己账号整行抹掉，
 * 本地实证两个真实账号恰有 1 局同秒对局被隐藏。
 */
class GroupGamesPeerSemanticsTest {

    private val day = LocalDate.of(2026, 10, 20)
    private val playAt: Long = dayBoundsEpoch(day, boundaryHour = 0).first

    private fun row(uid: String, result: String? = MatchResults.WIN) = MatchEntity(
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

    private fun groups() = groupGames(
        selectedDay = day,
        boundaryHour = 0,
        selfUid = SELF,
        allRowsDesc = listOf(row(SELF), row(OTHER_ACCOUNT), row(STRANGER)),
        profileOf = { null },
    )

    @Test
    fun otherLocalAccount_onSameSecond_isACoPlayer() {
        val group = groups().single()
        assertEquals(SELF, group.own.gameUid)
        assertEquals(setOf(OTHER_ACCOUNT, STRANGER), group.peers.map { it.gameUid }.toSet())
    }

    @Test
    fun currentUid_neverLeaksIntoPeers() {
        val group = groups().single()
        assertTrue(group.peers.none { it.gameUid == SELF })
    }

    @Test
    fun secondWithoutOwnRow_producesNoGroup() {
        val otherPlayAt = playAt + 1
        val out = groupGames(
            selectedDay = day,
            boundaryHour = 0,
            selfUid = SELF,
            allRowsDesc = listOf(row(STRANGER).copy(playAt = otherPlayAt)),
            profileOf = { null },
        )
        assertTrue(out.isEmpty())
    }

    private companion object {
        const val SELF = "261958214"
        const val OTHER_ACCOUNT = "261958215"
        const val STRANGER = "888"
    }
}
