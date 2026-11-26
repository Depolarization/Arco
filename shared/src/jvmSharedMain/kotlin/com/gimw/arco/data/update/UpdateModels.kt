package com.gimw.arco.data.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RemoteUpdateInfo(
    @SerialName("versionName") val versionName: String = "",
    @SerialName("versionCode") val versionCode: Int = 0,
    @SerialName("body") val body: String? = null,
    // 🔴 发布时间戳（ISO8601 UTC，运维发布时填充）。2026-11-16（T36 §5.3）起**开始消费**：
    //   竞速择优的**权威序**（新者优先）——运维回滚=新时间戳+旧版本号也能正确表达；
    //   缺省 null 视为最旧（旧清单退回 versionCode 择优）。
    @SerialName("publishedAt") val publishedAt: String? = null,
    // 🔴 强制更新标志（R11）：服务端 true + 版本较新 ⇒ 客户端进入强制态
    //   （不可关闭的更新弹窗，不更新不能用）。旧清单缺省 false ⇒ 天然向后兼容。
    //   测试包「过期」即由运营侧把它切 true 实现（正式版永远 false ⇒ 永不过期）。
    @SerialName("force") val force: Boolean = false,
    @SerialName("links") val links: List<UpdateLink> = emptyList(),
    // 🔴 产物指纹（T36 §5.1 schema v2，2026-11-16 就位）：运维发布脚本对包文件计算 sha256/size。
    //   本版客户端**不自动消费**（下载在系统浏览器发生，App 拿不到文件——真校验需应用内下载器立项）；
    //   现实作用=弹窗文案人工比对 + 运维核验。缺省空 ⇒ 旧清单天然兼容。
    @SerialName("assets") val assets: List<UpdateAsset> = emptyList(),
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

/** 清单产物指纹（与 `assets[].url` 指向的下载包逐字节对应）。 */
@Serializable
data class UpdateAsset(
    @SerialName("platform") val platform: String = "",
    @SerialName("url") val url: String = "",
    @SerialName("sha256") val sha256: String = "",
    @SerialName("size") val size: Long = 0,
)
