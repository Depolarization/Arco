package com.gimw.arco.data.backup

import kotlinx.serialization.json.Json

/**
 * 备份 JSON 的纯编解码（🔴 零 Android 依赖，可纯 JVM 单测）。
 *
 * 只做「字符串 ↔ [BackupFile]」的无损转换：
 * - [encode] 关 pretty、`encodeDefaults=true`（`format`/`schemaVersion` 也要落进文件，导入侧才认得）。
 * - [decode] `ignoreUnknownKeys` + `isLenient`，解析失败抛带可读信息的 [IllegalArgumentException]。
 *
 * `schemaVersion` 门禁**不**在这里做（保持 decode 语义单一）：由上层读完后自行比对
 * [SUPPORTED_SCHEMA_VERSION]，好把「JSON 损坏」和「版本不认识」映射成不同的固定文案（派单 §四）。
 */
object BackupCodec {
    const val FORMAT = "arco-backup"
    const val SUPPORTED_SCHEMA_VERSION = 1

    private val encodeJson = Json { prettyPrint = false; encodeDefaults = true }
    private val decodeJson = Json { ignoreUnknownKeys = true; isLenient = true }

    fun encode(b: BackupFile): String = encodeJson.encodeToString(BackupFile.serializer(), b)

    fun decode(text: String): BackupFile =
        try {
            decodeJson.decodeFromString(BackupFile.serializer(), text)
        } catch (e: Exception) {
            throw IllegalArgumentException("备份文件不是有效的 Arco 备份 JSON", e)
        }
}
