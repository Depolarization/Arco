// 四态构成分段条（规格 §8.0.4）：win/lose/finished/unfinished 按计数比例分段，高 12dp，Canvas 自绘。
// 🔴 0 计数段不占位；总数 N=0 时整条不画（空态交调用方处理）。
// 🔴 组件本身不含图例/文字——图例由调用方用「文字 + 计数 + 百分比」组装，保证颜色不是唯一信息载体。
// 配色口径：win=语义绿、lose=语义红（仅此两档上红绿）；
//   完成 = onSurfaceVariant 100%、未完成 = onSurfaceVariant 50% alpha（中性结果同色系分深浅两档，不染红绿）。
package com.gimw.arco.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.gimw.arco.ui.theme.LocalSemanticColors

@Composable
fun SegmentedBar(
    win: Int,
    lose: Int,
    finished: Int,
    unfinished: Int,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalSemanticColors.current
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val total = win + lose + finished + unfinished

    Canvas(modifier = modifier.fillMaxWidth().height(12.dp)) {
        if (total <= 0) return@Canvas

        val segments = listOf(
            win to semantic.win,
            lose to semantic.lose,
            finished to neutral,
            unfinished to neutral.copy(alpha = 0.5f),
        ).filter { it.first > 0 }

        val gap = with(density) { 1.dp.toPx() }
        val usable = size.width - gap * (segments.size - 1)
        var x = 0f
        segments.forEach { (count, color) ->
            val width = usable * count / total
            drawRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(width, size.height),
            )
            x += width + gap
        }
    }
}
