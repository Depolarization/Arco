package com.gimw.arco.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {

    @Test
    fun `parseVersion strips v prefix`() {
        val v = parseVersion("v1.2.3")
        assertEquals(VersionTriple(1, 2, 3), v)
    }

    @Test
    fun `parseVersion fills missing segments with zero`() {
        val v = parseVersion("1.2")
        assertEquals(VersionTriple(1, 2, 0), v)
    }

    @Test
    fun `parseVersion truncates at prerelease marker`() {
        val v = parseVersion("1.2.3-beta")
        assertEquals(VersionTriple(1, 2, 3), v)
    }

    @Test
    fun `parseVersion returns null for non-numeric segment`() {
        assertNull(parseVersion("1.x"))
    }

    @Test
    fun `parseVersion ignores fourth segment`() {
        val v = parseVersion("1.2.3.4")
        assertEquals(VersionTriple(1, 2, 3), v)
    }

    @Test
    fun `parseVersion returns null for null input`() {
        assertNull(parseVersion(null))
    }

    @Test
    fun `parseVersion returns null for empty string`() {
        assertNull(parseVersion(""))
    }

    @Test
    fun `parseVersion truncates at plus build metadata`() {
        val v = parseVersion("1.0.0+build.123")
        assertEquals(VersionTriple(1, 0, 0), v)
    }

    @Test
    fun `parseVersion handles V uppercase prefix`() {
        val v = parseVersion("V2.0.1")
        assertEquals(VersionTriple(2, 0, 1), v)
    }

    @Test
    fun `isNewerVersion returns true when remote is newer`() {
        assertTrue(isNewerVersion("1.1.0", "1.0.0"))
    }

    @Test
    fun `isNewerVersion returns false when versions are equal`() {
        assertFalse(isNewerVersion("1.0.0", "1.0.0"))
    }

    @Test
    fun `isNewerVersion returns false when remote is older`() {
        assertFalse(isNewerVersion("1.0.0", "1.1.0"))
    }

    @Test
    fun `isNewerVersion returns false when remote is unparseable`() {
        assertFalse(isNewerVersion("abc", "1.0.0"))
    }

    @Test
    fun `isNewerVersion returns false when current is unparseable`() {
        assertFalse(isNewerVersion("1.1.0", "abc"))
    }

    @Test
    fun `isNewerVersion returns false when both are null`() {
        assertFalse(isNewerVersion(null, null))
    }
}
