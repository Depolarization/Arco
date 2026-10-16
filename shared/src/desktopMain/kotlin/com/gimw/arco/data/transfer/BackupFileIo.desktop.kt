// BackupFileIo 契约的桌面 actual：占位（W5e 只求可编译；W7 用 AWT FileDialog 实装选择器，
// 分享在桌面暂无对等语义）。选择器 launch 静默不调 onPicked ⇒ 导出/导入按钮点击无后续，与
// W5d QrAlbum/Autostart 桌面占位同口径（不假装能跑）。
package com.gimw.arco.data.transfer

import androidx.compose.runtime.Composable

@Composable
internal actual fun rememberBackupExportPicker(onPicked: (Any?) -> Unit): (String) -> Unit =
    { /* W7: AWT FileDialog(save) */ }

@Composable
internal actual fun rememberBackupImportPicker(onPicked: (Any?) -> Unit): (Array<String>) -> Unit =
    { /* W7: AWT FileDialog(open) */ }

internal actual suspend fun readBackupBytes(handle: Any?): ByteArray =
    throw NotImplementedError("W7: 桌面备份文件读取未实装")

internal actual suspend fun writeBackupBytes(handle: Any?, bytes: ByteArray) {
    throw NotImplementedError("W7: 桌面备份文件写入未实装")
}

internal actual fun copyBackupForShare(handle: Any?, fileName: String): Any? = null

@Composable
internal actual fun rememberBackupShare(): (Any?, String) -> Unit = { _, _ -> }
