package com.gimw.arco.data.peers

import com.gimw.arco.domain.time.dayBoundsEpoch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** [PeerDataCoordinator]（账号级补拉调度）语义单测：绑定 / TTL / 单飞 / 失败不推进 / 按天。 */
class PeerDataCoordinatorTest {

    private data class Pull(
        val selfUid: String,
        val pool: Set<String>,
        val fromSec: Long,
        val toSec: Long,
        val limit: Int,
    )

    private class Fixture(
        var earliest: Long? = 1_000L,
        var pullResult: Boolean = true,
        var now: Long = 100_000_000L,
        // ── P0-4 对话框自愈（ensurePeerFresh）──
        var maxPlayAt: Long? = null,
        var peerPullResult: Boolean = true,
        var scoreResult: Long? = null,
        var scoreThrow: Boolean = false,
        var enabled: Boolean = true,
    ) {
        val pulls = mutableListOf<Pull>()
        val backfilled = mutableMapOf<String, Long>()
        var gate: CompletableDeferred<Unit>? = null
        val started = CompletableDeferred<Unit>()

        val peerPulls = mutableListOf<PeerPull>()

        val coordinator = PeerDataCoordinator(
            pull = { selfUid, pool, fromSec, toSec, limit ->
                pulls += Pull(selfUid, pool, fromSec, toSec, limit)
                started.complete(Unit)
                gate?.await()
                pullResult
            },
            earliestPlayAt = { earliest },
            lastBackfillAt = { backfilled[it] },
            markBackfilled = { uid, at -> backfilled[uid] = at },
            nowMs = { now },
            peerPull = { selfUid, peerUid, fromSec, limit ->
                peerPulls += PeerPull(selfUid, peerUid, fromSec, limit)
                started.complete(Unit)
                gate?.await()
                peerPullResult
            },
            maxPlayAtSec = { maxPlayAt },
            scorePull = { _, _, _ ->
                if (scoreThrow) throw java.io.IOException("boom")
                scoreResult
            },
            cloudEnabled = { enabled },
        )
    }

    private data class PeerPull(
        val selfUid: String,
        val peerUid: String,
        val fromSec: Long?,
        val limit: Int,
    )

    @Test
    fun `未绑定时一律 no-op 不拉取`() = runBlocking {
        val f = Fixture()
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensureFullHistory())
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensureDay(LocalDate.of(2026, 10, 27), 2))
        assertTrue(f.pulls.isEmpty())
    }

    @Test
    fun `本人还没有对局时 no-op`() = runBlocking {
        val f = Fixture(earliest = null)
        f.coordinator.bind("100", setOf("200"))
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensureFullHistory())
        assertTrue(f.pulls.isEmpty())
    }

    @Test
    fun `成功一次后推进 TTL 且池并入自己`() = runBlocking {
        val f = Fixture(earliest = 1_000L, now = 100_000_000L)
        f.coordinator.bind("100", setOf("200"))
        assertEquals(PeerPullOutcome.Success, f.coordinator.ensureFullHistory())
        val pull = f.pulls.single()
        assertEquals("100", pull.selfUid)
        assertEquals(setOf("100", "200"), pull.pool)
        assertEquals(1_000L, pull.fromSec)
        assertEquals(100_000_000L / 1000L, pull.toSec)
        assertEquals(100, pull.limit)
        assertEquals(100_000_000L, f.backfilled["100"])
        // TTL 内再触发 = no-op
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensureFullHistory())
        assertEquals(1, f.pulls.size)
    }

    @Test
    fun `失败不推进 TTL 下次重试`() = runBlocking {
        val f = Fixture(pullResult = false)
        f.coordinator.bind("100", emptySet())
        assertEquals(PeerPullOutcome.Failed, f.coordinator.ensureFullHistory())
        assertNull(f.backfilled["100"])
        // 下一轮（比如用户重新进页面）立刻重试，不等 24h
        f.pullResult = true
        assertEquals(PeerPullOutcome.Success, f.coordinator.ensureFullHistory())
        assertEquals(2, f.pulls.size)
    }

    @Test
    fun `TTL 到期后重新拉取`() = runBlocking {
        val f = Fixture(now = 100_000_000L)
        f.coordinator.bind("100", emptySet())
        f.coordinator.ensureFullHistory()
        f.now += 24L * 60L * 60L * 1000L + 1L
        assertEquals(PeerPullOutcome.Success, f.coordinator.ensureFullHistory())
        assertEquals(2, f.pulls.size)
    }

    @Test
    fun `同账号并发触发只跑一轮`() = runBlocking {
        val f = Fixture()
        f.gate = CompletableDeferred()
        f.coordinator.bind("100", emptySet())
        var first = PeerPullOutcome.NoOp
        val job = launch { first = f.coordinator.ensureFullHistory() }
        f.started.await()
        // 首轮还在飞行中 ⇒ 第二次直接 no-op，不叠请求
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensureFullHistory())
        f.gate?.complete(Unit)
        job.join()
        assertEquals(PeerPullOutcome.Success, first)
        assertEquals(1, f.pulls.size)
    }

    @Test
    fun `按天补拉用当天边界 同天单飞 不同天可并行`() = runBlocking {
        val f = Fixture()
        f.gate = CompletableDeferred()
        f.coordinator.bind("100", emptySet())
        val day = LocalDate.of(2026, 10, 27)
        val other = LocalDate.of(2026, 10, 26)
        val expected = dayBoundsEpoch(day, 4)
        val job = launch { f.coordinator.ensureDay(day, 4) }
        f.started.await()
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensureDay(day, 4))
        // 换一天 = 另一个键，允许并行发起
        val otherJob = launch { f.coordinator.ensureDay(other, 4) }
        f.gate?.complete(Unit)
        job.join()
        otherJob.join()
        val sameDay = f.pulls.filter { it.fromSec == expected.first && it.toSec == expected.second }
        assertEquals(1, sameDay.size)
        assertEquals(20, sameDay.single().limit)
        assertEquals(2, f.pulls.size)
    }

    @Test
    fun `空白 selfUid 的绑定被忽略`() = runBlocking {
        val f = Fixture()
        f.coordinator.bind("  ", setOf("200"))
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensureFullHistory())
        assertTrue(f.pulls.isEmpty())
    }

    @Test
    fun `换账号后按新 uid 与其自己的 TTL 记账`() = runBlocking {
        val f = Fixture()
        f.coordinator.bind("100", emptySet())
        f.coordinator.ensureFullHistory()
        f.coordinator.bind("300", setOf("100"))
        assertEquals(PeerPullOutcome.Success, f.coordinator.ensureFullHistory())
        val second = f.pulls.last()
        assertEquals("300", second.selfUid)
        assertEquals(setOf("100", "300"), second.pool)
        assertEquals(100_000_000L, f.backfilled["300"])
        // 账号 100 的 TTL 独立：切回来仍在 TTL 内
        f.coordinator.bind("100", emptySet())
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensureFullHistory())
    }

    @Test
    fun `取消异常必须上抛 且 in-flight 标记仍被释放`() = runBlocking {
        var attempts = 0
        val coordinator = PeerDataCoordinator(
            pull = { _, _, _, _, _ ->
                attempts++
                throw kotlinx.coroutines.CancellationException("account switched")
            },
            earliestPlayAt = { 1L },
            lastBackfillAt = { null },
            markBackfilled = { _, _ -> },
            nowMs = { 10L },
        )
        coordinator.bind("100", emptySet())
        var thrown = 0
        repeat(2) {
            try {
                coordinator.ensureFullHistory()
            } catch (e: kotlinx.coroutines.CancellationException) {
                thrown++
            }
        }
        // 第一次取消；第二次仍进入 pull（不是被残留的 in-flight 标记挡成 NoOp）
        assertEquals(2, thrown)
        assertEquals(2, attempts)
    }

    // ------------------------------------------------------------------ 对话框自愈（P0-4，2026-11-14）

    private fun fresh(f: Fixture, uid: String = "999", season: String? = "7.2"): PeerFreshResult =
        runBlocking { f.coordinator.ensurePeerFresh(uid, season) }

    @Test
    fun `ensurePeerFresh 未绑定 no-op`() = runBlocking {
        val f = Fixture()
        assertEquals(PeerFreshResult(PeerPullOutcome.NoOp, PeerScoreOutcome.Skipped), fresh(f))
        assertTrue(f.peerPulls.isEmpty())
    }

    @Test
    fun `ensurePeerFresh 池内账号含自己 整单 no-op`() = runBlocking {
        val f = Fixture()
        f.coordinator.bind("100", setOf("200", "300"))
        for (uid in listOf("100", "200", "300")) {
            assertEquals(PeerFreshResult(PeerPullOutcome.NoOp, PeerScoreOutcome.Skipped), fresh(f, uid))
        }
        assertTrue(f.peerPulls.isEmpty())
    }

    @Test
    fun `ensurePeerFresh 闸关 no-op`() = runBlocking {
        val f = Fixture(enabled = false)
        f.coordinator.bind("100", emptySet())
        assertEquals(PeerFreshResult(PeerPullOutcome.NoOp, PeerScoreOutcome.Skipped), fresh(f))
        assertTrue(f.peerPulls.isEmpty())
    }

    @Test
    fun `ensurePeerFresh 有水位走增量 无水位传 null 首拉`() = runBlocking {
        val f = Fixture(maxPlayAt = 1_730_000_000L)
        f.coordinator.bind("100", emptySet())
        fresh(f, "999")
        assertEquals(1_730_000_000L, f.peerPulls.single().fromSec)

        val f2 = Fixture(maxPlayAt = null)
        f2.coordinator.bind("100", emptySet())
        fresh(f2, "999")
        assertEquals(null, f2.peerPulls.single().fromSec)
    }

    @Test
    fun `ensurePeerFresh 成功推进节流钟 失败不推进`() = runBlocking {
        val f = Fixture(peerPullResult = false)
        f.coordinator.bind("100", emptySet())
        assertEquals(PeerPullOutcome.Failed, fresh(f).matches)
        // 失败不推进 ⇒ 立刻重试可达
        f.peerPullResult = true
        assertEquals(PeerPullOutcome.Success, fresh(f).matches)
        assertEquals(2, f.peerPulls.size)
        // 成功推进 ⇒ 窗口内 no-op
        f.now += 10L * 60L * 1000L - 1L
        assertEquals(PeerPullOutcome.NoOp, fresh(f).matches)
        // 窗口外放行
        f.now += 2L * 60L * 1000L
        assertEquals(PeerPullOutcome.Success, fresh(f).matches)
        assertEquals(3, f.peerPulls.size)
    }

    @Test
    fun `ensurePeerFresh seasonKey 为空 榜分 Skipped`() = runBlocking {
        val f = Fixture()
        f.coordinator.bind("100", emptySet())
        val result = fresh(f, season = null)
        assertEquals(PeerScoreOutcome.Skipped, result.score)
    }

    @Test
    fun `ensurePeerFresh 榜分三态`() = runBlocking {
        // 在榜：Fresh(值)
        val f1 = Fixture(scoreResult = 3700L)
        f1.coordinator.bind("100", emptySet())
        assertEquals(PeerScoreOutcome.Fresh(3700L), fresh(f1).score)
        // 不在榜/已隐藏：Fresh(null) ⇒ 显示层隐藏分数行
        val f2 = Fixture(scoreResult = null)
        f2.coordinator.bind("100", emptySet())
        assertEquals(PeerScoreOutcome.Fresh(null), fresh(f2).score)
        // 拉取异常：Failed ⇒ 显示层回退缓存
        val f3 = Fixture(scoreThrow = true)
        f3.coordinator.bind("100", emptySet())
        assertEquals(PeerScoreOutcome.Failed, fresh(f3).score)
    }

    @Test
    fun `ensurePeerFresh 同 peer 单飞`() = runBlocking {
        val f = Fixture()
        f.gate = CompletableDeferred()
        f.coordinator.bind("100", emptySet())
        var first: PeerFreshResult? = null
        val job = launch { first = f.coordinator.ensurePeerFresh("999", "7.2") }
        f.started.await()
        // 首轮在飞 ⇒ 同 peer 第二次直接 no-op，不叠请求
        assertEquals(PeerPullOutcome.NoOp, f.coordinator.ensurePeerFresh("999", "7.2").matches)
        f.gate?.complete(Unit)
        job.join()
        assertEquals(PeerPullOutcome.Success, first?.matches)
        assertEquals(1, f.peerPulls.size)
    }
}
