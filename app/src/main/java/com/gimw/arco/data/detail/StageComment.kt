package com.gimw.arco.data.detail

/**
 * 一条玩家评论（`reply/list`，免登录实测 2026-10-15；字段键以实测为准，与 GIMW 旧模型不同）。
 *
 * 🔴 PII：nickname / avatarUrl / uid 属他人隐私——**只展示，绝不持久化入库**（不进 Room）。
 * 🔴 信封里的 IP 归属地串 / r_user / self_operation 实测存在但一律不取。
 * subReplies 是官方内嵌的**预览楼中楼**（首条实测只给 2 条，疑非全量 ⇒ UI 须标「非全量」）；
 * null = 官方没给该键，emptyList = 官方给了空数组。
 */
data class StageComment(
    val replyId: String?,
    val floorId: Int?,
    val uid: String?,
    val nickname: String?,
    val avatarUrl: String?,
    val isRecommend: Boolean?,
    val isOwner: Boolean?,
    val content: String?,
    val createdAt: Long?,
    val likeCount: Int?,
    val replyCount: Int?,
    val subReplies: List<StageComment>?,
)

/**
 * 评论一页：[total] 缺失 ⇒ null（0 条与未取到是两回事）；
 * [nextCursor]/[hasMore] 来自信封 `data.cursor`，供翻页。
 */
data class CommentPage(
    val items: List<StageComment>,
    val total: Int?,
    val nextCursor: String?,
    val hasMore: Boolean?,
)
