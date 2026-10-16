package com.gimw.arco.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.datastore.preferences.preferencesDataStoreFile

/**
 * Android 平台环境 actual。持 applicationContext，路径/版本/openUrl/toast 全部由它派生。
 *
 * 🔴 [dataStorePath] 直接复用 AndroidX `preferencesDataStore(name=...)` 委托同一份 `preferencesDataStoreFile`，
 * 保证迁移到 preferences-core 后与老用户盘上既有 pb 文件**逐字节同路径**，设置不丢。
 */
class AndroidPlatformEnv(context: Context) : PlatformEnv {

    private val app = context.applicationContext

    override val platformName: String = "android"

    override val versionName: String
        get() = packageInfo().versionName ?: ""

    @Suppress("DEPRECATION")
    override val versionCode: Int
        get() = packageInfo().versionCode

    private fun packageInfo() =
        app.packageManager.getPackageInfo(app.packageName, 0)

    override fun filesDirPath(): String = app.filesDir.absolutePath

    override fun dataStorePath(name: String): String =
        app.preferencesDataStoreFile(name).absolutePath

    override fun openUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }
    }

    override fun toast(message: String) {
        Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
    }
}

/** 🔴 仍用 SystemClock.elapsedRealtime()，与已装机凭据里的 updatedAtElapsedRealtime 锚点同源（不回归）。 */
actual fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
