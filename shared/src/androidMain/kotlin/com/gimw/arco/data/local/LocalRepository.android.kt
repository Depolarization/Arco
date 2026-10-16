package com.gimw.arco.data.local

import com.gimw.arco.platform.appContextOf

/**
 * `:app` 既有调用点全部是 `LocalRepository(app)`（AppGate / 四个 ViewModel / SyncOrchestrator），
 * 它们只 import 了 `LocalRepository` 这个名字 ⇒ 类名 + 同名工厂函数并存即可零改动继续编译
 * （先例：`kotlinx.coroutines.CoroutineScope`）。库本身仍由 androidMain 的 Context 取。
 *
 * 🔴 W5b：参数放宽为 `Any?`（expect 契约在 jvmSharedMain）——共享 UI 传平台无关句柄时
 * 回退到 AndroidPlatformEnv 记下的 application Context，:app 传 Context 的行为逐字不变。
 */
actual fun LocalRepository(context: Any?): LocalRepository =
    LocalRepository(ArcoDatabase.getInstance(appContextOf(context)))
