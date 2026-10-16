package com.gimw.arco

import android.app.Application
import com.gimw.arco.platform.AndroidPlatformEnv
import com.gimw.arco.platform.ArcoRuntime

/**
 * 进程壳：唯一的 [ArcoRuntime.install] 入口（PlatformEnv 的 KDoc 要求「平台壳在最早」装好）。
 *
 * 🔴 W5d 起这是**必需**而不是可选：AppGate/GateViewModel 迁入 jvmSharedMain 后，:app 再没有
 * 任何地方向共享工厂传 Context，而 androidMain 的 `Any?` 容错工厂全靠 AndroidPlatformEnv 构造时
 * 记下的 applicationContext 兜底（`appContextOf(null)`）⇒ 不在这里装，冷启动第一步就 fail-fast。
 */
class ArcoApp : Application() {

    override fun onCreate() {
        super.onCreate()
        ArcoRuntime.install(AndroidPlatformEnv(this))
    }
}
