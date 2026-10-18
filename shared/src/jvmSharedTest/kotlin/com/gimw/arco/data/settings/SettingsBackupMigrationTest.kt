package com.gimw.arco.data.settings

import com.gimw.arco.domain.sync.backupEnabledFromLegacyInterval
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「云端备份」总闸的存量迁移（spec §1.6 硬要求：必须有单测，含未知值落「开」）。
 *
 * 读路径语义（与 `SettingsPreferences.cloudBackupEnabled` 逐字一致）：
 *   新键写过 ⇒ 直接读新值（写一次即固化）；
 *   新键没写 ⇒ 取旧键 `cloud_sync_interval_days` 经 [backupEnabledFromLegacyInterval] 归一。
 * 旧键**不清除**（只读不再消费，回滚老版本仍读得到），故无需其它清理步骤。
 */
class SettingsBackupMigrationTest {

    /** 假 DataStore：只保留本次断言关心的两个键。 */
    private class FakePrefs(
        val backupEnabledWritten: Boolean?,
        val legacyIntervalDays: Int?,
    ) {
        fun readCloudBackupEnabled(): Boolean =
            backupEnabledWritten ?: backupEnabledFromLegacyInterval(legacyIntervalDays)

        fun writeCloudBackupEnabled(value: Boolean): FakePrefs =
            FakePrefs(value, legacyIntervalDays)
    }

    // ── 归一函数四象 ──

    @Test
    fun `1 legacy key missing means enabled by default`() {
        assertTrue(backupEnabledFromLegacyInterval(null))
    }

    @Test
    fun `2 every non zero legacy tier means enabled`() {
        for (days in listOf(1, 3, 7, 20)) {
            assertTrue("legacy $days", backupEnabledFromLegacyInterval(days))
        }
    }

    @Test
    fun `3 legacy never means disabled`() {
        assertFalse(backupEnabledFromLegacyInterval(0))
    }

    @Test
    fun `4 unknown legacy values fail open`() {
        for (days in listOf(-1, -7, 365, Int.MAX_VALUE, Int.MIN_VALUE)) {
            assertTrue("legacy $days", backupEnabledFromLegacyInterval(days))
        }
    }

    // ── 读路径优先级：新键一旦写过即固化，旧键此后不再被消费 ──

    @Test
    fun `5 unwritten new key falls back to the normalised legacy value`() {
        assertTrue(FakePrefs(null, 7).readCloudBackupEnabled())
        assertTrue(FakePrefs(null, 20).readCloudBackupEnabled())
        assertFalse(FakePrefs(null, 0).readCloudBackupEnabled())
        assertTrue(FakePrefs(null, null).readCloudBackupEnabled())
    }

    @Test
    fun `6 written new key wins over the legacy value`() {
        // 用户在迁移后显式关掉备份 ⇒ 旧键还写着 7 天也必须读成 false。
        assertFalse(FakePrefs(false, 7).readCloudBackupEnabled())
        assertFalse(FakePrefs(false, 0).readCloudBackupEnabled())
        // 显式打开 ⇒ 旧键还写着 0（永不）也必须读成 true。
        assertTrue(FakePrefs(true, 0).readCloudBackupEnabled())
    }

    @Test
    fun `7 writing the new key freezes the decision`() {
        val store = FakePrefs(null, 7)
        assertTrue(store.readCloudBackupEnabled())
        val frozen = store.writeCloudBackupEnabled(false)
        assertFalse(frozen.readCloudBackupEnabled())
        // 再读一万次也不受旧键影响（幂等固化）。
        repeat(10_000) { assertFalse(frozen.readCloudBackupEnabled()) }
    }
}
