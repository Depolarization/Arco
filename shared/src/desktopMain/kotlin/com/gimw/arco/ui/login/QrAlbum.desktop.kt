// 二维码相册的桌面 actual（W7a）。
// 🔴 编码归本单：ZXing core 是纯 JVM 库 ⇒ desktopMain 直接生成位图 → ImageBitmap（裁决④：桌面同 Android 显示二维码 + 手机扫码）。
// 落盘（saveQrImageToAlbum / deleteSavedQrImage）与相册路径归 W7b（AWT FileDialog），本轮保持占位。
package com.gimw.arco.ui.login

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.ImageIO
import org.jetbrains.skia.Image

internal actual fun qrAlbumPath(): String = "Pictures/$ARCO_ALBUM_NAME/$QR_SUBDIR_NAME"

/**
 * ZXing 生成二维码 → ARGB 位图 → PNG 字节 → skia 解码 → [ImageBitmap]。
 * 黑白码强制 PNG（走 JPEG 会压出噪点影响扫码），与 Android 侧一致。
 * 失败抛 [IOException]，语义与迁移前一致。
 */
internal actual fun encodeQrImage(payload: String, size: Int): ImageBitmap {
    val matrix = try {
        QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    } catch (e: Exception) {
        throw IOException("二维码生成失败", e)
    }
    val awt = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_ARGB)
    for (y in 0 until matrix.height) {
        for (x in 0 until matrix.width) {
            awt.setRGB(x, y, if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        }
    }
    val bytes = ByteArrayOutputStream().use { out ->
        if (!ImageIO.write(awt, "png", out)) throw IOException("二维码 PNG 编码失败")
        out.toByteArray()
    }
    return Image.makeFromEncoded(bytes).toComposeImageBitmap()
}

internal actual suspend fun saveQrImageToAlbum(image: ImageBitmap, baseName: String): Any? = null

internal actual fun deleteSavedQrImage(handle: Any?): Boolean = false
