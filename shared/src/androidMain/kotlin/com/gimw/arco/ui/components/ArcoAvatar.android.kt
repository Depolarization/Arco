// W5a 平台壳：Android actual = 原 Coil2 加载逻辑逐字保留（LocalContext/ImageRequest 是 Android-only）。
package com.gimw.arco.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.jetbrains.compose.resources.painterResource
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*

@Composable
internal actual fun RemoteAvatarImage(url: String, cacheKey: String, modifier: Modifier) {
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(url)
            .crossfade(true)
            .diskCacheKey(cacheKey)
            .build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
        placeholder = painterResource(Res.drawable.avatar_placeholder_default),
        error = painterResource(Res.drawable.avatar_placeholder_default),
    )
}
