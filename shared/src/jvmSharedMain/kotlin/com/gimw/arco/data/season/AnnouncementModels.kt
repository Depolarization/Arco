package com.gimw.arco.data.season

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 原神官方公告接口（`getAnnList` / `getAnnContent`，免鉴权 GET）的响应模型。
 *
 * 字段只建赛季捕获链路需要的部分（派单 §二），其余未知键一律忽略；
 * 时间字段（`start_time` / `end_time`）是 `"yyyy-MM-dd HH:mm:ss"` 的**上海墙上时间字符串**，
 * 不是 epoch，换算必须显式走 `ArcoConstants.ZONE`（PITFALLS B5）。
 */

/** 两个公告响应的共同门禁字段（retcode≠0 ⇒ 抛，不吞成空）。 */
interface AnnResponse {
    val retcode: Int
}

@Serializable
data class AnnListResponse(
    override val retcode: Int,
    val message: String? = null,
    val data: AnnListData? = null,
) : AnnResponse

@Serializable
data class AnnListData(
    val list: List<AnnGroup> = emptyList(),
)

/** 公告分组：`type_id == 26` 是千星奇域，`type_id == 2` 是游戏公告（版本说明在此）。 */
@Serializable
data class AnnGroup(
    @SerialName("type_id") val typeId: Int,
    @SerialName("type_label") val typeLabel: String? = null,
    val list: List<AnnMeta> = emptyList(),
)

/** 公告元信息（列表项，不含正文）。 */
@Serializable
data class AnnMeta(
    @SerialName("ann_id") val annId: Long,
    val title: String,
    val subtitle: String? = null,
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
)

@Serializable
data class AnnContentResponse(
    override val retcode: Int,
    val message: String? = null,
    val data: AnnContentData? = null,
) : AnnResponse

@Serializable
data class AnnContentData(
    val list: List<AnnContent> = emptyList(),
)

/** 公告正文：`content` 是 HTML。 */
@Serializable
data class AnnContent(
    @SerialName("ann_id") val annId: Long,
    val title: String,
    val content: String,
)
