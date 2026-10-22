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
        repeat(5) { UploadMerger.schedule(windowMs = window) { runs.incrementAndGet() } }
        delay(window + 800)
        assertEquals(1, runs.get())
    }

    @Test
    fun `2 debounce - each schedule restarts the window`() = runBlocking {
        val window = 200L
        val runs = AtomicInteger()
        UploadMerger.schedule(windowMs = window) { runs.incrementAndGet() }
        repeat(4) {
            delay(100)
            UploadMerger.schedule(windowMs = window) { runs.incrementAndGet() }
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
        UploadMerger.schedule(windowMs = 30_000L) { scheduled.incrementAndGet() }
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
        UploadMerger.schedule(windowMs = 20L) {
            first.incrementAndGet()
            UploadMerger.schedule(windowMs = 20L) { second.incrementAndGet() }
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
        UploadMerger.schedule(windowMs = 30_000L) { runs.incrementAndGet() }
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
}
