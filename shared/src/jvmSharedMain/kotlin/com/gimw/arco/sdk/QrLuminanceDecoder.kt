package com.gimw.arco.sdk

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.nio.ByteBuffer

/**
 * 相机取景的**亮度解码**（2026-11-01 扫码授权 · 跨设备主形态）。
 *
 * 从 Camera2 的 `YUV_420_888` 里只取 Y 平面当灰度图交给 zxing——不做 RGBA 整帧转换，
 * 一帧省一次 4 倍内存拷贝，也让「每 250ms 解一次」在低端机上站得住。
 *
 * 🔴 为什么单独抽出来：**行宽（`rowStride`）不等于有效宽度**是这里唯一容易错的点。
 *    相机常按 64/128 字节对齐补齐每行，直接整块 `ByteBuffer.get()` 会错行、二维码整个糊掉；
 *    而这种错在真机上只表现为「扫不出来」，很难定位。抽成纯函数后由 JVM 单测钉死
 *    （见 `QrLuminanceDecoderTest`）。
 *
 * 🔴 零信任：这里只负责「字节 → 字符串」，不做任何合法性判断——路由由 [ScanContentRouter] 决定。
 */
object QrLuminanceDecoder {

    /**
     * 把 Y 平面拷成紧凑的 `width × height` 灰度数组。
     *
     * @param buffer Y 平面缓冲（`Image.Plane.buffer`）
     * @param rowStride 每行实际字节数（含补齐），**必须**用相机给的值，不能假设等于 width
     * @param crop 只拷这一块（取景框 = 解码区）；null ⇒ 整帧。越界部分自动裁掉。
     */
    fun copyLuminance(
        buffer: ByteBuffer,
        rowStride: Int,
        width: Int,
        height: Int,
        crop: PreviewGeometry.IntRect? = null,
    ): ByteArray {
        val left = crop?.left ?: 0
        val top = crop?.top ?: 0
        val outW = crop?.width ?: width
        val outH = crop?.height ?: height
        if (outW <= 0 || outH <= 0 || width <= 0 || height <= 0) return ByteArray(0)
        val out = ByteArray(outW * outH)
        if (rowStride == width && crop == null) {
            buffer.get(out, 0, minOf(buffer.remaining(), out.size))
            return out
        }
        for (y in 0 until outH) {
            val srcRow = top + y
            if (srcRow >= height) break
            val start = srcRow * rowStride + left
            // 末尾行可能因补齐被截断：能拷多少拷多少，绝不越界抛异常。
            if (start >= buffer.limit()) break
            buffer.position(start)
            val n = minOf(outW, buffer.limit() - start)
            buffer.get(out, y * outW, n)
        }
        return out
    }

    /** 灰度数组 → 二维码文本；解不出返回 null（绝不抛）。 */
    fun decode(data: ByteArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || data.size < width * height) return null
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                ),
            )
        }
        return try {
            val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        } catch (e: Exception) {
            null
        } finally {
            reader.reset()
        }
    }
}
