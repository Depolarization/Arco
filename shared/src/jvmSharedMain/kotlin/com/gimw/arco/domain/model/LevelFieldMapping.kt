package com.gimw.arco.domain.model

import java.text.Normalizer

data class LevelFieldMapping(
    val levelId: String,
    val schemaVersion: Int,
    val recordResultField: Int,
    val recordResultMap: Map<Int?, String>,
    val killKeys: List<String>,
    val deathKeys: List<String>,
    val assistKeys: List<String>,
    val valueKind: ValueKind,
)

enum class ValueKind { PER_MATCH }

val LEVEL_FIELD_MAPPINGS: Map<String, LevelFieldMapping> = mapOf(
    "7027512957" to LevelFieldMapping(
        levelId = "7027512957",
        schemaVersion = 2,
        recordResultField = 2,
        recordResultMap = mapOf(
            0 to "FINISHED",
            1 to "WIN",
            2 to "LOSE",
            3 to "UNFINISHED",
            null to "FINISHED",
        ),
        // 米哈游后端 2026-11 将逐局 kv 键名由「击杀」改为「击败」；两者都保留以兼容历史批次。
        killKeys = listOf("击杀", "击败"),
        deathKeys = listOf("阵亡"),
        assistKeys = listOf("助攻"),
        valueKind = ValueKind.PER_MATCH,
    ),
)

fun normalizeKey(raw: String?): String {
    if (raw == null) return ""
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val nfkc = Normalizer.normalize(trimmed, Normalizer.Form.NFKC)
    val halfwidth = nfkc.map { ch ->
        when (ch) {
            '\u3000' -> ' '
            in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
            else -> ch
        }
    }.joinToString("")
    return halfwidth.trim()
}

fun matchSemanticValue(kv: List<Pair<String?, String?>>, keys: List<String>): Int? {
    for (candidate in keys) {
        val normalizedCandidate = normalizeKey(candidate)
        for ((rawKey, rawValue) in kv) {
            if (rawKey == candidate) {
                val parsed = rawValue?.substringBefore('/')?.trim()?.toIntOrNull()
                if (parsed != null) return parsed
            }
        }
        for ((rawKey, rawValue) in kv) {
            if (normalizeKey(rawKey) == normalizedCandidate) {
                val parsed = rawValue?.substringBefore('/')?.trim()?.toIntOrNull()
                if (parsed != null) return parsed
            }
        }
        for ((rawKey, rawValue) in kv) {
            if (normalizeKey(rawKey).contains(normalizedCandidate)) {
                val parsed = rawValue?.substringBefore('/')?.trim()?.toIntOrNull()
                if (parsed != null) return parsed
            }
        }
    }
    return null
}

fun mapResult(resultRaw: Int?, mapping: LevelFieldMapping): String? {
    if (resultRaw == null) {
        return mapping.recordResultMap[null]
    }
    return mapping.recordResultMap[resultRaw]
}
