// 系统返回键接管的共享侧契约：`androidx.activity.compose.BackHandler` 在 Google 的 activity-compose
// 里**没有 JVM/desktop 变体**（实测 :shared:compileKotlinDesktop 解析不到，JetBrains republish 亦无可用版本），
// 故共享侧只声明意图，Android actual 仍走 BackHandler（行为逐字不变），桌面 actual 为空实现。
package com.gimw.arco.ui.login

import androidx.compose.runtime.Composable

/** [enabled] 时接管系统返回键（登录页仅在「添加账号」叠加层接管；首登墙保持系统默认）。 */
@Composable
internal expect fun OnSystemBack(enabled: Boolean, onBack: () -> Unit)
