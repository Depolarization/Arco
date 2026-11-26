// 头像下载工具 · 保存契约的 Android actual（机制照 QrImageSaver 精简，二者互不影响）。
// Q+ 走 MediaStore（RELATIVE_PATH + IS_PENDING 两段式，失败回滚删条目，不申请任何存储权限）；
// API 24-28 走公共目录 File + MediaScanner（WRITE_EXTERNAL_STORAGE 已在 Manifest 且 maxSdkVersion=28）。
// 头像按字节原样落盘（官方下发的已是压缩图，不做二次编码），扩展名由共享侧魔数嗅探传入。
package com.gimw.arco.ui.album

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.gimw.arco.platform.appContextOf
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.login.ARCO_ALBUM_NAME
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

internal actual suspend fun saveImageBytesToAlbum(bytes: ByteArray, baseName: String, ext: String): Any? {
    // 🔴 W4：文案必须在切进 Dispatchers.IO 之前取（getString 要 CompositionLocal 里的 ResourceReader），
    //    再作为实参传给非 suspend 落盘方法（同 QrImageSaver.saveBitmap 范式）。
    val failureText = getString(Res.string.toast_save_failed)
    return withContext(Dispatchers.IO) {
        val saver = AvatarImageSaver(appContextOf(null))
        saver.persist(bytes, "$baseName.$ext", mimeForImageExt(ext), failureText)
    }
}

internal actual fun decodeImageBytes(bytes: ByteArray): ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

/** Android 无「打开所在文件夹」语义（相册应用自行定位），恒 false ⇒ UI 不挂 action。 */
internal actual fun openAlbumFolder(handle: Any?): Boolean = false

internal class AvatarImageSaver(private val context: Context) {

    /** 两条落盘路径共用：Q+ 走 MediaStore 代理写入，API 24-28 走公共目录 + MediaScanner。 */
    fun persist(bytes: ByteArray, fileName: String, mimeType: String, failureText: String): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveScoped(bytes, fileName, mimeType, failureText)
        } else {
            savePublicDirectory(bytes, fileName, mimeType, failureText)
        }

    /** Q+：IS_PENDING 建条目 → 写流 → 转正；任何异常回滚删条目，不留半张图。 */
    private fun saveScoped(bytes: ByteArray, fileName: String, mimeType: String, failureText: String): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/$ARCO_ALBUM_NAME/$AVATAR_SUBDIR_NAME",
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException(failureText)
        try {
            val output = resolver.openOutputStream(uri)
                ?: throw IOException(failureText)
            output.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /**
     * API 24-28：File + MediaScanner 落盘，没有可返回的 MediaStore uri，恒返回 null。
     * 先校验 WRITE_EXTERNAL_STORAGE 已授予（Manifest 已用 maxSdkVersion=28 限定）。
     */
    private fun savePublicDirectory(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        failureText: String,
    ): Uri? {
        if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw IOException(failureText)
        }
        @Suppress("DEPRECATION")
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val dir = File(pictures, "$ARCO_ALBUM_NAME/$AVATAR_SUBDIR_NAME")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException(failureText)
        }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            arrayOf(mimeType),
            null,
        )
        return null
    }
}
