package com.gimw.arco.data.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RemoteUpdateInfo(
    @SerialName("versionName") val versionName: String = "",
    @SerialName("versionCode") val versionCode: Int = 0,
    @SerialName("body") val body: String? = null,
    @SerialName("publishedAt") val publishedAt: String? = null,
    @SerialName("links") val links: List<UpdateLink> = emptyList(),
)

@Serializable
data class UpdateLink(
    @SerialName("platform") val platform: String = "",
    @SerialName("label") val label: String = "",
    @SerialName("url") val url: String = "",
)
