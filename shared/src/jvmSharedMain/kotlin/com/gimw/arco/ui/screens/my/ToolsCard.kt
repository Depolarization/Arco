// 「我的」页「工具」分区（头像下载工具入口，2026-10-25 设计定稿）。
// 只有一行「头像下载」；行样式与其余设置行（分界/忽略完成对局）一致：**不带图标**（用户 2026-10-25 裁决）。
// 点击后由 MyScreen 做**登录闸**（决策⑤：未登录时卡片照常显示，
// 点击 Snackbar 提示登录，不隐藏入口）——本卡不感知登录态。
package com.gimw.arco.ui.screens.my

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.components.ArcoSpacing
import org.jetbrains.compose.resources.stringResource

/** 「工具」分区卡：行范式照「忽略完成对局」等设置行（标题 + 副标题，整行可点，无图标）。 */
@Composable
fun ToolsCard(onAvatarDownload: () -> Unit) {
    SectionCard(title = stringResource(Res.string.my_section_tools)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onAvatarDownload)
                .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.my_tools_avatar_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(Res.string.my_tools_avatar_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
