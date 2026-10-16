package com.gimw.arco.data.auth

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W7a 门槛⑤：桌面 device_id 的**生成规则**必须与 androidMain `AndroidDeviceIdStore` 逐字一致。
 * SecureRandom 输出不可控，故用「固定字节 → 十六进制」纯函数对照 + 形态/持久化断言。
 */
class DesktopDeviceIdTest {

    @Test
    fun hexFormatMatchesAndroidRule() {
        // Android 用 String.format("%02x", b and 0xFF) 逐字节小写拼接。
        val bytes = byteArrayOf(0x00, 0x0F, 0x10, 0xFF.toByte(), 0x7F, 0x80.toByte())
        assertEquals("000f10ff7f80", deviceIdHex(bytes))
    }

    @Test
    fun generatedIdShapeAndPersistence() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-w7a-did-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        try {
            val file = File(dir, "device_id")
            val first = runBlocking { DesktopDeviceIdStore(file).deviceId() }
            // 16 随机字节 ⇒ 32 位小写十六进制，与 Android 同形态。
            assertTrue("device_id 形态非法: $first", first.matches(Regex("^[0-9a-f]{32}$")))
            // 跨实例（模拟冷启动）复用同一个值：文件已存在，绝不重新生成。
            val again = runBlocking { DesktopDeviceIdStore(file).deviceId() }
            assertEquals(first, again)
            assertEquals(first, file.readText().trim())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun clientTypeAlignedWithAndroid() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-w7a-ct-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        try {
            val type = runBlocking { DesktopDeviceIdStore(File(dir, "device_id")).clientType() }
            assertEquals("2", type)
        } finally {
            dir.deleteRecursively()
        }
    }
}
