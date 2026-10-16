package com.gimw.arco.platform

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 桌面端一次性提示总线（W7c）：`PlatformEnv.toast` 的桌面实现把消息投递到这里，
 * 桌面壳用共享层的 [com.gimw.arco.ui.components.ArcoSnackbarHost] 在窗口内消费成 Snackbar。
 *
 * 🔴 为什么是总线而非直接持有 SnackbarHostState：`toast` 契约（PlatformEnv.toast）从**非组合**的协程里调用，
 * 拿不到 Compose 的 state；Android 侧用框架级 `Toast` 天然全局，桌面没有对等物 ⇒ 用一条进程内流补齐「全局」语义，
 * 由窗口壳单点消费。共享 UI 各屏自己的 `SnackbarHostState.showSnackbar` 不走这条路（它们是组合内的局部提示）。
 *
 * extraBufferCapacity 让无挂起生产者（`toast` 是同步方法）也能 `tryEmit`；壳始终有一个收集者，正常不丢。
 */
object DesktopToastSink {
    private val _flow = MutableSharedFlow<String>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val flow: SharedFlow<String> = _flow.asSharedFlow()

    /** 非挂起投递（`PlatformEnv.toast` 是同步契约，调用方可能在任意线程）。 */
    fun post(message: String) {
        _flow.tryEmit(message)
    }
}
