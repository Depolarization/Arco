// android 侧工厂：保留 `WindowPreferences(context)` 旧调用形态（HomeViewModel / RankViewModel 均在用）。
package com.gimw.arco.data.window

import android.content.Context
import com.gimw.arco.platform.AndroidPlatformEnv
import com.gimw.arco.platform.ArcoRuntime

fun WindowPreferences(context: Context): WindowPreferences {
    ArcoRuntime.install(AndroidPlatformEnv(context))
    return WindowPreferences()
}
