// KPI 瓦片（规格 §8.0.2 / §8.0.3）：Card 12dp 圆角、内 padding 16dp；
// 数值 headlineMedium(28/36) + tnum 等宽（防刷新抖动），标签 labelMedium onSurfaceVariant。
// 🔴 哑组件：数值/标签全靠参数传入（已是格式化后的字符串），组件内无中文、无硬编码。
package com.gimw.arco.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun KpiTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(ArcoShapes.card),
        colors = CardDefaults.cardColors(),
    ) {
        Column(modifier = Modifier.padding(ArcoSpacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(ArcoSpacing.xs))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 🔴 数字绝不截断：窄屏 + 大字体 + 四位数会超出瓦片宽。实测后按比例缩小字号（下限 12sp），
            //    仍保持单行、不加省略号；lineHeight 不缩放 ⇒ 瓦片高度与相邻格一致，网格不会被撑高。
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val measurer = rememberTextMeasurer()
                val baseStyle = MaterialTheme.typography.headlineMedium.tabularNumbers()
                val widthPx = constraints.maxWidth
                val style = remember(value, measurer, widthPx, baseStyle) {
                    val measuredPx = measurer.measure(
                        text = AnnotatedString(value),
                        style = baseStyle,
                        softWrap = false,
                        maxLines = 1,
                    ).size.width
                    baseStyle.copy(
                        fontSize = fittedKpiFontSizeSp(
                            baseFontSizeSp = baseStyle.fontSize.value,
                            measuredWidthPx = measuredPx,
                            availableWidthPx = widthPx,
                        ).sp,
                    )
                }
                Text(
                    text = value,
                    style = style,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

/**
 * 数值自适应字号：能放下就原样返回；放不下按可用宽度比例缩小，下限 [minFontSizeSp]。
 * 纯函数（无 Compose 依赖），供单测钉死「绝不截断」的宽度行为。
 */
internal fun fittedKpiFontSizeSp(
    baseFontSizeSp: Float,
    measuredWidthPx: Int,
    availableWidthPx: Int,
    minFontSizeSp: Float = 12f,
): Float {
    if (baseFontSizeSp <= 0f || availableWidthPx <= 0 || measuredWidthPx <= availableWidthPx) {
        return baseFontSizeSp
    }
    val scaled = baseFontSizeSp * availableWidthPx.toFloat() / measuredWidthPx * 0.98f
    return scaled.coerceAtLeast(minFontSizeSp)
}
