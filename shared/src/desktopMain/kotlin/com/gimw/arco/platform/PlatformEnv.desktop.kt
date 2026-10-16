package com.gimw.arco.platform

import java.io.File

/**
 * 桌面平台环境最小 actual（本单只求可编译；W7 细化 openUrl/toast/version）。
 *
 * DataStore 落点用 `~/.arco/datastore`，与 Android 侧「files/datastore」结构对齐，均为平台私有目录下的 datastore 子目录。
 */
class DesktopPlatformEnv : PlatformEnv {
    private val root: File = File(File(System.getProperty("user.home"), ".arco"), "datastore").also {
        it.mkdirs()
    }

    override val platformName: String = "desktop"
    override val versionName: String = ""
    override val versionCode: Int = 0
    override fun filesDirPath(): String = root.parentFile?.absolutePath ?: root.absolutePath
    override fun dataStorePath(name: String): String = File(root, name).absolutePath
    override fun openUrl(url: String): Boolean {
        // W7: java.awt.Desktop.browse；现阶段如实报「打不开」，让 UI 的可读提示通路走通。
        return false
    }
    override fun toast(message: String) { println("[toast] $message") }
}

/** 桌面端单调毫秒：进程内单调，足以支撑墙钟回拨检测（无 SystemClock）。 */
actual fun elapsedRealtimeMillis(): Long = System.nanoTime() / 1_000_000L
