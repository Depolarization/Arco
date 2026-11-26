package com.gimw.arco.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * **游玩页数据卡**的统一容器（2026-11-03 抽出）。
 *
 * 版式：卡片 → 内边距 lg → 标题（`titleMedium`，默认 `onSurface`）→ 间距 md → 内容。
 *
 * 🔴 为什么单独抽出来：工程里原本有**三份**同名 `SectionCard`，其中游玩页这份是 `private`，
 *    而热度卡片在 `:app` 模块、跨模块引用不到它，只能去 import「我的」页那份
 *    （`titleSmall` + `primary`）—— 于是同一个页面上「对局走势」与「热度趋势」的标题
 *    字号差一档、颜色一白一紫，用户一眼看出不一致。
 *
 * 🔴 与 `com.gimw.arco.ui.screens.my.SectionCard` 的**区别是刻意的**，不要合并：
 *    · 本组件 = 数据展示卡（大标题、白字），用于游玩页这类「看数据」的场景；
 *    · my 那份 = 设置卡（小标题、主色字），用于「我的」页这类「改配置」的场景。
 *    两者是两套视觉语言，合并会牺牲其中一侧的层级感。
 */
@Composable
fun ArcoSectionCard(
    titleRes: StringResource,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(Modifier.padding(ArcoSpacing.lg)) {
            Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(ArcoSpacing.md))
            content()
        }
    }
}
