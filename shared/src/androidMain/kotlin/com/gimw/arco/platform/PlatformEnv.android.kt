package com.gimw.arco.platform

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.datastore.preferences.preferencesDataStoreFile

/**
 * 🔴 W5b：androidMain 各 `Any?` 容错工厂共用的「取应用 Context」口径。
 *
 * 共享 UI（jvmSharedMain）没有 `LocalContext`，只能把平台无关句柄（[PlatformEnv]，甚至 null）传给
 * 同名工厂 ⇒ 工厂必须能从别处拿到真正的 Context。[AndroidPlatformEnv] 在 `ArcoRuntime.install` 的唯一入口
 * 记下 applicationContext（其内部本就是它），工厂据此兜底；兜底也取不到 = 壳还没装就构造依赖 ⇒ fail-fast。
 */
@Volatile
private var appContextHolder: Context? = null

internal fun appContextOf(context: Any?): Context =
    if (context is Context) {
        context.applicationContext.also { appContextHolder = it }
    } else {
        requireNotNull(appContextHolder) {
            "Android 侧工厂未拿到 Context 且 PlatformEnv 尚未安装：请先在壳侧用 Context 构造任一依赖"
        }
    }

/**
 * Android 平台环境 actual。持 applicationContext，路径/版本/openUrl/toast 全部由它派生。
 *
 * 🔴 [dataStorePath] 直接复用 AndroidX `preferencesDataStore(name=...)` 委托同一份 `preferencesDataStoreFile`，
 * 保证迁移到 preferences-core 后与老用户盘上既有 pb 文件**逐字节同路径**，设置不丢。
 */
class AndroidPlatformEnv(context: Context) : PlatformEnv {

    private val app = context.applicationContext.also { appContextHolder = it }

    override val platformName: String = "android"

    override val versionName: String
        get() = packageInfo().versionName ?: ""

    @Suppress("DEPRECATION")
    override val versionCode: Int
        get() = packageInfo().versionCode

    /** 调试构建判据取自 debuggable 标志;读不到 context/applicationInfo 兜底 false(release 语义安全),绝不抛。 */
    override val isDebug: Boolean
        get() = runCatching {
            (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        }.getOrDefault(false)

    private fun packageInfo() =
        app.packageManager.getPackageInfo(app.packageName, 0)

    override fun filesDirPath(): String = app.filesDir.absolutePath

    override fun dataStorePath(name: String): String =
        app.preferencesDataStoreFile(name).absolutePath

    override fun openUrl(url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { app.startActivity(intent) }.isSuccess
    }

    override fun toast(message: String) {
        Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
    }
}

/** 🔴 仍用 SystemClock.elapsedRealtime()，与已装机凭据里的 updatedAtElapsedRealtime 锚点同源（不回归）。 */
actual fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
