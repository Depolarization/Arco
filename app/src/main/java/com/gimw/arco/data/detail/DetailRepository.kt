package com.gimw.arco.data.detail

import com.gimw.arco.data.gateway.CommentClient
import com.gimw.arco.data.gateway.StageDetailClient

/**
 * 详情页数据组装（只做数据层；UI 由后续任务接）。
 *
 * 🔴 评论**绝不写 Room**：条目含他人 PII（nickname/uid/avatar，实测信封还带 IP 归属地——一律不取），
 * 且详情页每次现拉即可，本地表反而制造隐私与陈旧问题。评论仅以 [CommentPage] 内存持有、向上返回。
 * 🔴 热度「当前值」不在本仓库重复实现：复用 T1 的 LevelHeatClient.fetchHeat() / HeatRepository。
 */
class DetailRepository(
    private val detailClient: StageDetailClient = StageDetailClient(),
    private val commentClient: CommentClient = CommentClient(),
) {

    /** 详情 + 更新日志一次请求合并；null = 本次没取到（best-effort，不抛）。 */
    suspend fun loadDetail(): StageDetailInfo? {
        val result = detailClient.fetch() ?: return null
        val detail = result.detail ?: return null
        return detail.copy(updates = result.updates)
    }

    /** 拉一页评论；[next] 首页传 ""，翻页用上一页 CommentPage.nextCursor。 */
    suspend fun loadComments(
        next: String = "",
        sortType: String = CommentClient.SORT_HOT,
    ): CommentPage? = commentClient.fetch(next = next, sortType = sortType)
}
