package com.gimw.arco.data.keepalive

import com.gimw.arco.data.sync.SyncOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class KeepAliveRunnerTest {

    @Test
    fun `sync throws RuntimeException - runner swallows`() = runTest {
        var thrown = false
        KeepAliveRunner.run {
            thrown = true
            throw RuntimeException("boom")
        }
        assertEquals(true, thrown)
    }

    @Test
    fun `normal call executes once`() = runTest {
        var count = 0
        KeepAliveRunner.run {
            count++
            SyncOutcome.Throttled
        }
        assertEquals(1, count)
    }

    @Test
    fun `sync throws CancellationException - runner rethrows`() = runTest {
        try {
            KeepAliveRunner.run {
                throw CancellationException("cancelled")
            }
            fail("Expected CancellationException to be rethrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }
}
