package com.gimw.arco.ui.login

import android.content.ComponentName
import android.content.Context
import android.content.Intent

fun openAutostartSettings(context: Context): Boolean {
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
