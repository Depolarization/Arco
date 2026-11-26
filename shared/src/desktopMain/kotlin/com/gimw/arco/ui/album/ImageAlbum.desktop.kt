// 头像下载工具 · 保存契约的桌面 actual（W7 之后的第二个桌面落盘实现；二维码那套保持 stub 不动）。
// 落盘：`user.home/Pictures/Arco/头像/baseName.ext`，已存在则 `-1/-2…` 防覆盖；
// 返回 `java.io.File` 句柄供「打开所在文件夹」定位（Android 无此语义）。
package com.gimw.arco.ui.album

import androidx.compose.ui.graphics.ImageBitmap
import com.gimw.arco.ui.login.ARCO_ALBUM_NAME
import java.awt.Desktop
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

/** 桌面「用户图片文件夹」下的头像目录。 */
internal fun avatarAlbumDirDesktop(): File =
    File(File(System.getProperty("user.home"), "Pictures"), "$ARCO_ALBUM_NAME/$AVATAR_SUBDIR_NAME")

internal actual suspend fun saveImageBytesToAlbum(bytes: ByteArray, baseName: String, ext: String): Any? =
    withContext(Dispatchers.IO) {
        val dir = avatarAlbumDirDesktop()
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("无法创建图片文件夹")
        }
        val target = uniqueFile(dir, baseName, ext)
        target.writeBytes(bytes)
        target
    }

/** 已存在同名文件时追加 `-1/-2…`（插在扩展名前），绝不静默覆盖用户已保存的头像。 */
internal fun uniqueFile(dir: File, baseName: String, ext: String): File {
    var candidate = File(dir, "$baseName.$ext")
    var index = 0
    while (candidate.exists()) {
        index += 1
        candidate = File(dir, "${baseName}-$index.$ext")
    }
    return candidate
}

internal actual fun decodeImageBytes(bytes: ByteArray): ImageBitmap? =
    runCatching { bytes.decodeToImageBitmap() }.getOrNull()

internal actual fun openAlbumFolder(handle: Any?): Boolean {
    if (handle !is File) return false
    return try {
        val desktop = Desktop.getDesktop()
        if (!desktop.isSupported(Desktop.Action.OPEN)) return false
        desktop.open(handle.parentFile ?: return false)
        true
    } catch (e: Exception) {
        false
    }
}
