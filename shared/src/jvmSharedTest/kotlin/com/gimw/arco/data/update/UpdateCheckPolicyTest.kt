package com.gimw.arco.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T36 §5.6：自动检查失败的「回前台补查」节流（纯函数，AppGate.onHostResumed 的判定核心）。 */
class UpdateCheckPolicyTest {

    @Test
    fun `no failure recorded means never retry`() {
        // 没失败过（或上次成功已把失败时刻清零）⇒ 绝不补查。
        assertFalse(UpdateCheckPolicy.shouldAutoRetry(lastAutoFailAtMs = 0L, nowMs = 100_000L, retryCount = 0))
    }

    @Test
    fun `too soon after failure means no retry`() {
        assertFalse(
            UpdateCheckPolicy.shouldAutoRetry(
                lastAutoFailAtMs = 100_000L,
                nowMs = 100_000L + UpdateCheckPolicy.AUTO_RETRY_MIN_INTERVAL_MS - 1,
                retryCount = 0,
            ),
        )
    }

    @Test
    fun `after interval and within budget means retry`() {
        assertTrue(
            UpdateCheckPolicy.shouldAutoRetry(
                lastAutoFailAtMs = 100_000L,
                nowMs = 100_000L + UpdateCheckPolicy.AUTO_RETRY_MIN_INTERVAL_MS,
                retryCount = UpdateCheckPolicy.AUTO_RETRY_MAX_PER_PROCESS - 1,
            ),
        )
    }

    @Test
    fun `budget exhausted means no retry`() {
        // 同进程最多 3 次，防「回前台→失败→再回前台」的循环请求。
        assertFalse(
            UpdateCheckPolicy.shouldAutoRetry(
                lastAutoFailAtMs = 100_000L,
                nowMs = 100_000L + UpdateCheckPolicy.AUTO_RETRY_MIN_INTERVAL_MS,
                retryCount = UpdateCheckPolicy.AUTO_RETRY_MAX_PER_PROCESS,
            ),
        )
    }
}
