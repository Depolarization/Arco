package com.gimw.arco.platform

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * desktop actual：stdout 打印（W7a 加时间戳与级别前缀，与 Android logcat 的「时刻/级别/标签」形态对齐）。
 * 单行格式：`<yyyy-MM-dd HH:mm:ss.SSS> <LEVEL>/<tag>: <msg>`；`w(msg, throwable)` 追加异常摘要。
 */
actual object ArcoLog {
    private val TS: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    private fun line(level: String, tag: String, msg: String): String =
        "${LocalDateTime.now().format(TS)} $level/$tag: $msg"

    actual fun d(tag: String, msg: String) { println(line("D", tag, msg)) }
    actual fun i(tag: String, msg: String) { println(line("I", tag, msg)) }
    actual fun w(tag: String, msg: String) { println(line("W", tag, msg)) }
    actual fun e(tag: String, msg: String) { println(line("E", tag, msg)) }
    actual fun w(tag: String, msg: String, throwable: Throwable?) {
        val suffix = throwable?.let { " | $it" } ?: ""
        println(line("W", tag, msg) + suffix)
    }
}
