// 二维码相册（R-07/R-08）的**共享侧**契约：文件命名与日期是纯逻辑，留在本源集；
// 落盘机制（Android MediaStore / 桌面文件）与位图编码是平台差异 ⇒ 这里只定 expect 函数对。
// 🔴 共享侧只见 `ImageBitmap`（compose.ui，两端同源）与 `Any?` 句柄（Android 侧实为 MediaStore uri），
//    这样 jvmSharedMain 不出现任何 `android.*` 类型；W5d 派单硬约束。
package com.gimw.arco.ui.login

import androidx.compose.ui.graphics.ImageBitmap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 相册子目录名：应用自有命名（非系统目录，父目录走 Environment 常量），Arco 仅中文不做 i18n */
const val ARCO_ALBUM_NAME: String = "Arco"

/** 二维码子目录名（中文常量，不做 i18n）；落盘位置 Pictures/Arco/二维码/ */
internal const val QR_SUBDIR_NAME: String = "二维码"

/** 文件名前缀（VM 无 stringResource 可用，直接用字面量） */
const val QR_FILE_PREFIX: String = "扫码登录"

/** 相册相对路径：RELATIVE_PATH、mkdirs、保存成功 Toast 三处必须同源（各平台 actual 自取公共目录常量）。 */
internal expect fun qrAlbumPath(): String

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

/** 二维码位图编码（ZXing 归平台侧）；失败抛 IOException，语义与迁移前一致。 */
internal expect fun encodeQrImage(payload: String, size: Int): ImageBitmap

/**
 * 存相册，返回平台的「可再删除」句柄（Android = MediaStore uri，登录成功后靠它删，R-08）；
 * 该平台路径没有句柄时返回 null（Android API 24-28 即如此）。失败抛异常，语义与迁移前一致。
 */
internal expect suspend fun saveQrImageToAlbum(image: ImageBitmap, baseName: String): Any?

/** 删除句柄指向的已保存二维码（R-08）：静默容错，返回是否删掉。 */
internal expect fun deleteSavedQrImage(handle: Any?): Boolean
