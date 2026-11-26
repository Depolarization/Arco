package com.gimw.arco.data.sync

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.ArcoConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上行批次时间闸的纯函数回归（2026-10-31 加固 B3b 的客户端配套）。
 * 事故形态：一份被手工改过的备份里混进一条未来时刻对局 ⇒ 服务端 RLS 整批拒收 ⇒
 * 该账号全部待传存量永久卡在云外（本地不丢，但再也传不上去）。
 */
class UploadPlausibilityTest {

    private val nowSec = 1_800_000_000L
    private val ceiling = nowSec + ArcoConstants.CLOUD_PLAY_AT_FUTURE_TOLERANCE_SEC

    private fun match(playAt: Long) = MatchEntity(
        gameUid = "261958214",
        playAt = playAt,
        kill = 3,
        death = 2,
        assist = 1,
        result = "胜",
        resultRaw = 1,
        schemaVersion = 1,
        syncedAt = nowSec * 1000,
        cloudSynced = false,
    )

    private fun partition(vararg playAts: Long) =
        partitionUploadableMatches(playAts.map(::match), nowSec)

    @Test
    fun `全部在窗口内 ⇒ 一条不剔`() {
        val (keep, dropped) = partition(nowSec - 90000, nowSec - 1, nowSec)
        assertEquals(3, keep.size)
        assertEquals(0, dropped)
    }

    @Test
    fun `边界——恰好 now+24h 放行（与服务端上界同口径）`() {
        val (keep, dropped) = partition(ceiling)
        assertEquals(listOf(ceiling), keep.map { it.playAt })
        assertEquals(0, dropped)
    }

    @Test
    fun `全批都在未来 ⇒ 一条不剔（本机时钟落后不能静默把账号钉在云外）`() {
        // 🔴 派单审查 HIGH：playAt 是官方服务端时刻，nowSec 是本机时钟。本机慢 24h 以上时
        //    全批都会越界，照剔会让 uploadNew 带着 level_stats/profile 返回 ok=true
        //    ⇒ 写成功回执 + 推进同步时间 + 21 天陈旧提醒永不触发 ⇒ 静默永久卡死。
        val (keep, dropped) = partition(ceiling + 1, ceiling + 90000)
        assertEquals(2, keep.size)
        assertEquals("客户端此时无权替服务端放行或拒收", 0, dropped)
    }

    @Test
    fun `毒丸只剔自己——同批其余行照常能传`() {
        val (keep, dropped) = partition(nowSec - 500, ceiling + 86400, nowSec - 100)
        assertEquals(listOf(nowSec - 500, nowSec - 100), keep.map { it.playAt })
        assertEquals(1, dropped)
    }

    @Test
    fun `历史数据不受影响（备份导入与长期未同步的旧行必须照常上行）`() {
        val (keep, dropped) = partition(1_000_000_000L, 1_200_000_000L)
        assertEquals(2, keep.size)
        assertEquals(0, dropped)
    }

    @Test
    fun `空批次不炸`() {
        val (keep, dropped) = partitionUploadableMatches(emptyList(), nowSec)
        assertTrue(keep.isEmpty())
        assertEquals(0, dropped)
    }
}
