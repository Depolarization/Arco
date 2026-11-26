package com.gimw.arco.ui.screens.my

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.components.ArcoAvatar
import com.gimw.arco.ui.components.ArcoSpacing
import org.jetbrains.compose.resources.stringResource

/**
 * 账号卡的**共享行布局**（2026-10-31 登录SDK授权页重设计抽出）：
 * 「我的」页账号选择与中枢授权页的账号选择共用同一条行视觉——
 * 头像 + 昵称/UID 两行 + 右侧对钩。对钩的语义由调用方决定：
 * 「我的」页 = 当前账号；授权页 = **选中要授权的账号**（同为单选）。
 *
 * 明文 UID 出自 2026-10-31 用户裁决：UID 非隐私，全链不打码。
 */
@Composable
fun AccountCardRow(
    avatarType: Int?,
    avatarThumbKey: String?,
    nickname: String?,
    uid: String,
    checked: Boolean,
    onClickEnabled: Boolean,
    onClick: () -> Unit,
    checkContentDescription: String?,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    nicknameDimmed: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onClickEnabled, onClick = onClick)
            .padding(horizontal = ArcoSpacing.lg, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArcoAvatar(avatarType, avatarThumbKey, size = 48.dp)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
        ) {
            if (!nickname.isNullOrEmpty()) {
                Text(
                    nickname,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (nicknameDimmed) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                stringResource(Res.string.account_uid, uid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            footer?.invoke(this)
        }
        if (checked) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = checkContentDescription,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
