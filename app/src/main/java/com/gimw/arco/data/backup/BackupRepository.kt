package com.gimw.arco.data.backup

import android.content.Context
import android.net.Uri
import java.io.IOException

/**
 * SAF 文件读写流（规格 §8.5.2 导出/导入）。只负责「uri ↔ UTF-8 文本」这一层，
 * 编解码在 [BackupCodec]、取数/落库在 BackupViewModel，本类不碰 Room、不碰 JSON。
 *
 * 🔴 用 SAF（[ContentResolver] 按 uri 开流），不申请整盘存储权限；uri 由系统选择器授予、临时有效。
 * 调用方须在 IO 线程使用（IO 阻塞）。失败一律抛 [IOException]，由上层映射成固定文案（reason 不进 UI）。
 */
class BackupRepository(private val context: Context) {

    private val resolver get() = context.contentResolver

    /** 覆盖写：`mode="wt"` 截断旧内容，避免二次导出把旧字节残留成脏 JSON。 */
    fun write(uri: Uri, text: String) {
        val stream = resolver.openOutputStream(uri, "wt")
            ?: throw IOException("无法打开输出流：$uri")
        stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    fun read(uri: Uri): String {
        val stream = resolver.openInputStream(uri)
            ?: throw IOException("无法打开输入流：$uri")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}
