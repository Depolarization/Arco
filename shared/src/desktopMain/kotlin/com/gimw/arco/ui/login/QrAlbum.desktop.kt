// 二维码相册的桌面 actual（W5d 只求可编译，不假装能跑）：
// 落盘与 ZXing 编码归 W7（zxing core 是纯 JVM 库，桌面侧可直接实装；PNG 编码走 skia/ImageIO）。
package com.gimw.arco.ui.login

import androidx.compose.ui.graphics.ImageBitmap

internal actual fun qrAlbumPath(): String = "Pictures/$ARCO_ALBUM_NAME/$QR_SUBDIR_NAME"

internal actual fun encodeQrImage(payload: String, size: Int): ImageBitmap =
    throw NotImplementedError("W7: 桌面端二维码编码（ZXing 纯 JVM，可直接实装）")

internal actual suspend fun saveQrImageToAlbum(image: ImageBitmap, baseName: String): Any? = null

internal actual fun deleteSavedQrImage(handle: Any?): Boolean = false
