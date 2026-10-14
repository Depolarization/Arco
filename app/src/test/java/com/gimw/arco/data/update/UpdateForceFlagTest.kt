package com.gimw.arco.data.update

import com.gimw.arco.ui.update.downloadUrlFor
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateForceFlagTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `json with force true decodes true`() {
        val info = json.decodeFromString<RemoteUpdateInfo>(
            """{"versionName":"2.0.0","versionCode":20,"force":true,"links":[]}"""
        )
        assertTrue(info.force)
    }

    @Test
    fun `legacy json without force key defaults false`() {
        val info = json.decodeFromString<RemoteUpdateInfo>(
            """{"versionName":"2.0.0","versionCode":20,"links":[]}"""
        )
        assertFalse(info.force)
    }

    @Test
    fun `json with explicit force false decodes false`() {
        val info = json.decodeFromString<RemoteUpdateInfo>(
            """{"versionName":"2.0.0","versionCode":20,"force":false,"links":[]}"""
        )
        assertFalse(info.force)
    }

    @Test
    fun `download url prefers android link case insensitively`() {
        val links = listOf(
            UpdateLink(platform = "ios", label = "iOS", url = "https://example.com/ios"),
            UpdateLink(platform = "Android", label = "Android", url = "https://example.com/apk"),
        )
        assertEquals("https://example.com/apk", downloadUrlFor(links))
    }

    @Test
    fun `download url falls back to releases when links empty`() {
        assertEquals(UpdateMirror.RELEASES_URL, downloadUrlFor(emptyList()))
    }

    @Test
    fun `download url falls back when android link url is blank`() {
        val links = listOf(UpdateLink(platform = "android", label = "Android", url = "  "))
        assertEquals(UpdateMirror.RELEASES_URL, downloadUrlFor(links))
    }
}
