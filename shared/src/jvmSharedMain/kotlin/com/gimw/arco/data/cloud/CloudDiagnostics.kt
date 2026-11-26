package com.gimw.arco.data.cloud

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * 云端诊断环形日志（2026-11-15，加固报告 §5.2 / T11 失败可见化的本机兜底面）。
 *
 * 🔴 2026-11-15 用户裁决：关于页的「云端诊断」UI 条目已移除——本环降级为**纯内部记录**
 * （无任何用户可见面）；记录逻辑保留，供日志观测与将来需要时再挂 UI。
 *
 * ②类（永不可达 supabase）用户的服务端不可见失败，当前可见通道 = 天梯页错误态的动作导向文案
 * （[CloudException] 固定文案，经 LadderViewModel._errorDetail 上浮）。
 *
 * 记录内容：时间戳 + 事件短句（异常固定文案，天然脱敏；凭据/URL/JWT 纪律不变）。
 */
object CloudDiagnostics {

    private const val CAPACITY = 120
    private val lines = ArrayDeque<String>(CAPACITY)
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    /** 事件入环（同步、无 IO、永不抛出）。[line] 建议 = CloudException 固定文案或短码句。 */
    fun record(line: String) {
        try {
            synchronized(lines) {
                if (lines.size >= CAPACITY) lines.removeFirst()
                lines.addLast("${stamp.format(Date())} $line")
            }
        } catch (_: Exception) {
            // 诊断自身绝不影响主链路
        }
    }

    /** 全量导出（环内按时间正序）。空环返回 null（UI 据此显示空态）。 */
    fun snapshot(): String? = synchronized(lines) {
        if (lines.isEmpty()) null else lines.joinToString("\n")
    }

    /** 最近一条（无则 null）——UI 摘要行用。 */
    fun lastLine(): String? = synchronized(lines) { lines.lastOrNull() }

    fun clear() = synchronized(lines) { lines.clear() }
}
