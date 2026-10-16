// 全应用唯一头像组件（规格 §8.4.1）：千星缩略图 / 内置占位图，圆形 + 1dp outlineVariant 描边。
// 🔴 三态兜底：有 thumbKey 走 CDN 并忽略 avatarType（反例 Oscuro：f1=900002 却是自定义图）；
// 无 thumbKey 按 f1 选占位图；加载失败/缺省一律默认占位图，不出破图。
// 🔴 禁止用米游社 / 大世界头像，禁止自造色块或首字母。
package com.gimw.arco.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.unit.Dp
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.domain.ArcoConstants

// §2.7.1 三档定案：900001 男头 / 900002 女头 / 其余（900003、缺失、未知）默认图
private fun placeholderRes(avatarType: Int?): DrawableResource = when (avatarType) {
    900001 -> Res.drawable.avatar_placeholder_male
    900002 -> Res.drawable.avatar_placeholder_female
    else -> Res.drawable.avatar_placeholder_default
}

@Composable
fun ArcoAvatar(
    avatarType: Int?,
    avatarThumbKey: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    ) {
        if (avatarThumbKey != null) {
            // ★ 忽略 avatarType；URL 现拼不入库，key 即磁盘缓存键（内容寻址，天然免失效逻辑）
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data("${ArcoConstants.AVATAR_CDN}/$avatarThumbKey")
                    .crossfade(true)
                    .diskCacheKey(avatarThumbKey)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                placeholder = painterResource(Res.drawable.avatar_placeholder_default),
                error = painterResource(Res.drawable.avatar_placeholder_default),
            )
        } else {
            Image(
                painter = painterResource(placeholderRes(avatarType)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}
