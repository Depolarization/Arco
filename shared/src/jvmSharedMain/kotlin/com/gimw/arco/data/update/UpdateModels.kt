package com.gimw.arco.data.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RemoteUpdateInfo(
    @SerialName("versionName") val versionName: String = "",
    @SerialName("versionCode") val versionCode: Int = 0,
    @SerialName("body") val body: String? = null,
    @SerialName("publishedAt") val publishedAt: String? = null,
    // 🔴 强制更新标志（R11）：服务端 true + 版本较新 ⇒ 客户端进入强制态
    //   （不可关闭的更新弹窗，不更新不能用）。旧清单缺省 false ⇒ 天然向后兼容。
    //   测试包「过期」即由运营侧把它切 true 实现（正式版永远 false ⇒ 永不过期）。
    @SerialName("force") val force: Boolean = false,
    @SerialName("links") val links: List<UpdateLink> = emptyList(),
)

@Serializable
data class UpdateLink(
    @SerialName("platform") val platform: String = "",
    @SerialName("label") val label: String = "",
    @SerialName("url") val url: String = "",
)
