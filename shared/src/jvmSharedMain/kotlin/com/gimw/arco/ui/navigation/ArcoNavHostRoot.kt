// 导航根的**平台契约**（W7d，主代理裁决方案 C）。
// 🔴 为什么必须分平台：androidx navigation-compose 2.9.8 在 desktop/JVM 类路径上只解析到
//    navigation-compose-jvmstubs（桩）——`rememberNavController`/`NavHost`/`composable` 编译期能过、
//    运行期抛 `NotImplementedError: Implemented only in JetBrains fork`；`org.jetbrains.compose.navigation`
//    在 Maven Central numFound=0，官方桌面导航要 CMP 1.10（Navigation 3）。工程钉死 CMP 1.8.2 且不引新依赖
//    ⇒ 只有「路由」这一层按平台分开，页面内容仍全部走 jvmSharedMain 的共享 Screen（零业务分叉）。
// 两端 actual：
//    · androidMain/ArcoNavHostRoot.android.kt —— 转发到逐字未改的 NavGraph 原件（同目录 ArcoNavHost.kt）；
//    · desktopMain/ArcoNavHostRoot.desktop.kt —— state 驱动的桌面导航壳。
package com.gimw.arco.ui.navigation

import androidx.compose.runtime.Composable

/**
 * 登录后主界面的导航根。签名与迁移前的 `ArcoNavHost()` 一致（零参 @Composable），调用点只有 AppGate。
 * 两端可见行为对齐：四 Tab、窗宽 ≥840dp 换 NavigationRail、二级页（about/seasons）隐藏导航条 + 返回箭头、
 * 换账号重建整套路由、切 Tab 不重置各页状态。
 */
@Composable
internal expect fun ArcoNavHostRoot()
