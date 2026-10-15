package com.gimw.arco.data.detail

/**
 * 一条更新日志（`developer_info` → `update_list[]`）。
 *
 * 🔴 content 实测为**空串**（""，2026-10-15）：空串 = 官方没写内容，保留原样 ""，
 * UI 显示为空而非报错；只有**缺键 / JSON null** 才解析成 null（"" 与缺失是两种状态）。
 */
data class UpdateEntry(
    val version: String?,
    val content: String?,
)
