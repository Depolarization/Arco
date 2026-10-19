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
    // 🔴 签名用的 keyId（对应 ArcoConstants.UPDATE_PUBKEYS 的键）。**先验签后解析**，故验签时
    //   是「所有内置公钥逐个试」，解析出本字段后再与实际命中的 keyId 交叉校验（防「用 K2 签却
    //   声称 k1」）。缺省 null ⇒ 不做该交叉校验（向后兼容旧清单）。
    @SerialName("keyId") val keyId: String? = null,
)

@Serializable
data class UpdateLink(
    @SerialName("platform") val platform: String = "",
    @SerialName("label") val label: String = "",
    @SerialName("url") val url: String = "",
)
