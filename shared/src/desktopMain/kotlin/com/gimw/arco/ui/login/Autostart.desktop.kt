// 桌面端没有「厂商自启管理页」可跳（Windows 开机自启是另一套机制，归 W7）⇒ 恒返回 false，
// 语义与 Android 侧「找不到入口」一致：调用方给可读提示，不会假装已跳成功。
package com.gimw.arco.ui.login

internal actual fun openAutostartSettings(): Boolean = false
