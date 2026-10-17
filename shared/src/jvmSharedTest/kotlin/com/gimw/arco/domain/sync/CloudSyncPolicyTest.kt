package com.gimw.arco.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncPolicyTest {

    private val day = CLOUD_DAY_MS
    private val now = 1_700_000_000_000L

    // ── 「永不」档：最高优先级，force 也不得绕过 ──

    @Test
    fun `1 never - idle sync is skipped`() {
        assertFalse(shouldSyncCloud(CloudSyncInterval.NEVER, null, now, force = false))
    }

    @Test
    fun `2 never - force does NOT bypass`() {
        assertFalse(shouldSyncCloud(CloudSyncInterval.NEVER, null, now, force = true))
    }

    @Test
    fun `3 never - overdue does NOT bypass`() {
        assertFalse(shouldSyncCloud(CloudSyncInterval.NEVER, now - 365 * day, now, force = false))
    }

    // ── 首次：新账号 / 新设备必须同步（规格 §5.6）──

    @Test
    fun `4 first run - lastAt null syncs`() {
        assertTrue(shouldSyncCloud(CloudSyncInterval.DEFAULT, null, now, force = false))
    }

    @Test
    fun `5 first run - applies to every non never tier`() {
        for (days in listOf(3, 7, 20)) {
            assertTrue(shouldSyncCloud(days, null, now, force = false))
        }
    }

    // ── 边界：恰好到期（>=）与差一分钟（<）──

    @Test
    fun `6 exactly 7 days - due`() {
        assertTrue(shouldSyncCloud(7, now - 7 * day, now, force = false))
    }

    @Test
    fun `7 one minute short of 7 days - not due`() {
        assertFalse(shouldSyncCloud(7, now - 7 * day + 60_000L, now, force = false))
    }

    @Test
    fun `8 one ms past 7 days - due`() {
        assertTrue(shouldSyncCloud(7, now - 7 * day - 1L, now, force = false))
    }

    @Test
    fun `9 tier 3 days boundaries`() {
        assertFalse(shouldSyncCloud(3, now - 2 * day, now, force = false))
        assertTrue(shouldSyncCloud(3, now - 3 * day, now, force = false))
    }

    @Test
    fun `10 tier 20 days boundaries`() {
        assertFalse(shouldSyncCloud(20, now - 19 * day, now, force = false))
        assertTrue(shouldSyncCloud(20, now - 20 * day, now, force = false))
    }

    // ── force：手动立即同步 ──

    @Test
    fun `11 force syncs even when not due`() {
        assertTrue(shouldSyncCloud(20, now - 60_000L, now, force = true))
    }

    @Test
    fun `12 force is a no op difference when already due`() {
        assertTrue(shouldSyncCloud(7, now - 30 * day, now, force = true))
    }

    // ── 墙钟回拨：不能让云端此后永久停摆 ──

    @Test
    fun `13 clock rolled back - lastAt in the future syncs`() {
        assertTrue(shouldSyncCloud(7, now + 3 * day, now, force = false))
    }

    @Test
    fun `14 same instant - not due`() {
        assertFalse(shouldSyncCloud(7, now, now, force = false))
    }

    // ── 时区无关：判据只做 epoch 减法，不做墙上时间换算 ──

    @Test
    fun `15 timezone independent - same elapsed gives same verdict`() {
        // 同一个 6 天零 23 小时的间隔，换到另一个绝对时刻结论必须一致（都是未到期）。
        val otherNow = 1_600_000_000_000L
        val elapsed = 6 * day + 23 * 60 * 60 * 1000L
        assertFalse(shouldSyncCloud(7, now - elapsed, now, force = false))
        assertFalse(shouldSyncCloud(7, otherNow - elapsed, otherNow, force = false))
        assertTrue(shouldSyncCloud(7, now - 7 * day, now, force = false))
        assertTrue(shouldSyncCloud(7, otherNow - 7 * day, otherNow, force = false))
    }

    // ── 常量与开关判据 ──

    @Test
    fun `16 interval options and default`() {
        // 2026-10-17 用户裁决：去掉 20 天档、新增 1 天档 ⇒ 顺序为 1 / 3 / 7 / 永不
        assertEquals(listOf(1, 3, 7, 0), CloudSyncInterval.OPTIONS)
        assertEquals(7, CloudSyncInterval.DEFAULT)
    }

    /** 存量归一：已下线的 20 天（以及任何越界值）必须回落到默认档，否则分段控件会一个都不高亮。 */
    @Test
    fun `16b normalizeIntervalDays falls back for retired tiers`() {
        assertEquals(1, CloudSyncInterval.normalizeIntervalDays(1))
        assertEquals(3, CloudSyncInterval.normalizeIntervalDays(3))
        assertEquals(7, CloudSyncInterval.normalizeIntervalDays(7))
        assertEquals(0, CloudSyncInterval.normalizeIntervalDays(0))
        @Suppress("DEPRECATION")
        assertEquals(CloudSyncInterval.DEFAULT, CloudSyncInterval.normalizeIntervalDays(CloudSyncInterval.TWENTY_DAYS))
        assertEquals(CloudSyncInterval.DEFAULT, CloudSyncInterval.normalizeIntervalDays(999))
        assertEquals(CloudSyncInterval.DEFAULT, CloudSyncInterval.normalizeIntervalDays(-5))
    }

    @Test
    fun `17 isEnabled - never is off every other tier is on`() {
        assertFalse(CloudSyncInterval.isEnabled(CloudSyncInterval.NEVER))
        assertFalse(CloudSyncInterval.isEnabled(-1))   // 异常值按「永不」处理
        assertTrue(CloudSyncInterval.isEnabled(3))
        assertTrue(CloudSyncInterval.isEnabled(7))
        assertTrue(CloudSyncInterval.isEnabled(20))
    }

    // ── 手动「立即同步」1 小时节流（只挡云上行，不改上面的档位判定）──

    private val hour = MANUAL_CLOUD_SYNC_THROTTLE_MS

    @Test
    fun `18 manual - just succeeded is throttled`() {
        assertFalse(shouldAllowManualCloudSync(7, now - 1_000L, now))
        assertFalse(shouldAllowManualCloudSync(7, now - hour + 1L, now))
    }

    @Test
    fun `19 manual - one hour elapsed is allowed again`() {
        assertTrue(shouldAllowManualCloudSync(7, now - hour, now))
        assertTrue(shouldAllowManualCloudSync(7, now - hour - 1L, now))
    }

    @Test
    fun `20 manual - long ago is allowed`() {
        assertTrue(shouldAllowManualCloudSync(3, now - 5 * day, now))
    }

    @Test
    fun `21 manual - never tier is not allowed even with no history`() {
        assertFalse(shouldAllowManualCloudSync(CloudSyncInterval.NEVER, null, now))
        assertFalse(shouldAllowManualCloudSync(CloudSyncInterval.NEVER, now - 10 * hour, now))
    }

    @Test
    fun `22 manual - never synced account is not blocked by throttle`() {
        // 首登/新账号必须能立刻上行，节流不能把第一次备份挡死。
        for (days in listOf(3, 7, 20)) {
            assertTrue(shouldAllowManualCloudSync(days, null, now))
        }
    }

    @Test
    fun `23 manual - clock rolled back does not freeze the button forever`() {
        assertTrue(shouldAllowManualCloudSync(7, now + hour, now))
    }

    @Test
    fun `24 manual - throttle independent of tier due state`() {
        // 档位远未到期（3 天档，2 天前刚上行）⇒ 手动仍放行：节流只看 1 小时，不看档位。
        assertTrue(shouldAllowManualCloudSync(3, now - 2 * day, now))
        assertFalse(shouldSyncCloud(3, now - 2 * day, now, force = false))
    }

    @Test
    fun `25 manual - custom window is honoured`() {
        // 窗口放大到 3 小时 ⇒ 2 小时前那次仍被挡；窗口就是 1 小时 ⇒ 2 小时前已放行。
        assertFalse(shouldAllowManualCloudSync(7, now - 2 * hour, now, throttleMs = 3 * hour))
        assertTrue(shouldAllowManualCloudSync(7, now - 2 * hour, now, throttleMs = hour))
    }
}
