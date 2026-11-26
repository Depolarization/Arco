package com.gimw.arco.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FriendReportSnapshotTest {

    @Test
    fun `malformed json is treated as missing snapshot`() {
        assertNull(decodeFriendReportSnapshot("{"))
    }

    @Test
    fun `missing required field is treated as missing snapshot`() {
        assertNull(decodeFriendReportSnapshot("""{"levelId":"100","pushedAtMs":1}"""))
    }

    @Test
    fun `valid snapshot survives codec round trip`() {
        val snapshot = FriendReportSnapshot(levelId = "100", pushedAtMs = 42L, uids = listOf("1", "2"))

        assertEquals(snapshot, decodeFriendReportSnapshot(encodeFriendReportSnapshot(snapshot)))
    }
}
