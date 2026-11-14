package com.gimw.arco.data.sync

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [UploadMerger] 的合并（debounce）与串行语义。
 *
 * 🔴 刻意用 `runBlocking` + **真实**时钟：`UploadMerger` 的窗口跑在 `Dispatchers.IO` 上，
 *    `runTest` 的虚拟时间对它无效（虚拟时钟只推进测试调度器），用 `runTest` 断言会假绿。
 *
 * 🔴 槽按账号（key）分区（2026-11-14 P0-3）：同 key 互相合并/取消（debounce），
 *    不同 key 各自独立窗口互不取消——9/10/11 三个用例钉死这条（旧单槽实现会把 A 的
 *    待上行被 B 的 schedule 取消推迟，多账号来回切「分数迟迟不上榜」的机械原因）。
 */
class UploadMergerTest {

    @Before
    fun clearPending() = runBlocking {
        // 单例跨用例共享 ⇒ 每个用例先冲刷掉上一个残留的窗口，避免串味。
        UploadMerger.flushNow { }
    }

    @Test
    fun `1 debounce - five schedules inside one window execute exactly once`() = runBlocking {
        val window = 300L
        val runs = AtomicInteger()
        repeat(5) { UploadMerger.schedule("k", windowMs = window) { runs.incrementAndGet() } }
        delay(window + 800)
        assertEquals(1, runs.get())
    }

    @Test
    fun `2 debounce - each schedule restarts the window`() = runBlocking {
        val window = 200L
        val runs = AtomicInteger()
        UploadMerger.schedule("k", windowMs = window) { runs.incrementAndGet() }
        repeat(4) {
            delay(100)
            UploadMerger.schedule("k", windowMs = window) { runs.incrementAndGet() }
        }
        // 距最后一次 schedule 才过 100ms < 200ms ⇒ 一个都还没跑。
        delay(100)
        assertEquals(0, runs.get())
        delay(600)
        assertEquals(1, runs.get())
    }

    @Test
    fun `3 flushNow - runs immediately and cancels the pending window`() = runBlocking {
        val scheduled = AtomicInteger()
        val flushed = AtomicInteger()
        UploadMerger.schedule("k", windowMs = 30_000L) { scheduled.incrementAndGet() }
        assertTrue(UploadMerger.hasPending())
        UploadMerger.flushNow { flushed.incrementAndGet() }
        assertEquals(1, flushed.get())
        assertFalse(UploadMerger.hasPending())
        // 被冲刷掉的窗口不会在 30 秒后再冒出来。
        delay(400)
        assertEquals(0, scheduled.get())
        assertEquals(1, flushed.get())
    }

    @Test
    fun `4 serial - two flushes never overlap`() = runBlocking {
        val inFlight = AtomicInteger()
        val peak = AtomicInteger()
        val completed = AtomicInteger()

        suspend fun body() {
            val current = inFlight.incrementAndGet()
            peak.updateAndGet { if (it < current) current else it }
            delay(120)
            inFlight.decrementAndGet()
            completed.incrementAndGet()
        }

        coroutineScope {
            launch { UploadMerger.flushNow { body() } }
            launch { UploadMerger.flushNow { body() } }
        }
        assertEquals(1, peak.get())
        assertEquals(2, completed.get())
    }

    @Test
    fun `5 reentrant - schedule inside work does not deadlock`() = runBlocking {
        val first = AtomicInteger()
        val second = AtomicInteger()
        UploadMerger.schedule("k", windowMs = 20L) {
            first.incrementAndGet()
            UploadMerger.schedule("k", windowMs = 20L) { second.incrementAndGet() }
        }
        delay(600)
        assertEquals(1, first.get())
        assertEquals(1, second.get())
    }

    @Test
    fun `6 default window is the spec constant`() {
        assertEquals(10 * 60 * 1000L, com.gimw.arco.domain.sync.MERGE_UPLOAD_WINDOW_MS)
    }

    @Test
    fun `7 flushNow no-arg - runs the pending window work immediately and cancels the timer`() = runBlocking {
        val runs = AtomicInteger()
        UploadMerger.schedule("k", windowMs = 30_000L) { runs.incrementAndGet() }
        assertTrue(UploadMerger.hasPending())
        UploadMerger.flushNow()
        assertEquals(1, runs.get())
        assertFalse(UploadMerger.hasPending())
        // 窗口已取消：30 秒后不会二次执行。
        delay(400)
        assertEquals(1, runs.get())
    }

    @Test
    fun `8 flushNow no-arg - no pending is a no-op`() = runBlocking {
        UploadMerger.flushNow()
        assertFalse(UploadMerger.hasPending())
    }

    @Test
    fun `9 per-key slots - schedule for B does not cancel the pending of A`() = runBlocking {
        val a = AtomicInteger()
        val b = AtomicInteger()
        UploadMerger.schedule("A", windowMs = 200L) { a.incrementAndGet() }
        delay(100)
        // 旧单槽实现：这条会把 A 的窗口任务 cancel 掉 ⇒ a 恒 0（跨账号互吞）。
        UploadMerger.schedule("B", windowMs = 200L) { b.incrementAndGet() }
        delay(800)
        assertEquals(1, a.get())
        assertEquals(1, b.get())
    }

    @Test
    fun `10 flushNow keyed - flushes only that account, leaves the other pending`() = runBlocking {
        val a = AtomicInteger()
        val b = AtomicInteger()
        UploadMerger.schedule("A", windowMs = 30_000L) { a.incrementAndGet() }
        UploadMerger.schedule("B", windowMs = 30_000L) { b.incrementAndGet() }
        UploadMerger.flushNow("A")
        assertEquals(1, a.get())
        assertEquals(0, b.get())
        assertTrue(UploadMerger.hasPending())
        // 其余账号仍按自己的窗口执行。
        UploadMerger.flushNow()
        assertEquals(1, b.get())
        assertFalse(UploadMerger.hasPending())
    }

    @Test
    fun `11 flushNow no-arg - flushes every account's pending slot`() = runBlocking {
        val a = AtomicInteger()
        val b = AtomicInteger()
        val c = AtomicInteger()
        UploadMerger.schedule("A", windowMs = 30_000L) { a.incrementAndGet() }
        UploadMerger.schedule("B", windowMs = 30_000L) { b.incrementAndGet() }
        UploadMerger.schedule("C", windowMs = 30_000L) { c.incrementAndGet() }
        UploadMerger.flushNow()
        assertEquals(1, a.get())
        assertEquals(1, b.get())
        assertEquals(1, c.get())
        assertFalse(UploadMerger.hasPending())
    }

    @Test
    fun `12 same key schedules merge - different keys do not share the window`() = runBlocking {
        val window = 200L
        val runs = AtomicInteger()
        UploadMerger.schedule("A", windowMs = window) { runs.incrementAndGet() }
        delay(50)
        UploadMerger.schedule("B", windowMs = window) { runs.incrementAndGet() }
        delay(500)
        assertEquals(2, runs.get())
    }
}
