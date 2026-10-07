// 五态结果标签（规格 §8.0.1 唯一实现）：WIN/LOSE/FINISHED/UNFINISHED/null(=UNKNOWN)。
// 🔴 无障碍硬要求：文字 + 图标同时出现，语义色仅作前景（不填满），不得仅靠颜色传达结果。
// 🔴 图标用 material-icons-extended 矢量（禁 ✓✕●○? 文字字形）；组件内无中文、无硬编码文案。
// 标签文案与内容描述由调用方传入，组件是哑组件（结果键仅用于分支，非展示字符串）。
package com.gimw.arco.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gimw.arco.ui.theme.LocalSemanticColors

// 结果键 = §2.1 / LevelFieldMapping 的枚举值（WIN/LOSE/FINISHED/UNFINISHED），null → UNKNOWN。
// 仅用于分支判断，不参与任何文案展示。
private const val RESULT_WIN = "WIN"
private const val RESULT_LOSE = "LOSE"
private const val RESULT_FINISHED = "FINISHED"
private const val RESULT_UNFINISHED = "UNFINISHED"

@Immutable
private data class ResultVisual(
    val foreground: Color,
    val borderColor: Color,
    val dashed: Boolean,
    val icon: ImageVector,
)

@Composable
fun ResultTag(
    result: String?,
    label: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = label,
) {
    val semantic = LocalSemanticColors.current
    val scheme = MaterialTheme.colorScheme
    val neutral = scheme.onSurfaceVariant
    val hairline = scheme.outlineVariant

    val visual = when (result) {
        RESULT_WIN -> ResultVisual(semantic.win, semantic.win, false, Icons.Outlined.Check)
        RESULT_LOSE -> ResultVisual(semantic.lose, semantic.lose, false, Icons.Outlined.Close)
        RESULT_FINISHED -> ResultVisual(neutral, hairline, false, Icons.Outlined.Circle)
        RESULT_UNFINISHED -> ResultVisual(neutral, hairline, true, Icons.Outlined.RadioButtonUnchecked)
        else -> ResultVisual(neutral, hairline, false, Icons.Outlined.HelpOutline)
    }

    // 全圆胶囊：短高度取半为圆角；虚线态用 drawBehind 复刻 1dp 描边（border 修饰符不吃 PathEffect）。
    val shape: Shape = RoundedCornerShape(percent = 50)

    Row(
        modifier = modifier
            .semantics { role = Role.Label }
            .then(
                if (visual.dashed) {
                    Modifier.drawBehind {
                        val strokeW = with(density) { 1.dp.toPx() }
                        val dash = Stroke(
                            width = strokeW,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                            cap = StrokeCap.Butt,
                        )
                        val inset = strokeW / 2f
                        drawRoundRect(
                            color = visual.borderColor,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - inset * 2f, size.height - inset * 2f),
                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                            style = dash,
                        )
                    }
                } else {
                    Modifier.border(1.dp, visual.borderColor, shape)
                }
            )
            .padding(horizontal = ArcoSpacing.sm, vertical = ArcoSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.xs),
    ) {
        Icon(
            imageVector = visual.icon,
            contentDescription = contentDescription,
            tint = visual.foreground,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = visual.foreground,
        )
    }
}
