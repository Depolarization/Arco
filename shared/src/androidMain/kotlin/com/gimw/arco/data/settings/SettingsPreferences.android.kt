// android 侧工厂：保留 `SettingsPreferences(context)` 这一旧调用形态，使禁改的 ui / ViewModel 调用点零改动。
// 先确保 PlatformEnv 已装（ArcoDataStores 建实例时要 dataStorePath），再走 jvmSharedMain 的无参构造。
// install 幂等（首个胜出），且 env 内部统一取 applicationContext ⇒ 与老委托一致，pb 落点逐字节不变。
package com.gimw.arco.data.settings

import android.content.Context
import com.gimw.arco.platform.AndroidPlatformEnv
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.appContextOf

actual fun SettingsPreferences(context: Any?): SettingsPreferences {
    if (context is Context) ArcoRuntime.install(AndroidPlatformEnv(context))
    return SettingsPreferences()
}
