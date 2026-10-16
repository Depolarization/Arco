// W7b 门槛⑧：桌面头像加载的**失败边界**。
// 🔴 只覆盖「不会命中解码」的路径（连接失败 / 非 2xx / 空体）：成功解码要 org.jetbrains.skia 原生库，
//    纯单测 JVM 里 W7a 已实测加载失败（skiko native 需窗口运行时），故真图出图归 :desktop 人工复测。
package com.gimw.arco.ui.components

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import okio.Buffer
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopAvatarLoadTest {

    /** 不可达 URL ⇒ 返回 null（= 回落占位图），不抛。 */
    @Test
    fun unreachableUrlReturnsNullWithoutThrowing() = runBlocking {
        assertNull(DesktopAvatarCache.load("http://127.0.0.1:1/missing.png", "w7b-refused"))
    }

    /** 非 2xx ⇒ null。 */
    @Test
    fun serverErrorReturnsNullWithoutThrowing() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(500))
            assertNull(DesktopAvatarCache.load(server.url("/avatar.png").toString(), "w7b-500"))
        } finally {
            server.shutdown()
        }
    }

    /** 200 但空响应体 ⇒ null（解码失败也被吞掉，绝不冒泡到组合）。 */
    @Test
    fun emptyBodyReturnsNullWithoutThrowing() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody(""))
            assertNull(DesktopAvatarCache.load(server.url("/avatar.png").toString(), "w7b-empty"))
        } finally {
            server.shutdown()
        }
    }

    /** 失败结果不进内存缓存 ⇒ 下一次仍会重试（不能把一次网络抖动固化成永久占位图）。 */
    @Test
    fun failureIsNotCached() = runBlocking {
        val key = "w7b-no-negative-cache"
        assertNull(DesktopAvatarCache.load("http://127.0.0.1:1/x.png", key))
        assertNull(DesktopAvatarCache.peek(key))
    }

    /** 未缓存时 peek 只是 null，不触发任何网络/解码。 */
    @Test
    fun peekOnMissIsSilent() {
        assertNull(DesktopAvatarCache.peek("w7b-never-loaded"))
    }

    /**
     * 成功路径（真出图）：OkHttp 取字节 → skia 解码 → ImageBitmap，尺寸与二次命中缓存都要对。
     * 🔴 需要 skiko 原生库 ⇒ desktopTest 挂了 compose.desktop.currentOs（见 shared/build.gradle.kts W7b 注）。
     */
    @Test
    fun validPngDecodesToBitmapAndIsCached() = runBlocking {
        val png = pngBytes(8, 6)
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().apply { write(png) }))
            val key = "w7b-png"
            val bitmap = DesktopAvatarCache.load(server.url("/a.png").toString(), key)
            assertNotNull("skiko 解码未出位图（检查 desktopTest 是否带原生运行时）", bitmap)
            assertEquals(8, bitmap!!.width)
            assertEquals(6, bitmap.height)
            assertEquals(bitmap, DesktopAvatarCache.peek(key))
        } finally {
            server.shutdown()
        }
    }

    private fun pngBytes(width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until height) for (x in 0 until width) image.setRGB(x, y, 0xFF00FF00.toInt())
        val out = ByteArrayOutputStream()
        check(ImageIO.write(image, "png", out))
        return out.toByteArray()
    }
}
