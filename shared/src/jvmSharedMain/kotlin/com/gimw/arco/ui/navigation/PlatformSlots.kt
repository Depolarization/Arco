// 平台壳注入的「屏槽位」（W5d）：ArcoNavHost 已迁入共享层，但它驱动的一级页里
// 「我的」页（含 heat 卡片，依赖 heat/detail 数据链路）按 2026-10-16 用户裁决**仍留在 :app**（归 W5e）。
// 源集方向是 androidMain → jvmSharedMain，共享侧看不见 :app ⇒ 只认槽位，不认识具体是哪一页。
package com.gimw.arco.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** 「我的」页槽位：入参 = 打开「关于」页的动作。默认空白 = 该平台壳本轮没有这一页（桌面端 W5e/W7 补）。 */
val LocalMyScreen = staticCompositionLocalOf<@Composable (onAbout: () -> Unit) -> Unit> { { } }
