package com.gimw.arco.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * spec §1 全自动同步策略的三个纯函数边界。
 *
 * 🔴 旧档位判据（[shouldSyncCloud] / [shouldAllowManualCloudSync]）的用例已随策略变更整体清理：
 *    频率概念已从产品里消失，测它等于给一个要被删的函数上保险。
 */
class CloudSyncPolicyTest {

    private val now = 1_700_000_000_000L

    // ── 常量（spec §1.3 写死，不再是设置项）──

    @Test
    fun `0 constants - cooldown and merge window are 10min, restore throttle is 12h`() {
        assertEquals(10 * 60 * 1000L, EVENT_SYNC_COOLDOWN_MS)
        assertEquals(10 * 60 * 1000L, MERGE_UPLOAD_WINDOW_MS)
        assertEquals(12 * 60 * 60 * 1000L, RESTORE_MIN_INTERVAL_MS)
    }

    // ── 事件冷却（只挡获焦/resume；启动与激活不受约束）──

    @Test
    fun `1 event - never synced triggers`() {
        assertTrue(shouldTriggerEventSync(null, now))
    }

    @Test
    fun `2 event - clock rolled back triggers`() {
        assertTrue(shouldTriggerEventSync(now + EVENT_SYNC_COOLDOWN_MS, now))
    }

    @Test
    fun `3 event - 9m59s is blocked`() {
        assertFalse(shouldTriggerEventSync(now - (EVENT_SYNC_COOLDOWN_MS - 60_000L), now))
    }

    @Test
    fun `4 event - same instant is blocked`() {
        assertFalse(shouldTriggerEventSync(now, now))
    }

    @Test
    fun `5 event - exactly 10min is allowed`() {
        assertTrue(shouldTriggerEventSync(now - EVENT_SYNC_COOLDOWN_MS, now))
    }

    @Test
    fun `6 event - 10m01s is allowed`() {
        assertTrue(shouldTriggerEventSync(now - EVENT_SYNC_COOLDOWN_MS - 60_000L, now))
    }

    // ── 下行恢复节流（12h/设备/账号，首启与换号必做）──

    @Test
    fun `7 restore - backup off blocks regardless of history`() {
        assertFalse(shouldRestoreFromCloud(false, null, now))
        assertFalse(shouldRestoreFromCloud(false, now - 365L * RESTORE_MIN_INTERVAL_MS, now))
        assertFalse(shouldRestoreFromCloud(false, now + RESTORE_MIN_INTERVAL_MS, now))
    }

    @Test
    fun `8 restore - never restored triggers`() {
        assertTrue(shouldRestoreFromCloud(true, null, now))
    }

    @Test
    fun `9 restore - clock rolled back triggers`() {
        assertTrue(shouldRestoreFromCloud(true, now + RESTORE_MIN_INTERVAL_MS, now))
    }

    @Test
    fun `10 restore - 11h59m is blocked`() {
        assertFalse(shouldRestoreFromCloud(true, now - (RESTORE_MIN_INTERVAL_MS - 60_000L), now))
    }

    @Test
    fun `11 restore - exactly 12h is allowed`() {
        assertTrue(shouldRestoreFromCloud(true, now - RESTORE_MIN_INTERVAL_MS, now))
    }

    @Test
    fun `12 restore - 12h01m is allowed`() {
        assertTrue(shouldRestoreFromCloud(true, now - RESTORE_MIN_INTERVAL_MS - 60_000L, now))
    }

    // ── 存量迁移四象（spec §1.6 硬要求）──

    @Test
    fun `13 migration - missing key defaults to enabled`() {
        assertTrue(backupEnabledFromLegacyInterval(null))
    }

    @Test
    fun `14 migration - every retired tier normalises to enabled`() {
        for (days in listOf(1, 3, 7, 20)) {
            assertTrue("legacy $days should migrate to enabled", backupEnabledFromLegacyInterval(days))
        }
    }

    @Test
    fun `15 migration - never (0) stays disabled`() {
        assertFalse(backupEnabledFromLegacyInterval(0))
    }

    @Test
    fun `16 migration - unknown values fail open`() {
        // 🔴 迁移期 fail-open：只有 0 代表用户表达过「不备份」，其余一切（含损坏值）都不得静默剥夺备份。
        for (days in listOf(-1, -5, 999, Int.MAX_VALUE, Int.MIN_VALUE)) {
            assertTrue("legacy $days should migrate to enabled", backupEnabledFromLegacyInterval(days))
        }
    }

    @Test
    fun `17 migration - non-zero is the only distinguishing value`() {
        // 归一后只剩一个布尔：全工程不得再有任何地方按天数分支。
        val outcomes = listOf(1, 3, 7, 20, 999, null, -5).map { backupEnabledFromLegacyInterval(it) }
        assertTrue(outcomes.all { it })
        assertEquals(1, outcomes.distinct().size)
        assertFalse(backupEnabledFromLegacyInterval(0))
    }
}
