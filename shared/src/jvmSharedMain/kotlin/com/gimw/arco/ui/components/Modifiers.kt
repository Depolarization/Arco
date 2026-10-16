// M3 设计系统共享件（规格 §8.0.2 / §8.0.3）：间距令牌 + 等宽数字统一修饰。
// 🔴 哑组件层专用，不 import 任何数据源；数值一律走 tnum，防止刷新时宽度跳动（手册 §3.8）。
package com.gimw.arco.ui.components

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// §8.0.2 间距令牌（xs4 / sm8 / md12 / lg16 / xl24 / xxl32）。组件内一律引用这里，不散写魔数。
object ArcoSpacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
}

// §8.0.3 圆角令牌：Card / 图表容器 = 12dp。
object ArcoShapes {
    val card: Dp = 12.dp
}

// 🔴 等宽数字（tabular numbers）统一入口。
// 注：fontFeatureSettings 属于 TextStyle，Compose 里无法用 Modifier 向子 Text 注入字形，
// 故本 helper 收在 TextStyle 上（`style.tabularNumbers()`），效果与派单意图一致、且真正生效。
fun TextStyle.tabularNumbers(): TextStyle = copy(fontFeatureSettings = "tnum")
