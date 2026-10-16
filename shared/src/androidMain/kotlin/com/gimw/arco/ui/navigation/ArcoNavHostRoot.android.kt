// Android actual：只是把 W7d 的 expect 契约接到**逐字未改**的 NavGraph 原件（同目录 ArcoNavHost.kt）。
// 🔴 本文件不做任何路由决策，Android 导航行为与 W7c 之前完全一致（门槛④：原件 rename 100%）。
package com.gimw.arco.ui.navigation

import androidx.compose.runtime.Composable

@Composable
internal actual fun ArcoNavHostRoot() {
    ArcoNavHost()
}
