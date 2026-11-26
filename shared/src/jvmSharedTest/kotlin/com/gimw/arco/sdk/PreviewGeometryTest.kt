package com.gimw.arco.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * 取景几何（2026-11-01 D18②「框即解码区」）。
 *
 * 这组断言的价值：真机上「框里有码却扫不出」几乎只能是这里算错，
 * 而它没有任何日志能帮上忙——只能靠单测把数字钉死。
 */
class PreviewGeometryTest {

    // 真机实测（K30）：预览/分析 buffer 1440x720，TextureView 1080x2080，sensor 90，竖屏
    private val bufferW = 1440
    private val bufferH = 720
    private val viewW = 1080
    private val viewH = 2080

    @Test
    fun `竖屏覆盖缩放按旋转后尺寸配对`() {
        // 旋转 90 ⇒ 内容变成 720x1440；要盖满 1080x2080 ⇒ max(1.5, 1.444) = 1.5
        val s = PreviewGeometry.coverScale(bufferW, bufferH, viewW, viewH, rotation = 90)
        assertEquals(1.5f, s, 1e-4f)
    }

    @Test
    fun `不旋转时按原始尺寸配对`() {
        // 旋转 0 ⇒ 内容仍是 1440x720；盖满 1080x2080 ⇒ max(0.75, 2.889) = 2.889
        val s = PreviewGeometry.coverScale(bufferW, bufferH, viewW, viewH, rotation = 0)
        assertEquals(2080f / 720f, s, 1e-4f)
    }

    @Test
    fun `视图中心映射到buffer中心`() {
        val r = PreviewGeometry.viewRectToBuffer(
            PreviewGeometry.Rect(540f, 1040f, 540f, 1040f),
            bufferW, bufferH, viewW, viewH, rotation = 90,
        )
        assertEquals(bufferW / 2f, r.left, 1e-3f)
        assertEquals(bufferH / 2f, r.top, 1e-3f)
    }

    @Test
    fun `居中的正方形框映射成居中的正方形裁剪区`() {
        val side = 600f
        val view = PreviewGeometry.Rect(
            left = viewW / 2f - side / 2,
            top = viewH / 2f - side / 2,
            right = viewW / 2f + side / 2,
            bottom = viewH / 2f + side / 2,
        )
        val r = PreviewGeometry.viewRectToBuffer(view, bufferW, bufferH, viewW, viewH, rotation = 90)
        // 相似变换：正方形仍是正方形，边长 = 视图边长 / scale = 600 / 1.5 = 400
        assertEquals(400f, r.width, 1e-3f)
        assertEquals(400f, r.height, 1e-3f)
        // 且中心仍在 buffer 中心
        assertEquals(bufferW / 2f, (r.left + r.right) / 2f, 1e-3f)
        assertEquals(bufferH / 2f, (r.top + r.bottom) / 2f, 1e-3f)
    }

    @Test
    fun `裁剪区随框上移而向buffer左移_旋转90度`() {
        // 视图里把框整体上移 150px（y 变小）⇒ 旋转 90° 后对应 buffer 的 x 变小
        val base = PreviewGeometry.Rect(390f, 740f, 690f, 1040f)
        val moved = PreviewGeometry.Rect(390f, 590f, 690f, 890f)
        val a = PreviewGeometry.viewRectToBuffer(base, bufferW, bufferH, viewW, viewH, rotation = 90)
        val b = PreviewGeometry.viewRectToBuffer(moved, bufferW, bufferH, viewW, viewH, rotation = 90)
        assertTrue("框上移应让裁剪区左移：${a.left} vs ${b.left}", b.left < a.left)
        assertEquals(a.width, b.width, 1e-3f)
    }

    @Test
    fun `裁剪像素取整向内收且越界被夹住`() {
        val r = PreviewGeometry.clampToPixels(
            PreviewGeometry.Rect(-50f, -50f, bufferW + 50f, bufferH + 50f),
            bufferW, bufferH,
        )
        assertNotNull(r)
        assertEquals(0, r!!.left)
        assertEquals(0, r.top)
        assertEquals(bufferW, r.width)
        assertEquals(bufferH, r.height)
    }

    @Test
    fun `退化裁剪区返回null走全画面解码`() {
        val tiny = PreviewGeometry.clampToPixels(
            PreviewGeometry.Rect(100f, 100f, 110f, 110f), bufferW, bufferH,
        )
        assertNull(tiny)
    }

    @Test
    fun `宽高比一致性判定用于决定敢不敢裁`() {
        assertTrue(PreviewGeometry.sameAspect(1440, 720, 1280, 640))
        assertTrue(PreviewGeometry.sameAspect(1440, 720, 1440, 720))
        // 16:9 与 2:1 差得不多，但确实不同 ⇒ 不裁（退回全画面，宁可多解）
        assertTrue(!PreviewGeometry.sameAspect(1440, 720, 1280, 720))
    }

    @Test
    fun `取景框是正方形且水平居中_中心偏上`() {
        val f = ScanFrameGeometry.frameRect(viewW, viewH, density = 2.75f)
        assertEquals(f.width, f.height, 1e-3f)
        assertEquals(viewW / 2f, (f.left + f.right) / 2f, 1e-3f)
        assertEquals(viewH * 0.42f, (f.top + f.bottom) / 2f, 1e-2f)
        // 边长受 280dp 上限约束：280 * 2.75 = 770
        assertEquals(770f, f.width, 1f)
    }

    @Test
    fun `窄屏时取景框按屏宽收窄而不是溢出`() {
        val f = ScanFrameGeometry.frameRect(viewWidth = 600, viewHeight = 1200, density = 2f)
        // 屏宽 600 - 两侧 48dp*2 = 600-192 = 408
        assertEquals(408f, f.width, 1f)
        assertTrue(f.left >= 0f && f.right <= 600f)
    }

    @Test
    fun `按框裁剪时灰度拷贝只取框内且不错行`() {
        val width = 16
        val height = 8
        val rowStride = 24 // 带补齐
        val buffer = ByteBuffer.allocate(rowStride * height)
        for (y in 0 until height) {
            for (x in 0 until width) buffer.put(y * rowStride + x, (y * 16 + x).toByte())
            for (x in width until rowStride) buffer.put(y * rowStride + x, 0xEE.toByte())
        }
        val crop = PreviewGeometry.IntRect(left = 4, top = 2, width = 6, height = 3)
        val out = QrLuminanceDecoder.copyLuminance(buffer, rowStride, width, height, crop)
        assertEquals(18, out.size)
        for (y in 0 until 3) {
            for (x in 0 until 6) {
                val expect = ((2 + y) * 16 + (4 + x)).toByte()
                assertEquals("行 $y 列 $x", expect, out[y * 6 + x])
            }
        }
    }
}
