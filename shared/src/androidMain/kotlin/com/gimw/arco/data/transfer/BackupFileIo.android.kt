// BackupFileIo 契约的 Android actual：原 MyScreen/BackupRepository 的 SAF + FileProvider 逻辑逐字搬入，
// 仅 Context 来源改变 —— 读写/复制走 appContextOf(null)（ArcoApp 已装 holder，ContentResolver 对同一
// SAF Uri 等价）；分享走 LocalContext.current（activity-compose 是 Android-only，只在本文件出现，W5d 坑 1）。
package com.gimw.arco.data.transfer

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.gimw.arco.platform.appContextOf
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 导出产物在 cacheDir 下的子目录（FileProvider 只暴露了该路径，改名需同步 file_paths.xml）。 */
private const val BACKUP_CACHE_DIR = "backups"

@Composable
internal actual fun rememberBackupExportPicker(onPicked: (Any?) -> Unit): (String) -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BACKUP_MIME),
    ) { uri -> if (uri != null) onPicked(uri) }
    return remember(launcher) { { fileName -> launcher.launch(fileName) } }
}

@Composable
internal actual fun rememberBackupImportPicker(onPicked: (Any?) -> Unit): (Array<String>) -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) onPicked(uri) }
    return remember(launcher) { { mimeTypes -> launcher.launch(mimeTypes) } }
}

internal actual suspend fun readBackupBytes(handle: Any?): ByteArray = withContext(Dispatchers.IO) {
    val uri = handle as? Uri ?: error("备份句柄不是 Android Uri：$handle")
    val resolver = appContextOf(null).contentResolver
    // 🔴 2026-10-25 审计 C5：读入内存前先查声明长度，超大文件直接拒绝（OOM 防线，契约见 BACKUP_MAX_BYTES）。
    //    声明长度不可得（-1，个别 provider）时放行——容器 magic/长度自洽校验在 BackupCodec 兜底。
    resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
        if (afd.length > BACKUP_MAX_BYTES) {
            error("备份文件超过大小上限")
        }
    }
    checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
}

/** "wt" 截断重写模式为既有行为（R4 §6.3），逐字保留。 */
internal actual suspend fun writeBackupBytes(handle: Any?, bytes: ByteArray) = withContext(Dispatchers.IO) {
    val uri = handle as? Uri ?: error("备份句柄不是 Android Uri：$handle")
    checkNotNull(appContextOf(null).contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
}

/**
 * 导出产物复制进 cacheDir/backups/ 再经 FileProvider 分享（用户所选 SAF Uri 二次授权不可靠）。
 * 复制/授权失败 ⇒ 返回 null，调用方回退直接分享所选 Uri。—— 原 copyToCacheForShare 逐字。
 */
internal actual fun copyBackupForShare(handle: Any?, fileName: String): Any? = runCatching {
    val uri = handle as? Uri ?: error("备份句柄不是 Android Uri：$handle")
    val context = appContextOf(null)
    val target = File(File(context.cacheDir, BACKUP_CACHE_DIR).also { it.mkdirs() }, fileName)
    context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
        ?: error("导出文件读回失败")
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
}.getOrNull()

@Composable
internal actual fun rememberBackupShare(): (Any?, String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { handle, chooserTitle ->
            (handle as? Uri)?.let { shareBackup(context, it, chooserTitle) }
        }
    }
}

/** 原 MyScreen.shareBackup 逐字（Activity context 直启 chooser，无需 NEW_TASK）。 */
private fun shareBackup(context: Context, uri: Uri, chooserTitle: String) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType(BACKUP_MIME)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, chooserTitle))
}
