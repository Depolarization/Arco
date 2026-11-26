package com.gimw.arco.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v9 云端诊断环（T11 本机兜底面）：容量上限 / 顺序 / 空态 / 清空。 */
class CloudDiagnosticsTest {

    @Test
    fun emptyRing_snapshotIsNull_andLastLineIsNull() {
        CloudDiagnostics.clear()
        assertNull(CloudDiagnostics.snapshot())
        assertNull(CloudDiagnostics.lastLine())
    }

    @Test
    fun record_snapshotIsChronological_andLastLineIsNewest() {
        CloudDiagnostics.clear()
        CloudDiagnostics.record("第一")
        CloudDiagnostics.record("第二")
        val snap = CloudDiagnostics.snapshot().orEmpty()
        val idxFirst = snap.indexOf("第一")
        val idxSecond = snap.indexOf("第二")
        assertTrue(idxFirst in 0 until idxSecond)
        assertTrue(CloudDiagnostics.lastLine().orEmpty().contains("第二"))
    }

    @Test
    fun record_capsAtCapacity_droppingOldest() {
        CloudDiagnostics.clear()
        repeat(130) { CloudDiagnostics.record("e$it") }
        val snap = CloudDiagnostics.snapshot().orEmpty()
        assertEquals(120, snap.split("\n").size)
        assertTrue("最旧的 0..9 必须被挤出环", !snap.contains("\ne9 ") && !snap.startsWith("e9 "))
        assertTrue("最新的必须还在", snap.contains("e129"))
    }

    @Test
    fun record_neverThrows_evenWithWeirdInput() {
        CloudDiagnostics.clear()
        repeat(300) { CloudDiagnostics.record("") }
        CloudDiagnostics.record("x".repeat(10_000))
        assertTrue(CloudDiagnostics.lastLine().orEmpty().isNotEmpty())
    }
}
