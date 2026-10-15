// 奇域详情页契约（T5-DETAIL-UI）：状态定义 + 纯函数，分层同 ui/screens/rank/RankContract.kt
// —— 计算/判定全部放这里（无 Compose / 无网络依赖，可单测），ViewModel 只做数据源拼装，Screen 只画。
// 🔴 诚实性红线：①「失败」与「空」互斥，不得混为一谈；②官方没给的字段一律 null，
//    渲染层落「--」/「官方暂未提供该数据」，禁止补 0 冒充；③评论排序只在本机对已加载集合重排，
//    不得宣称官方排序（脚注 detail_comment_sort_note 必须可见）。
// 🔴 他人 PII（uid / 昵称 / 头像）只在参数间单向流过用于渲染，本包不落盘、不上传、不打日志。
package com.gimw.arco.ui.screens.detail

import com.gimw.arco.data.detail.StageComment
import com.gimw.arco.data.detail.StageDetailInfo
import com.gimw.arco.domain.ArcoConstants
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 评论排序档：两档都是**本机**重排（与官方取数池无关，见 [sortComments]）。 */
enum class CommentSort { Time, Hot }

/** 评论列表区状态：四态互斥。[Error] 与 [Empty] 分开是硬性纪律（失败 ≠ 没有）。 */
enum class CommentListState { Loading, Error, Empty, Loaded }

data class StageDetailUiState(
    /** 路由参数；当前官方接口只认这一个 levelId（恒为猛弓），带参便于后续扩展。 */
    val levelId: String = "",

    // ── ① 关卡信息（含 ② 简介、③ 更新日志，同一次请求）──
    val detailLoading: Boolean = false,
    val detailFailed: Boolean = false,
    val detail: StageDetailInfo? = null,

    // ── ① 热度/推荐率（T1 的 LevelHeatClient 当前值；与详情是两次独立取数）──
    val heatLoading: Boolean = false,
    /** null = 官方给了值（值本身可为 null）；false 且字段为 null ⇒ 官方没给，不是失败。 */
    val heatFailed: Boolean = false,
    val hotScore: Int? = null,
    val goodRatePct: Double? = null,

    // ── ④ 评论 ──
    val sort: CommentSort = CommentSort.Time,
    /** 首屏（第一页）在取数中。 */
    val commentsLoading: Boolean = false,
    /** 翻页在取数中：列表已有内容时的后续页。 */
    val loadingMore: Boolean = false,
    val commentsFailed: Boolean = false,
    val loadedMoreFailed: Boolean = false,
    /** 已加载集合（未排序原样保存，渲染前才过 [sortComments]）。 */
    val loaded: List<StageComment> = emptyList(),
    /** 官方 total；null = 信封没给（与 0 条是两回事）。 */
    val total: Int? = null,
    /** 信封 `cursor.has_more`；null = 官方没给。 */
    val hasMore: Boolean? = null,
    /** 已展开「查看 N 条回复」的条目键集合（见 [commentKeyOf]）。 */
    val expanded: Set<String> = emptySet(),
)

/**
 * 列表区状态机：首屏失败 ⇒ [Error]（**绝不**回落到 [Empty]）；
 * 取数成功且官方 0 条 ⇒ [Empty]；已有条目后再翻页失败 ⇒ 仍是 [Loaded]（失败提示挂在列表尾部）。
 */
fun commentListStateOf(state: StageDetailUiState): CommentListState = when {
    state.loaded.isNotEmpty() -> CommentListState.Loaded
    state.commentsFailed -> CommentListState.Error
    state.commentsLoading -> CommentListState.Loading
    else -> CommentListState.Empty
}

/**
 * 本机重排（默认 [CommentSort.Time] = 时间倒序）。
 * 🔴 只在「已加载集合」内排序，不重新取数 ⇒ 官方排序口径从未被宣称。
 * 时间/点赞缺失（官方没给）一律沉底：位次上靠后，但渲染仍显示 `--`，不折算成 0。
 */
fun sortComments(comments: List<StageComment>, sort: CommentSort): List<StageComment> {
    val key: (StageComment) -> Long = when (sort) {
        CommentSort.Time -> { it -> it.createdAt ?: Long.MIN_VALUE }
        CommentSort.Hot -> { it -> (it.likeCount ?: Int.MIN_VALUE).toLong() }
    }
    return comments.sortedByDescending(key)
}

/** 「当前只取到部分评论」：官方总数大于已加载数，或游标说还有下一页。 */
fun showPartialHint(loadedCount: Int, total: Int?, hasMore: Boolean?): Boolean =
    (total != null && loadedCount < total) || hasMore == true

/** 是否还能继续翻页：官方明确 has_more=false ⇒ 停；没给游标语义 ⇒ 保守停（不空转请求）。 */
fun canLoadMore(state: StageDetailUiState): Boolean =
    state.hasMore == true && !state.commentsLoading && !state.loadingMore

/** 条目展开键：优先 replyId，退到 floorId，都没有退到位置（仅为 UI 状态，不含 PII）。 */
fun commentKeyOf(comment: StageComment, index: Int): String =
    comment.replyId ?: comment.floorId?.toString() ?: "pos_$index"

/** 官方没给的计数显示 `--`（禁止 0）。 */
fun countText(value: Int?): String = value?.toString() ?: "--"

/** 评论时间（秒级 epoch，实测 created_at 单位=秒）；null ⇒ `--`。 */
fun commentTimeText(epochSecond: Long?): String =
    epochSecond?.let { commentTimeFormatter.format(Instant.ofEpochSecond(it).atZone(commentZone)) } ?: "--"

private val commentZone: ZoneId = ArcoConstants.ZONE

private val commentTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.US)
