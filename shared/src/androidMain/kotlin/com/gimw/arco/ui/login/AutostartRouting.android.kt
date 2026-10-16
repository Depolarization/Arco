// 自启管理页跳转的 Android actual：候选 ComponentName 表与回落顺序**逐字照迁移前**（W5d 只把 Context 来源
// 从调用点参数改成壳装好的 appContextOf(null)，机制本身未动）。
package com.gimw.arco.ui.login

import android.content.ComponentName
import android.content.Intent
import com.gimw.arco.platform.appContextOf

internal actual fun openAutostartSettings(): Boolean {
    val context = appContextOf(null)
    val candidates = listOf(
        Intent().apply {
            component = ComponentName(
                "com.miui.securitycore",
                "com.miui.permcenter.autostart.AutoStartManagementActivity",
            )
        },
        Intent().apply {
            component = ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppManage",
            )
        },
        Intent().apply {
            component = ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.startupapp.StartupAppListActivity",
            )
        },
        Intent().apply {
            component = ComponentName(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
            )
        },
    )
    for (intent in candidates) {
        if (context.packageManager.resolveActivity(intent, 0) != null) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return true
            } catch (_: Exception) {
                continue
            }
        }
    }
    return false
}
