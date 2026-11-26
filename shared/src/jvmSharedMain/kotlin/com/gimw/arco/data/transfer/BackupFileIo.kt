// 备份文件 IO 平台契约（W5e，R4 §6.3 的 SAF 半边）。
// 🔴 更正 W3b 误报：该探针声称「BackupFileIo 契约已定义」，实测不存在 —— 本单为真正的新建点。
//
// 覆盖三件事 + 前置两步：导出写入 / 导入读取 / 分享（复制进 cacheDir + 授权 provider、ACTION_SEND chooser），
// 以及 SAF 文档选择器本身（activity-compose 无 desktop 变体，W5d 坑 1 ⇒ 选择器也只能走 expect）。
//
// 🔴 handle 一律 `Any?` 不透明句柄（Android = 所选文档的 Uri），jvmSharedMain 不出现任何 android.* 类型；
// 会话内句柄有效性由 SAF 授权链保证，与原 MyScreen 直连系统内容解析器的口径一致。
package com.gimw.arco.data.transfer

import androidx.compose.runtime.Composable

/** 备份容器 MIME（导出 CreateDocument、导入 OpenDocument、分享 setType 三处共用）。 */
internal const val BACKUP_MIME = "application/octet-stream"

/**
 * 导入读入上限（2026-10-25 审计 C5）：现实备份为 KB–MB 级（千局 ≈ 数 MB），
 * 64 MiB 已留两个数量级余量；超限几乎必然是误选/被诱导选中的巨型文件，
 * 必须在**读入内存之前**拒绝（全量 readBytes + GCM + JSON 三份拷贝会叠加 OOM）。
 * 两端 actual 在 [readBackupBytes] 开头检查声明长度（Android = AssetFileDescriptor，桌面 = File.length）。
 */
internal const val BACKUP_MAX_BYTES: Long = 64L * 1024 * 1024

/** 「导出到」文档选择器：返回 launch(fileName) 句柄；用户确认 ⇒ onPicked(平台句柄)，取消 ⇒ 不调用。 */
@Composable
internal expect fun rememberBackupExportPicker(onPicked: (Any?) -> Unit): (String) -> Unit

/** 「打开」文档选择器：返回 launch(mimeTypes) 句柄；语义同 [rememberBackupExportPicker]。 */
@Composable
internal expect fun rememberBackupImportPicker(onPicked: (Any?) -> Unit): (Array<String>) -> Unit

/** 读 [handle] 指向文件的全部字节（原 inspect 的 openInputStream().readBytes()）。 */
internal expect suspend fun readBackupBytes(handle: Any?): ByteArray

/** 把 [bytes] 以截断重写模式写进 [handle]（原 export 的 openOutputStream(uri, "wt")）。 */
internal expect suspend fun writeBackupBytes(handle: Any?, bytes: ByteArray)

/**
 * 导出产物复制进 cacheDir/backups/[fileName] 并生成授权 provider 的可分享 Uri，供分享二次使用
 * （用户所选 SAF Uri 对第三方应用二次授权不可靠）。复制/授权失败 ⇒ null，调用方回退直接分享原句柄。
 */
internal expect fun copyBackupForShare(handle: Any?, fileName: String): Any?

/** 分享动作工厂：返回 (句柄, chooser 标题) 的分享调用（Android = ACTION_SEND + FLAG_GRANT_READ_URI_PERMISSION）。 */
@Composable
internal expect fun rememberBackupShare(): (Any?, String) -> Unit
