package com.gimw.arco.data.local

import android.content.Context

/**
 * `:app` 既有调用点全部是 `LocalRepository(app)`（AppGate / 四个 ViewModel / SyncOrchestrator），
 * 它们只 import 了 `LocalRepository` 这个名字 ⇒ 类名 + 同名工厂函数并存即可零改动继续编译
 * （先例：`kotlinx.coroutines.CoroutineScope`）。库本身仍由 androidMain 的 Context 取。
 */
fun LocalRepository(context: Context): LocalRepository =
    LocalRepository(ArcoDatabase.getInstance(context))
