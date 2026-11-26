// 头像下载工具 · 保存契约（2026-10-25，交接文档 §6.3）。
// 与二维码相册（QrAlbum / QrImageSaver，R-07/R-08 语义冻结）**相互独立**：
// 二维码那三份文件一字不动；本包只服务「工具·头像下载」的字节保存与解码。
//
// 共享侧只放纯函数与 expect 契约；落盘机制（Android MediaStore / 桌面 File）与
// 位图解码是平台差异 ⇒ 见 androidMain / desktopMain 的 actual。
// 共享侧不出现任何 `android.*` 类型（W5d 纪律，同 QrAlbum.kt）。
package com.gimw.arco.ui.album

import androidx.compose.ui.graphics.ImageBitmap
import com.gimw.arco.ui.login.qrDateText

/** 头像子目录名（中文常量，不做 i18n）；父目录名复用 [com.gimw.arco.ui.login.ARCO_ALBUM_NAME]。 */
internal const val AVATAR_SUBDIR_NAME: String = "头像"

/** 保存文件名前缀（VM 无 stringResource 可用，直接用字面量，同 QR_FILE_PREFIX 范式）。 */
internal const val AVATAR_FILE_PREFIX: String = "头像"

/** 保存文件名主干 = 前缀_UID_日期（纯拼接，便于 JVM 单测）；扩展名由 avatarFileExt 嗅探后拼。 */
internal fun avatarSaveBaseName(prefix: String, uid: String, date: String): String =
    "${prefix}_${uid}_$date"

/** [avatarSaveBaseName] 的便捷重载：日期默认取今天（本地时区，复用 qrDateText 口径）。 */
internal fun avatarSaveBaseName(prefix: String, uid: String, nowMillis: Long = System.currentTimeMillis()): String =
    avatarSaveBaseName(prefix, uid, qrDateText(nowMillis))

/**
 * 按魔数嗅探图片扩展名（不信任 URL / Content-Type）：
 * PNG / JPEG / WEBP / GIF，默认 png（官方头像实测为 PNG；默认值保证存盘永远可打开）。
 * 字节数不足或魔数不识别 ⇒ "png"。
 */
internal fun avatarFileExt(bytes: ByteArray): String = when {
    bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() && bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte() -> "png"
    bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "jpg"
    bytes.size >= 12 &&
        bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
        bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
        bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "webp"
    bytes.size >= 4 &&
        bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte() -> "gif"
    else -> "png"
}

/** 扩展名 → MIME（Android MediaStore 写入用；桌面只用于显示，不消费）。 */
internal fun mimeForImageExt(ext: String): String = when (ext) {
    "jpg" -> "image/jpeg"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    else -> "image/png"
}

/**
 * 把头像原图字节存进系统相册（Android `Pictures/Arco/头像/`；桌面 `用户图片文件夹/Arco/头像/`）。
 *
 * @return 平台「可再定位」句柄：Android Q+ 为 MediaStore uri；桌面为 `java.io.File`；
 *   Android API 24-28 无句柄语义，返回 null。失败抛异常（消息已本地化）。
 */
internal expect suspend fun saveImageBytesToAlbum(bytes: ByteArray, baseName: String, ext: String): Any?

/** 解码头像字节为可显示位图；解码失败返回 null（由调用方走「未找到」分支，不闪占位图）。 */
internal expect fun decodeImageBytes(bytes: ByteArray): ImageBitmap?

/**
 * 打开保存所在的文件夹（仅桌面有此语义：`Desktop.open(父目录)`）。
 * Android 无对应语义，恒 false（UI 不给 Snackbar 挂 action）。不可用/失败也返回 false，
 * 由 UI 提示 `my_open_folder_failed`。
 */
internal expect fun openAlbumFolder(handle: Any?): Boolean
