package com.gimw.arco.data.settings

import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv

/**
 * 桌面端 `Any?` 工厂 actual（W5b）：桌面没有 Context，参数一律忽略；
 * 只负责在取实例前确保 [ArcoRuntime] 装了 [DesktopPlatformEnv]（install 幂等，首个胜出）。
 * 真接线（DataStore 落点/凭据/同玩）在 W7 细化，本单只求**可编译**。
 */
actual fun SettingsPreferences(context: Any?): SettingsPreferences {
    ArcoRuntime.install(DesktopPlatformEnv())
    return SettingsPreferences()
}
