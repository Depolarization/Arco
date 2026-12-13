package com.gimw.arco.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeDecisionTest {

    private val twelveHoursMs = 12 * 60 * 60 * 1000L
    private val nowMs = 1_000_000_000_000L
    private val oneHourAgo = nowMs - 60 * 60 * 1000L

    private val snapshot = ProbeSnapshot(
        lastPlayAtSec = 1_700_000_000L,
        totalPlaySeconds = 3_600L,
        probedAtMs = nowMs - 1_000L,
    )

    @Test
    fun `1 cached null - first run`() {
        val d = decideFullSync(
            current = snapshot,
            cached = null,
            lastFullSuccessAtMs = oneHourAgo,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.FIRST_RUN, d.reason)
    }

    @Test
    fun `2 current null entry missing - first run`() {
        val d = decideFullSync(
            current = null,
            cached = snapshot,
            lastFullSuccessAtMs = oneHourAgo,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.FIRST_RUN, d.reason)
    }

    @Test
    fun `3 equal snapshots within 12h season covered - none`() {
        val d = decideFullSync(
            current = snapshot,
            cached = snapshot,
            lastFullSuccessAtMs = oneHourAgo,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertFalse(d.runFull)
        assertEquals(FullSyncReason.NONE, d.reason)
    }

    @Test
    fun `4 total play seconds grew - changed`() {
        val d = decideFullSync(
            current = snapshot.copy(totalPlaySeconds = snapshot.totalPlaySeconds!! + 300),
            cached = snapshot,
            lastFullSuccessAtMs = oneHourAgo,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.CHANGED, d.reason)
    }

    @Test
    fun `5 only last play changed - changed`() {
        val d = decideFullSync(
            current = snapshot.copy(lastPlayAtSec = snapshot.lastPlayAtSec!! + 7_200),
            cached = snapshot,
            lastFullSuccessAtMs = oneHourAgo,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.CHANGED, d.reason)
    }

    @Test
    fun `6 last full success null with cache - forced 12h`() {
        val d = decideFullSync(
            current = snapshot,
            cached = snapshot,
            lastFullSuccessAtMs = null,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.FORCED_12H, d.reason)
    }

    @Test
    fun `7 last full success 12h ago no changes - forced 12h`() {
        val d = decideFullSync(
            current = snapshot,
            cached = snapshot,
            lastFullSuccessAtMs = nowMs - twelveHoursMs,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.FORCED_12H, d.reason)
    }

    @Test
    fun `8 season not covering today within 12h no changes - season gap`() {
        val d = decideFullSync(
            current = snapshot,
            cached = snapshot,
            lastFullSuccessAtMs = oneHourAgo,
            nowMs = nowMs,
            seasonCoversToday = false,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.SEASON_GAP, d.reason)
    }

    @Test
    fun `9a season gap outranks forced 12h and changed`() {
        val changed = snapshot.copy(totalPlaySeconds = snapshot.totalPlaySeconds!! + 1)
        val d = decideFullSync(
            current = changed,
            cached = snapshot,
            lastFullSuccessAtMs = nowMs - twelveHoursMs,
            nowMs = nowMs,
            seasonCoversToday = false,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.SEASON_GAP, d.reason)
    }

    @Test
    fun `9b forced 12h outranks changed`() {
        val changed = snapshot.copy(totalPlaySeconds = snapshot.totalPlaySeconds!! + 1)
        val d = decideFullSync(
            current = changed,
            cached = snapshot,
            lastFullSuccessAtMs = nowMs - twelveHoursMs,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.FORCED_12H, d.reason)
    }

    /**
     * 10 —— 2026-12-13 新关卡迁移的回归用例。
     *
     * `totalPlaySeconds` 是**按关卡**累计：切关后 1,620,446 秒 → 1,268 秒，f5 会**下降**。
     * 若判据被写成「f5 变大才算变化」，这一降会被误判「无变化」⇒ 首刷被跳过、新关卡数据进不来。
     * 本用例把「下降」钉死成 CHANGED。`lastPlayAtSec` 同步换成新关卡的更晚时刻。
     */
    @Test
    fun `10 total play seconds dropped after level switch - changed`() {
        val oldLevel = ProbeSnapshot(
            lastPlayAtSec = 1_767_000_000L,
            totalPlaySeconds = 1_620_446L,
            probedAtMs = nowMs - 1_000L,
        )
        val newLevel = ProbeSnapshot(
            lastPlayAtSec = 1_797_091_706L,
            totalPlaySeconds = 1_268L,
            probedAtMs = nowMs,
        )
        val d = decideFullSync(
            current = newLevel,
            cached = oldLevel,
            lastFullSuccessAtMs = oneHourAgo,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue("f5 下降必须判全量，否则新关卡首刷被吞", d.runFull)
        assertEquals(FullSyncReason.CHANGED, d.reason)
    }

    /** 11 —— 只降 f5、f4 不变也必须判 CHANGED（探测只给到 f5 的极端情形）。 */
    @Test
    fun `11 only total play seconds dropped - changed`() {
        val d = decideFullSync(
            current = snapshot.copy(totalPlaySeconds = snapshot.totalPlaySeconds!! - 1),
            cached = snapshot,
            lastFullSuccessAtMs = oneHourAgo,
            nowMs = nowMs,
            seasonCoversToday = true,
            minIntervalMs = twelveHoursMs,
        )
        assertTrue(d.runFull)
        assertEquals(FullSyncReason.CHANGED, d.reason)
    }
}
