// 桌面进程常驻前台，没有 WorkManager 式的后台保活需求 ⇒ 空实现（W7 若做「开机自启」另立契约）。
package com.gimw.arco.data.keepalive

internal actual fun scheduleKeepAlive() = Unit

internal actual fun cancelKeepAlive() = Unit
