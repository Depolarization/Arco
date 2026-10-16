package com.gimw.arco.data.window

import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv

/** 桌面端 `Any?` 工厂 actual（W5b）：忽略参数，取实例前确保 PlatformEnv 已装（同桌面端 SettingsPreferences 工厂）。 */
actual fun WindowPreferences(context: Any?): WindowPreferences {
    ArcoRuntime.install(DesktopPlatformEnv())
    return WindowPreferences()
}
