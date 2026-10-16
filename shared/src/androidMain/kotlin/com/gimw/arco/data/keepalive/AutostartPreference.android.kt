// android 侧工厂：保留 `AutostartPreference(context)` 旧调用形态（AppGate 在用）。
package com.gimw.arco.data.keepalive

import android.content.Context
import com.gimw.arco.platform.AndroidPlatformEnv
import com.gimw.arco.platform.ArcoRuntime

fun AutostartPreference(context: Context): AutostartPreference {
    ArcoRuntime.install(AndroidPlatformEnv(context))
    return AutostartPreference()
}
