// 桌面端没有系统返回键：窗口关闭由 OS 壳处理（W7），这里不接管任何按键 ⇒ 空实现。
package com.gimw.arco.ui.login

import androidx.compose.runtime.Composable

@Composable
internal actual fun OnSystemBack(enabled: Boolean, onBack: () -> Unit) = Unit
