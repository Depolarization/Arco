// BackupFileIo 契约的桌面 actual（W7b）：AWT FileDialog 选文件 + java.io.File 直接读写。
// 🔴 容器格式零自造：字节流由共享层 BackupRepository 用 BackupCodec 编/解，本文件只负责「把给定字节写进
//    用户所选文件」和「把用户所选文件读成字节」——与 Android 侧的 SAF 读写同一职责边界 ⇒ TR-7.3 双向兼容
//    由 BackupCodec 单一实现保证（两端都只依赖 jvmSharedMain 那一份）。
// 句柄类型 = java.io.File（Android 侧为 Uri），契约里是 Any? ⇒ jvmSharedMain 不见 java.awt / java.io.File。
package com.gimw.arco.data.transfer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/**
 * 导出：`FileDialog(SAVE)` 选保存路径 ⇒ 句柄 = 所选 [File]（默认名填 UI 传入的 fileName）。
 * 🔴 取消 ⇒ 不调 onPicked（契约语义，Android 侧 uri==null 同此），既不报错也不静默成功。
 */
@Composable
internal actual fun rememberBackupExportPicker(onPicked: (Any?) -> Unit): (String) -> Unit {
    val title = stringResource(Res.string.my_export_action)
    val scope = rememberCoroutineScope()
    return remember(title, scope) {
        { fileName ->
            // FileDialog.show() 会阻塞调用线程直到用户确认/取消 ⇒ 必须离开组合线程（EDT/UI 线程）。
            scope.launch(Dispatchers.IO) {
                pickFile(FileDialog.SAVE, title, fileName)?.let(onPicked)
            }
        }
    }
}

/** 导入：`FileDialog(LOAD)` 选文件 ⇒ 句柄 = 所选 [File]；取消同导出（不调 onPicked）。 */
@Composable
internal actual fun rememberBackupImportPicker(onPicked: (Any?) -> Unit): (Array<String>) -> Unit {
    val title = stringResource(Res.string.my_import_action)
    val scope = rememberCoroutineScope()
    return remember(title, scope) {
        { _ ->
            scope.launch(Dispatchers.IO) {
                pickFile(FileDialog.LOAD, title, null)?.let(onPicked)
            }
        }
    }
}

/**
 * 阻塞式文件选择。返回值三态：
 * - 用户确认 ⇒ 所选 [File]；
 * - **取消 ⇒ null**（AWT 在取消后把 file/directory 置 null，与 Android 侧 uri==null 同语义：不是错误、也不静默成功）；
 * - 选择器本身不可用（无显示器/无 AWT，HeadlessException 等）⇒ 记警告后 null —— 契约没有「选择器故障」通道
 *   （Android SAF 同样没有），上层表现为「点了没反应」，故障细节留在日志。
 */
private fun pickFile(mode: Int, title: String, suggestedName: String?): File? = try {
    val dialog = FileDialog(ownerFrame(), title, mode).apply {
        isModal = true
        if (suggestedName != null) file = suggestedName
    }
    dialog.isVisible = true
    backupHandleOf(dialog.directory, dialog.file)
} catch (e: Exception) {
    ArcoLog.w(PICKER_TAG, "文件选择器不可用", e)
    null
}

/** 「目录 + 文件名」→ 句柄的纯规则：任一为 null（取消）⇒ null。抽出来便于单测（真对话框需人工复测）。 */
internal fun backupHandleOf(directory: String?, name: String?): File? =
    if (directory == null || name == null) null else File(directory, name)

private fun ownerFrame(): Frame? = Frame.getFrames().firstOrNull { it.isShowing }

private const val PICKER_TAG = "BackupPicker"

internal actual suspend fun readBackupBytes(handle: Any?): ByteArray = withContext(Dispatchers.IO) {
    val file = backupFileOf(handle)
    // 🔴 2026-10-25 审计 C5：读入内存前先查文件长度，超大文件直接拒绝（OOM 防线，契约见 BACKUP_MAX_BYTES）。
    if (file.length() > BACKUP_MAX_BYTES) {
        error("备份文件超过大小上限")
    }
    file.readBytes()
}

/**
 * Android 侧走 `openOutputStream(uri, "wt")`（截断重写），桌面 `File.writeBytes` 同为 truncate + write ⇒ 等价。
 * 目录由用户在 SAVE 对话框里选定，父目录必然存在，故不 mkdirs。
 */
internal actual suspend fun writeBackupBytes(handle: Any?, bytes: ByteArray) = withContext(Dispatchers.IO) {
    backupFileOf(handle).writeBytes(bytes)
}

private fun backupFileOf(handle: Any?): File =
    handle as? File ?: error("备份句柄不是桌面 File：$handle")

/**
 * 桌面「分享」无对等语义（Android = FileProvider + ACTION_SEND chooser）⇒ 不做二次复制到缓存，
 * 返回 null 让调用方回退直接分享原句柄。
 */
internal actual fun copyBackupForShare(handle: Any?, fileName: String): Any? = null

/**
 * 桌面「打开所在文件夹」替代「分享」（W7c 主代理归属裁定）：导出的 `.arco` 文件**已在用户所选路径**，
 * 桌面没有 ACTION_SEND 那种「交给别的 App」的语义 ⇒ 分享动作在桌面呈现为「在资源管理器里定位到它」。
 *
 * 句柄 = 导出时的 [File]（[copyBackupForShare] 返回 null ⇒ 上层传入原始句柄）。打开其父目录；
 * 选择器/桌面 API 不可用（无 AWT、无 OPEN 支持）⇒ catch 后经 [ArcoRuntime.toast] 给可读提示，绝不抛。
 * 🔴 Android 侧走 FileProvider 分享，本 actual 不影响其行为。
 */
@Composable
internal actual fun rememberBackupShare(): (Any?, String) -> Unit {
    val failureText = stringResource(Res.string.my_open_folder_failed)
    return remember(failureText) {
        { handle, _ ->
            val file = handle as? File
            val target = file?.parentFile?.takeIf { it.exists() } ?: file
            val reason = when {
                file == null -> "句柄不是桌面文件"
                target == null -> "路径不可用"
                else -> runCatching {
                    check(java.awt.Desktop.isDesktopSupported()) { "系统不支持打开文件夹" }
                    val desktop = java.awt.Desktop.getDesktop()
                    check(desktop.isSupported(java.awt.Desktop.Action.OPEN)) { "系统没有打开文件夹的入口" }
                    desktop.open(target)
                }.exceptionOrNull()?.message
            }
            if (reason != null) ArcoRuntime.platform.toast("$failureText：$reason")
        }
    }
}
