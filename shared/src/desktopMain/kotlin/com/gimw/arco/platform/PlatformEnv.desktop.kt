package com.gimw.arco.platform

import java.awt.Desktop
import java.io.File
import java.net.URI

// ⚠️ 版本号来源（用户裁决③：桌面复用 Android 的版本号）。
// 值取自 :app/build.gradle.kts 的 defaultConfig.versionName / versionCode（当前 "1.0.0" / 3）。
// 🔴 改版本时同步改两处：① :app defaultConfig；② 本文件两个 DESKTOP_* 常量。
// 桌面走 release 基线，不带 Android debug 变体的 "-debug" 后缀。
private const val DESKTOP_VERSION_NAME = "1.0.0"
private const val DESKTOP_VERSION_CODE = 3

/**
 * 桌面（Windows）平台环境 actual（W7a）。
 *
 * 数据根目录 = `%APPDATA%\Arco`（用户裁决①，Windows 惯例）；`APPDATA` 缺失时回退 `~/.arco`
 * （仍落在 user.home 下的应用私有子目录，不污染 home 根）。目录不存在即创建。
 *
 * 🔴 [dataStorePath] 与 Android 同构：`<filesDir>/datastore/<name>`（`name` 已含 `.preferences_pb`
 * 后缀，见 jvmSharedMain `ArcoDataStores`），两端 DataStore 落点结构一致。
 */
class DesktopPlatformEnv : PlatformEnv {

    private val filesDir: File = resolveFilesDir().also { it.mkdirs() }

    override val platformName: String = "windows"

    override val versionName: String = DESKTOP_VERSION_NAME

    override val versionCode: Int = DESKTOP_VERSION_CODE

    override fun filesDirPath(): String = filesDir.absolutePath

    override fun dataStorePath(name: String): String =
        File(File(filesDir, DATASTORE_SUBDIR), name).absolutePath

    /**
     * 系统默认浏览器打开链接。Desktop 不可用 / 不支持 BROWSE / browse 抛异常（无默认浏览器、URI 非法）
     * 一律 catch 后返回 **false**（绝不抛），调用方据此给「没有浏览器」可读提示。
     */
    override fun openUrl(url: String): Boolean = runCatching {
        if (!Desktop.isDesktopSupported()) return false
        val desktop = Desktop.getDesktop()
        if (!desktop.isSupported(Desktop.Action.BROWSE)) return false
        desktop.browse(URI(url))
        true
    }.getOrDefault(false)

    /**
     * W7a 最小实现：落 [ArcoLog]。桌面没有 Toast，窗口内 Snackbar 提示归 W7c 接共享层
     * （PlatformEnv.toast 契约已在，届时换成 UI 通路，本方法签名不变）。
     */
    override fun toast(message: String) {
        ArcoLog.i(TOAST_TAG, message)
    }

    companion object {
        private const val TOAST_TAG = "ArcoToast"
        private const val DATASTORE_SUBDIR = "datastore"
        private const val APP_DIR_NAME = "Arco"

        /**
         * 解析数据根目录：优先 `%APPDATA%\Arco`（Windows 惯例）；`APPDATA` 缺失/空白时回退 `~/.arco`。
         * 纯路径推导，不建目录（[mkdirs] 由实例构造时统一执行），便于单测用临时目录覆盖。
         */
        internal fun resolveFilesDir(): File {
            val appData = System.getenv("APPDATA")
            return if (!appData.isNullOrBlank()) {
                File(appData, APP_DIR_NAME)
            } else {
                File(System.getProperty("user.home"), ".arco")
            }
        }
    }
}

/** 桌面端单调毫秒：进程内单调，足以支撑墙钟回拨检测（无 SystemClock）。 */
actual fun elapsedRealtimeMillis(): Long = System.nanoTime() / 1_000_000L
