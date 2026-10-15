// 奇域详情页 ViewModel（T5-DETAIL-UI）：三个独立取数（详情+日志 / 热度当前值 / 评论首页）并发发起、互不拖累，
// 全部 best-effort（data 层已保证不抛，失败一律 null ⇒ 这里只落状态标记）。
// 🔴 排序不重新取数：切档只对 uiState.loaded 本机重排（见 contract 的 sortComments）。
// 🔴 评论只内存持有：本类不写 Room、不上传、不打日志（他人 PII）。
package com.gimw.arco.ui.screens.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gimw.arco.data.detail.DetailRepository
import com.gimw.arco.data.gateway.CommentClient
import com.gimw.arco.data.gateway.LevelHeatClient
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class StageDetailViewModel(
    app: Application,
    levelId: String,
) : AndroidViewModel(app) {

    private val detailRepo = DetailRepository()
    private val heatClient = LevelHeatClient()

    private val _uiState = MutableStateFlow(StageDetailUiState(levelId = levelId))
    val uiState: StateFlow<StageDetailUiState> = _uiState.asStateFlow()

    /** 下一页游标（非渲染状态，故不进 UiState）；首页后实测为 "20"。 */
    private var nextCursor: String = ""
    private var firstPageFetched = false

    fun refresh() {
        if (firstPageFetched) return
        firstPageFetched = true
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    detailLoading = true, heatLoading = true, commentsLoading = true,
                    detailFailed = false, heatFailed = false, commentsFailed = false,
                )
            }
            val detail = async { detailRepo.loadDetail() }
            val heat = async { heatClient.fetchHeat() }
            // 🔴 只取「楼层倒序」这一池：两档排序都在本机做，取数池不随档位变化 ⇒ 官方排序从未被宣称。
            val page = async { detailRepo.loadComments(next = "", sortType = CommentClient.SORT_FLOOR_DESC) }

            val info = detail.await()
            val snapshot = heat.await()
            val first = page.await()
            if (first != null) nextCursor = first.nextCursor.orEmpty()

            _uiState.update {
                it.copy(
                    detailLoading = false,
                    detailFailed = info == null,
                    detail = info ?: it.detail,
                    heatLoading = false,
                    heatFailed = snapshot == null,
                    hotScore = snapshot?.hotScore,
                    goodRatePct = snapshot?.goodRatePct,
                    commentsLoading = false,
                    commentsFailed = first == null,
                    loaded = first?.items ?: emptyList(),
                    total = first?.total,
                    hasMore = first?.hasMore,
                    expanded = emptySet(),
                )
            }
        }
    }

    fun loadMore() {
        viewModelScope.launch {
            _uiState.update { it.copy(loadingMore = true, loadedMoreFailed = false) }
            val page = detailRepo.loadComments(
                next = nextCursor,
                sortType = CommentClient.SORT_FLOOR_DESC,
            )
            if (page != null) nextCursor = page.nextCursor.orEmpty()
            _uiState.update {
                it.copy(
                    loadingMore = false,
                    loadedMoreFailed = page == null,
                    loaded = if (page == null) it.loaded else it.loaded + page.items,
                    total = page?.total ?: it.total,
                    hasMore = page?.hasMore ?: it.hasMore,
                )
            }
        }
    }

    fun setSort(sort: CommentSort) = _uiState.update { it.copy(sort = sort) }

    fun toggleReplies(key: String) = _uiState.update {
        it.copy(expanded = if (key in it.expanded) it.expanded - key else it.expanded + key)
    }

    companion object {
        fun factory(app: Application, levelId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.AndroidViewModelFactory(app) {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    StageDetailViewModel(app, levelId) as T
            }
    }
}
