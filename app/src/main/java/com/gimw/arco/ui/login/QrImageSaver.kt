// 二维码保存相册（R-07）：机制照 GIGI CardImageSaver 精简 —— 无下载、无 i18n。
// Q+ 走 MediaStore（RELATIVE_PATH + IS_PENDING，不申请任何存储权限）；
// API 24-28 走公共目录 File + MediaScanner（需 WRITE_EXTERNAL_STORAGE，maxSdkVersion=28），
// 该路径没有 MediaStore uri 可返回，故 saveBitmap 在旧机上返回 null。
// 二维码强制 PNG：黑白码走 JPEG 会压出噪点影响扫码。

package com.gimw.arco.ui.login

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.getString

/** 相册子目录名：应用自有命名（非系统目录，父目录走 Environment 常量），Arco 仅中文不做 i18n */
const val ARCO_ALBUM_NAME: String = "Arco"

/** 二维码子目录名（中文常量，不做 i18n）；落盘位置 Pictures/Arco/二维码/ */
private const val QR_SUBDIR_NAME: String = "二维码"

/** 文件名前缀（VM 无 stringResource 可用，直接用字面量） */
const val QR_FILE_PREFIX: String = "扫码登录"

/** 二维码卡相册相对路径：Q+ RELATIVE_PATH、<Q mkdirs、保存成功 Toast 三处必须同源 */
internal fun qrAlbumPath(): String =
    "${Environment.DIRECTORY_PICTURES}/$ARCO_ALBUM_NAME/$QR_SUBDIR_NAME"

/**
 * 保存文件名用的日期后缀：yyyy-MM-dd（本地时区，如 2026-10-10）。
 * SimpleDateFormat 非线程安全，每次调用新建。
 *
 * @param nowMillis 当前时刻，默认取系统时间；显式注入供单测固定日期。
 */
internal fun qrDateText(nowMillis: Long = System.currentTimeMillis()): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))

/** 保存文件名主干 = 前缀_日期（纯拼接，便于 JVM 单测）；.png 后缀由 saver 内部拼 */
internal fun qrSaveBaseName(prefix: String, date: String): String = "${prefix}_$date"

class QrImageSaver(private val context: Context) {

    /**
     * 编码 PNG + 落相册。不 recycle —— 位图生命周期归调用方（UI 仍在展示同一张码）。
     *
     * @return Q+ 为 MediaStore 条目 uri（登录成功后靠它删除，R-08）；API 24-28 恒返回 null
     */
    suspend fun saveBitmap(bitmap: Bitmap, baseName: String): Uri? {
        // 🔴 W4：文案入 CMP ⇒ 失败文案用 suspend 的 compose.resources.getString 取，
        //    且必须在切进 Dispatchers.IO **之前**取（它要 CompositionLocal 里的 ResourceReader），
        //    再作为实参传给下面的非 suspend 落盘私有方法 ⇒ 这些方法的签名与异常语义不变。
        val failureText = getString(Res.string.toast_save_failed)
        return withContext(Dispatchers.IO) {
            val bytes = ByteArrayOutputStream().use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException(failureText)
                }
                out.toByteArray()
            }
            persist(bytes, "$baseName.png", failureText)
        }
    }

    /** 两条落盘路径共用：Q+ 走 MediaStore 代理写入，API 24-28 走公共目录 + MediaScanner */
    private fun persist(bytes: ByteArray, fileName: String, failureText: String): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveScoped(bytes, fileName, failureText)
        } else {
            savePublicDirectory(bytes, fileName, failureText)
        }

    /**
     * Q+：IS_PENDING 建条目 → 写流 → 转正；任何异常回滚删条目，不留半张图。
     * 返回条目 uri —— 登录成功后要靠它 delete。
     */
    private fun saveScoped(bytes: ByteArray, fileName: String, failureText: String): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, qrAlbumPath())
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
    private fun savePublicDirectory(bytes: ByteArray, fileName: String, failureText: String): Uri? {
        if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw IOException(failureText)
        }
        @Suppress("DEPRECATION")
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val dir = File(pictures, "$ARCO_ALBUM_NAME/$QR_SUBDIR_NAME")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException(failureText)
        }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            arrayOf("image/png"),
            null,
        )
        return null
    }

    /** 登录成功后删除已保存二维码（R-08）：静默容错，返回是否删掉 */
    fun deleteSaved(uri: Uri): Boolean =
        runCatching { context.contentResolver.delete(uri, null, null) > 0 }
            .getOrDefault(false)
}
