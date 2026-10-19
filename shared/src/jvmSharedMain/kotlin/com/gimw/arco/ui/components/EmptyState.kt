package com.gimw.arco.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign

/**
 * 全应用统一的**空态**版式：主色图标 + 标题 + 可选说明。
 *
 * 🔴 为什么要抽出来：此前每个页面各写一份，导致同一 App 里出现两套观感——
 *    首页/逐局记录是「主色图标 + 标题 + 说明」，段位/天梯是「灰色 48dp 图标 + 只有标题」。
 *    用户明确要求「段位空视图与其他页空视图保持一致」，故收敛到这一处。
 *
 * 版式约定（改动即全站生效，改前先看各页是否还有更合适的分支）：
 * - 图标：`colorScheme.primary`，用默认尺寸（不额外放大）；
 * - 标题：`titleMedium`，居中；
 * - 说明：`bodySmall` + `onSurfaceVariant`，居中，**可省略**；
 * - 垂直留白：上下 `ArcoSpacing.xxl`，元素间距 `ArcoSpacing.md`。
 */
@Composable
fun ArcoEmptyState(
    icon: ImageVector,
    title: String,
    body: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = ArcoSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (body != null) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
