// W5a 平台壳：桌面端远程头像加载最小实现——先回落默认占位图（不出破图），
// 真加载（Coil3 / CMP 网络栈）留 W7 桌面 UI 棒处理。
package com.gimw.arco.ui.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.painterResource
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*

@Composable
internal actual fun RemoteAvatarImage(url: String, cacheKey: String, modifier: Modifier) {
    Image(
        painter = painterResource(Res.drawable.avatar_placeholder_default),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}
