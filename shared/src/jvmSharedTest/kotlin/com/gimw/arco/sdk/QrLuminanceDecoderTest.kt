package com.gimw.arco.sdk

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * 相机取景解码（2026-11-01）：亮度提取 + zxing 解码。
 *
 * 真机相机不好在单测里跑，但**最容易错的一环**——相机给的行宽（rowStride）带补齐、
 * 不等于有效宽度——可以在这里钉死：错了就是「扫不出来」，真机上很难定位。
 */
class QrLuminanceDecoderTest {

    /** 把文本渲染成灰度亮度数组（模拟相机 Y 平面：白底黑码 ⇒ 白 255、黑 0）。 */
    private fun renderQr(text: String, size: Int = 320): ByteArray {
        val matrix = QRCodeWriter().encode(
            text,
            BarcodeFormat.QR_CODE,
            size,
            size,
            mapOf(EncodeHintType.MARGIN to 1),
        )
        val data = ByteArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                data[y * size + x] = if (matrix.get(x, y)) 0 else 255.toByte()
            }
        }
        return data
    }

    @Test
    fun `灰度图往返：二维码文本原样解出`() {
        val payload = "arco-broker:v1?n=7825d20c27aca467e4f235fb643009e4"
        val data = renderQr(payload, 320)
        assertEquals(payload, QrLuminanceDecoder.decode(data, 320, 320))
    }

    @Test
    fun `官方登录码也能解出`() {
        val payload = "https://user.mihoyo.com/login-platform/mobile.html" +
            "?expire=1793743200&tk=4468c969-7714-46ca-bf9d-21fe8660a0ad&token_types=1#/login/qr"
        val data = renderQr(payload, 480)
        assertEquals(payload, QrLuminanceDecoder.decode(data, 480, 480))
    }

    @Test
    fun `行宽带补齐时逐行拷贝不错行`() {
        val width = 40
        val height = 12
        val rowStride = 64 // 相机常见的 64 字节对齐补齐
        val buffer = ByteBuffer.allocate(rowStride * height)
        // 每行前 width 字节写有效值，补齐区写垃圾（0xEE）——整块读会把这些垃圾当像素。
        for (y in 0 until height) {
            for (x in 0 until width) {
                buffer.put(y * rowStride + x, (y * 10 + x).toByte())
            }
            for (x in width until rowStride) {
                buffer.put(y * rowStride + x, 0xEE.toByte())
            }
        }
        val out = QrLuminanceDecoder.copyLuminance(buffer, rowStride, width, height)
        assertEquals(width * height, out.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                assertEquals(
                    "行 $y 列 $x 拷错",
                    (y * 10 + x).toByte(),
                    out[y * width + x],
                )
            }
        }
    }

    @Test
    fun `行宽等于宽度时整块拷贝`() {
        val width = 16
        val height = 8
        val buffer = ByteBuffer.allocate(width * height)
        for (i in 0 until width * height) buffer.put(i, i.toByte())
        val out = QrLuminanceDecoder.copyLuminance(buffer, width, width, height)
        assertEquals(width * height, out.size)
        assertEquals(5.toByte(), out[5])
        assertEquals((width * height - 1).toByte(), out[width * height - 1])
    }

    @Test
    fun `解不出码时返回 null 而不是抛`() {
        val blank = ByteArray(64 * 64) { 255.toByte() }
        assertNull(QrLuminanceDecoder.decode(blank, 64, 64))
        // 尺寸不合法也走 null，绝不抛到相机回调里。
        assertNull(QrLuminanceDecoder.decode(ByteArray(4), 0, 0))
        assertNull(QrLuminanceDecoder.decode(ByteArray(4), 8, 8))
    }

    @Test
    fun `补齐缓冲区比预期短时不越界`() {
        val width = 10
        val height = 10
        val rowStride = 16
        // 只给 3 行的容量：后面 7 行应当被安全跳过，而不是抛 BufferUnderflow。
        val buffer = ByteBuffer.allocate(rowStride * 3)
        val out = QrLuminanceDecoder.copyLuminance(buffer, rowStride, width, height)
        assertEquals(width * height, out.size)
        assertTrue(out.all { it == 0.toByte() })
    }
}
