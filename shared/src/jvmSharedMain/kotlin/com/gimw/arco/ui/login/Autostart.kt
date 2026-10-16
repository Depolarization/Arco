// 自启（保活）交互的共享侧契约：「跳到厂商自启管理页」是国产 ROM 的 Intent 机制，桌面端没有对应物。
package com.gimw.arco.ui.login

/**
 * 打开厂商自启管理页；**没有可跳转的入口时返回 false**（AppGate 据此给用户一条可读提示，
 * 而不是静默失败）。Android actual = 迁移前的候选 ComponentName 逐字逻辑；桌面恒 false（W7）。
 */
internal expect fun openAutostartSettings(): Boolean
