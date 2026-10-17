package com.gimw.arco.platform

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * desktop actual：stdout 打印（W7a 加时间戳与级别前缀，与 Android logcat 的「时刻/级别/标签」形态对齐）。
 * 单行格式：`<yyyy-MM-dd HH:mm:ss.SSS> <LEVEL>/<tag>: <msg>`；`w(msg, throwable)` 追加异常摘要。
 *
 * 🔴 调试构建（ARCO_DEBUG=1）在 println **之后**额外落盘（用户 2026-10-17 裁决：仅调试阶段落盘，
 * 正式版一个字节都不写）。jpackage 打包版从资源管理器启动没有控制台 ⇒ println 全部消失；落盘留痕是
 * 线上排障的唯一痕迹（「手动同步静默失败」曾因此查不下去）。stdout 行为逐字不变（自检仍要求 println）。
 *
 * 落盘约定：目录 `%APPDATA%\Arco\logs\`（缺 APPDATA 退 `~\.arco\logs\`），按天切 `arco-yyyy-MM-dd.log`，
 * 只保留最近 [RETAIN_LOG_FILES] 个。所有 I/O `synchronized` + `runCatching` 兜底，创建/写失败静默降级为
 * 只 println——日志绝不把 App 弄崩。这里直接读 env（而非 `ArcoRuntime.platform.isDebug`），语义等价，
 * 且避免平台壳未装时 `error()` 把日志路径本身弄崩。
 */
actual object ArcoLog {
    private val TS: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** 仅调试构建落盘；release（无 ARCO_DEBUG=1）恒 false ⇒ 不写文件。 */
    private val fileSinkEnabled: Boolean = System.getenv("ARCO_DEBUG") == "1"

    private const val LOG_PREFIX = "arco-"
    private const val LOG_SUFFIX = ".log"
    private const val APP_DIR_NAME = "Arco"
    private const val LOGS_SUBDIR = "logs"
    private const val RETAIN_LOG_FILES = 7

    private val lock = Any()

    private var writer: Writer? = null

    private var writerDay: String? = null

    private fun line(level: String, tag: String, msg: String): String =
        "${LocalDateTime.now().format(TS)} $level/$tag: $msg"

    actual fun d(tag: String, msg: String) { val l = line("D", tag, msg); println(l); appendToFile(l) }
    actual fun i(tag: String, msg: String) { val l = line("I", tag, msg); println(l); appendToFile(l) }
    actual fun w(tag: String, msg: String) { val l = line("W", tag, msg); println(l); appendToFile(l) }
    actual fun e(tag: String, msg: String) { val l = line("E", tag, msg); println(l); appendToFile(l) }
    actual fun w(tag: String, msg: String, throwable: Throwable?) {
        val suffix = throwable?.let { " | $it" } ?: ""
        val l = line("W", tag, msg) + suffix
        println(l)
        appendToFile(l)
    }

    /** 调试期把与 stdout 逐字相同的一行追加到当天日志文件；release / 任何 I/O 异常都静默跳过。 */
    private fun appendToFile(line: String) {
        if (!fileSinkEnabled) return
        synchronized(lock) {
            runCatching {
                val today = LocalDate.now().format(DAY)
                if (writerDay != today) {
                    val dir = resolveLogDir()
                    // 目录不存在则创建；创建失败且仍不是可用目录 ⇒ 静默降级（只 println）。
                    if (!dir.isDirectory && !dir.mkdirs()) return@synchronized
                    runCatching { writer?.close() }
                    writer = OutputStreamWriter(
                        FileOutputStream(File(dir, "$LOG_PREFIX$today$LOG_SUFFIX"), true),
                        Charsets.UTF_8,
                    )
                    writerDay = today
                    pruneOldLogs(dir)
                }
                writer?.apply {
                    write(line)
                    write(System.lineSeparator())
                    flush()
                }
            }
        }
    }

    /** 数据根目录下 `logs`：优先 `%APPDATA%\Arco\logs`，缺 APPDATA 退 `~\.arco\logs`（与 DesktopPlatformEnv 同源）。 */
    private fun resolveLogDir(): File {
        val appData = System.getenv("APPDATA")
        val root = if (!appData.isNullOrBlank()) File(appData, APP_DIR_NAME)
        else File(System.getProperty("user.home"), ".arco")
        return File(root, LOGS_SUBDIR)
    }

    /**
     * 新建当天文件时顺手清理：只删匹配 `arco-*.log` 的文件，按文件名（含 yyyy-MM-dd，字典序=时间序）
     * 降序保留最近 [RETAIN_LOG_FILES] 个（含刚建的当天文件），更早的删除。单个删除失败不影响其余。
     */
    private fun pruneOldLogs(dir: File) {
        val logs = dir.listFiles { f: File ->
            f.isFile && f.name.startsWith(LOG_PREFIX) && f.name.endsWith(LOG_SUFFIX)
        } ?: return
        logs.sortedByDescending { it.name }.drop(RETAIN_LOG_FILES).forEach { runCatching { it.delete() } }
    }
}
