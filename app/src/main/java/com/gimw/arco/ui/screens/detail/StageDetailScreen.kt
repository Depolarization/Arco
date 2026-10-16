// 奇域详情页（T5-DETAIL-UI）：单栏五分区——① 关卡信息+热度 ② 简介 ③ 更新日志 ④ 评论 ⑤ 性质脚注。
// 🔴 本页只画 contract 的产物，不做统计/排序计算（排序 = contract.sortComments 本机重排）。
// 🔴 诚实性呈现：失败态与空态互斥；官方没给的热度落「官方暂未提供该数据」、没给的计数落「--」，绝不补 0。
// 🔴 他人 PII（昵称/头像/内容）只做内存渲染：本页不写文件、不上传、不打日志。
package com.gimw.arco.ui.screens.detail

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.gimw.arco.data.detail.StageComment
import com.gimw.arco.data.detail.StageDetailInfo
import com.gimw.arco.data.detail.UpdateEntry
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.tabularNumbers
import java.util.Locale
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.painterResource

private val CommentAvatarSize = 36.dp
private val SubReplyAvatarSize = 24.dp
private val CoverRatio = 16f / 9f

@Composable
fun StageDetailScreen(levelId: String, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val vm: StageDetailViewModel = viewModel(
        key = "detail_$levelId",
        factory = StageDetailViewModel.factory(app, levelId),
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(levelId) { vm.refresh() }

    StageDetailContent(
        state = state,
        onBack = onBack,
        onSort = vm::setSort,
        onToggleReplies = vm::toggleReplies,
        onLoadMore = vm::loadMore,
    )
}

@Composable
private fun StageDetailContent(
    state: StageDetailUiState,
    onBack: () -> Unit,
    onSort: (CommentSort) -> Unit,
    onToggleReplies: (String) -> Unit,
    onLoadMore: () -> Unit,
) {
    val listState = rememberLazyListState()
    // 翻页不造未审批的按钮文案：滚到列表尾部自动续取下一页。
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.loaded.size) {
        if (nearEnd && canLoadMore(state)) onLoadMore()
    }

    val comments = sortComments(state.loaded, state.sort)
    val listMode = commentListStateOf(state)
    val showPartial = showPartialHint(state.loaded.size, state.total, state.hasMore)
    val moreRow = state.loadingMore || state.loadedMoreFailed || canLoadMore(state)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(ArcoSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md),
    ) {
        item(key = "back") {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(Res.string.action_back),
                )
            }
        }

        item(key = "header") { HeaderCard(state) }

        // ② 简介：levelIntro 优先、空则退 desc；两者都空 ⇒ 整区不渲染（不留空标题）
        val intro = state.detail?.introTextOrDesc()
        if (intro != null) {
            item(key = "intro") { SectionCard(Res.string.detail_section_intro) { Text(intro, style = MaterialTheme.typography.bodyMedium) } }
        }

        // ③ 更新日志：官方没给日志 ⇒ 整区不渲染
        val updates = state.detail?.updates.orEmpty()
        if (updates.isNotEmpty()) {
            item(key = "changelog") { ChangelogCard(updates) }
        }

        item(key = "comments_header") {
            CommentsHeader(state.sort, state.total, showPartial, onSort)
        }

        when (listMode) {
            CommentListState.Loading -> item(key = "comments_loading") { InlineLoading() }

            // 🔴 失败与空互斥：失败只说 detail_error_comments，绝不冒充「这个奇域还没有评论」
            CommentListState.Error -> item(key = "comments_error") {
                InlineHint(stringResource(Res.string.detail_error_comments), error = true)
            }

            CommentListState.Empty -> {
                item(key = "comments_empty") {
                    InlineHint(stringResource(Res.string.detail_empty_comments), error = false)
                }
                item(key = "comments_note") { SortNote() }
            }

            CommentListState.Loaded -> {
                comments.forEachIndexed { index, comment ->
                    val key = commentKeyOf(comment, index)
                    // LazyColumn 的 key 必须全局唯一：官方若回重复条目，位置前缀兜住（否则 duplicate key 直接崩）。
                    item(key = "comment_${index}_$key") {
                        CommentRow(
                            comment = comment,
                            expanded = key in state.expanded,
                            onToggle = { onToggleReplies(key) },
                        )
                    }
                }
                if (moreRow) {
                    item(key = "comments_more") {
                        when {
                            // 已有内容时翻页失败：只说失败，已加载的部分照常留着
                            state.loadedMoreFailed -> InlineHint(stringResource(Res.string.detail_error_comments), error = true)
                            state.loadingMore -> InlineLoading()
                            else -> InlineHint(stringResource(Res.string.detail_comment_partial), error = false)
                        }
                    }
                }
                item(key = "comments_note") { SortNote() }
            }
        }

        // ⑤ 页面底部：热度性质脚注（诚实性关键项，不得因「占地方」省略）
        item(key = "heat_note") {
            InlineHint(stringResource(Res.string.about_data_heat), error = false)
        }
    }
}

// ── ① 头部：封面 + 名称 + 玩法/标签 + 人数 + 热度/推荐率 ─────────────
@Composable
private fun HeaderCard(state: StageDetailUiState) {
    val detail = state.detail
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(Modifier.padding(ArcoSpacing.lg), verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
            if (state.detailLoading) InlineLoading()
            if (state.detailFailed && detail == null) {
                InlineHint(stringResource(Res.string.heat_load_failed), error = true)
            }

            val cover = detail?.coverImgUrl
            if (!cover.isNullOrEmpty()) {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(CoverRatio)
                        .clip(RoundedCornerShape(ArcoShapes.card)),
                )
            }

            detail?.levelName?.takeIf { it.isNotBlank() }?.let { name ->
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }

            val meta = listOfNotNull(
                detail?.playType?.takeIf { it.isNotBlank() },
                detail?.playTags?.filter { it.isNotBlank() }?.joinToString(" · ")?.takeIf { it.isNotEmpty() },
            )
            if (meta.isNotEmpty()) {
                Text(
                    meta.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            playLimitText(detail)?.let { text ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Groups,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(ArcoSpacing.xs))
                    Text(text, style = MaterialTheme.typography.bodySmall.tabularNumbers())
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            HeatRow(state)
        }
    }
}

/** 人数限制：min/max 齐全 ⇒ 区间；否则退回官方 show_limit_play_num_str（实测 "4,8"）；都没有 ⇒ null。 */
private fun playLimitText(detail: StageDetailInfo?): String? {
    val min = detail?.limitPlayNumMin
    val max = detail?.limitPlayNumMax
    if (min != null && max != null) return "$min–$max"
    return detail?.showLimitPlayNumStr?.takeIf { it.isNotBlank() }
}

@Composable
private fun HeatRow(state: StageDetailUiState) {
    val noData = stringResource(Res.string.heat_note_no_data)
    val failed = stringResource(Res.string.heat_load_failed)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.md)) {
        HeatStat(
            Modifier.weight(1f),
            stringResource(Res.string.heat_current_label),
            if (state.heatFailed) failed else state.hotScore?.toString() ?: noData,
        )
        HeatStat(
            Modifier.weight(1f),
            stringResource(Res.string.heat_good_rate_label),
            if (state.heatFailed) failed else state.goodRatePct?.let(::formatGoodRate) ?: noData,
        )
    }
}

@Composable
private fun HeatStat(modifier: Modifier = Modifier, label: String, value: String) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ArcoSpacing.xs)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.tabularNumbers(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 官方口径是百分数（实测 "68%"）：整数不留小数位，非整数保留 1 位。 */
private fun formatGoodRate(pct: Double): String =
    if (pct % 1.0 == 0.0) "${pct.toInt()}%" else String.format(Locale.US, "%.1f%%", pct)

// ── ②③ 文本分区 ─────────────────────────────────────────────────
/** levelIntro 优先、空退 desc；两者皆空 ⇒ null（派单口径：整区隐藏）。 */
private fun StageDetailInfo.introTextOrDesc(): String? =
    (levelIntro?.takeIf { it.isNotBlank() } ?: desc?.takeIf { it.isNotBlank() })

@Composable
private fun ChangelogCard(updates: List<UpdateEntry>) {
    SectionCard(Res.string.detail_section_changelog) {
        Column(verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm)) {
            updates.forEachIndexed { index, entry ->
                Column {
                    Text(entry.version.orEmpty(), style = MaterialTheme.typography.titleSmall)
                    // content 实测为 ""（官方没写内容）：原样显示为空，不补 null、不补占位
                    Text(
                        entry.content.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (index != updates.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

// ── ④ 评论区 ────────────────────────────────────────────────────
@Composable
private fun CommentsHeader(
    sort: CommentSort,
    total: Int?,
    showPartial: Boolean,
    onSort: (CommentSort) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(Modifier.padding(ArcoSpacing.lg), verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.detail_section_comments),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                SortOption(Res.string.detail_comment_sort_time, sort == CommentSort.Time) { onSort(CommentSort.Time) }
                Spacer(Modifier.width(ArcoSpacing.xs))
                SortOption(Res.string.detail_comment_sort_hot, sort == CommentSort.Hot) { onSort(CommentSort.Hot) }
            }
            Text(
                stringResource(Res.string.detail_comment_total, total?.toString() ?: "--"),
                style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showPartial) {
                InlineHint(stringResource(Res.string.detail_comment_partial), error = false)
            }
        }
    }
}

@Composable
private fun SortOption(titleRes: StringResource, selected: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.semantics {
            role = Role.Tab
            this.selected = selected
        },
    ) {
        Text(
            stringResource(titleRes),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CommentRow(comment: StageComment, expanded: Boolean, onToggle: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(Modifier.padding(ArcoSpacing.lg), verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CommentAvatar(comment.avatarUrl)
                Spacer(Modifier.width(ArcoSpacing.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        comment.nickname.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        commentTimeText(comment.createdAt),
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 🔴 isOwner 的「作者」徽标未获文案审批 ⇒ 不渲染、不硬编码中文
                if (comment.isRecommend == true) {
                    Icon(
                        Icons.Outlined.Verified,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Text(comment.content.orEmpty(), style = MaterialTheme.typography.bodyMedium)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ArcoSpacing.lg)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.ThumbUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(ArcoSpacing.xs))
                    Text(
                        countText(comment.likeCount),
                        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${stringResource(Res.string.detail_reply)} ${countText(comment.replyCount)}",
                    style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 展开按钮只在官方给了回复数且 >0 时出现：数字必须是官方 replyCount，
                // 不能拿预览条数冒充（否则「查看 N 条回复」会变成谎报总数）。
                val officialReplyCount = comment.replyCount
                if (officialReplyCount != null && officialReplyCount > 0) {
                    TextButton(onClick = onToggle) {
                        Text(stringResource(Res.string.detail_comment_view_replies, officialReplyCount))
                    }
                }
            }

            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                // 🔴 subReplies 是官方内嵌预览（实测首条只给 2 条）⇒ 展开必须声明非全量
                InlineHint(stringResource(Res.string.detail_comment_partial), error = false)
                comment.subReplies.orEmpty().forEach { sub -> SubReplyRow(sub) }
            }
        }
    }
}

@Composable
private fun SubReplyRow(comment: StageComment) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        CommentAvatar(comment.avatarUrl, SubReplyAvatarSize)
        Spacer(Modifier.width(ArcoSpacing.sm))
        Column(Modifier.weight(1f)) {
            Text(
                comment.nickname.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(comment.content.orEmpty(), style = MaterialTheme.typography.bodySmall)
            Text(
                commentTimeText(comment.createdAt),
                style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 评论头像：官方给的是完整 URL，楼中楼子回复里可能是空串/缺失 ⇒ 一律退回默认占位图（不出破图、不崩）。
 * 🔴 URL 只用于当场渲染，不缓存 key、不落盘（他人 PII）。
 */
@Composable
private fun CommentAvatar(avatarUrl: String?, size: Dp = CommentAvatarSize) {
    val placeholder = painterResource(Res.drawable.avatar_placeholder_default)
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    ) {
        if (avatarUrl.isNullOrBlank()) {
            Image(
                painter = placeholder,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            AsyncImage(
                model = avatarUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = placeholder,
                error = placeholder,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

// ── 壳件 ─────────────────────────────────────────────────────────
@Composable
private fun SectionCard(titleRes: StringResource, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(ArcoShapes.card)) {
        Column(Modifier.padding(ArcoSpacing.lg)) {
            Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(ArcoSpacing.md))
            content()
        }
    }
}

/** 🔴 排序脚注：固定放在评论区内、常显（诚实性关键项）。 */
@Composable
private fun SortNote() {
    InlineHint(stringResource(Res.string.detail_comment_sort_note), error = false)
}

@Composable
private fun InlineHint(text: String, error: Boolean) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun InlineLoading() {
    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
}
