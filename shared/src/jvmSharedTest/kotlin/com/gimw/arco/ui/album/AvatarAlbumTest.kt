package com.gimw.arco.ui.album

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 头像保存纯函数单测：文件名主干拼接 + 魔数嗅探（交接文档 §6.4）。
 * MediaStore / 桌面 File 落盘依赖平台框架，不在纯 JVM 测范围（照 QrSaveTest 口径）。
 */
class AvatarAlbumTest {

    @Test
    fun `avatarSaveBaseName 拼接 = 前缀_UID_日期`() {
        assertEquals("头像_261958214_2026-10-25", avatarSaveBaseName("头像", "261958214", "2026-10-25"))
    }

    @Test
    fun `PNG 魔数 89 50 4E 47 0D 0A 1A 0A → png`() {
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00,
        )
        assertEquals("png", avatarFileExt(png))
    }

    @Test
    fun `JPEG 魔数 FF D8 FF → jpg`() {
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals("jpg", avatarFileExt(jpg))
    }

    @Test
    fun `WEBP 魔数 RIFF 长度 WEBP → webp`() {
        val webp = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x10, 0x00, 0x00, 0x00,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
        )
        assertEquals("webp", avatarFileExt(webp))
    }

    @Test
    fun `GIF 魔数 GIF8 → gif`() {
        val gif = "GIF89a".toByteArray(Charsets.US_ASCII)
        assertEquals("gif", avatarFileExt(gif))
    }

    @Test
    fun `未知字节与空数组 → 默认 png（保底可打开）`() {
        assertEquals("png", avatarFileExt(byteArrayOf(1, 2, 3, 4)))
        assertEquals("png", avatarFileExt(ByteArray(0)))
    }

    @Test
    fun `RIFF 但不是 WEBP → 不识别（默认 png）`() {
        // RIFF 容器还有 WAV 等家族：第 8-11 字节不是 WEBP 时不得判成 webp。
        val wav = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x10, 0x00, 0x00, 0x00,
            'W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte(),
        )
        assertEquals("png", avatarFileExt(wav))
    }

    @Test
    fun `扩展名 → MIME 映射（Android MediaStore 写入用）`() {
        assertEquals("image/png", mimeForImageExt("png"))
        assertEquals("image/jpeg", mimeForImageExt("jpg"))
        assertEquals("image/webp", mimeForImageExt("webp"))
        assertEquals("image/gif", mimeForImageExt("gif"))
    }
}
