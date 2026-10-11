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
        assertEquals(listOf(3, 7, 20, 0), CloudSyncInterval.OPTIONS)
        assertEquals(7, CloudSyncInterval.DEFAULT)
    }

    @Test
    fun `17 isEnabled - never is off every other tier is on`() {
        assertFalse(CloudSyncInterval.isEnabled(CloudSyncInterval.NEVER))
        assertFalse(CloudSyncInterval.isEnabled(-1))   // 异常值按「永不」处理
        assertTrue(CloudSyncInterval.isEnabled(3))
        assertTrue(CloudSyncInterval.isEnabled(7))
        assertTrue(CloudSyncInterval.isEnabled(20))
    }
}
