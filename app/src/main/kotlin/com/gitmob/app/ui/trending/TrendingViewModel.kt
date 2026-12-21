package com.gitmob.app.ui.trending

import androidx.lifecycle.viewModelScope
import com.gitmob.app.core.auth.AccountSession
import com.gitmob.app.core.error.ApiResult
import com.gitmob.app.core.error.ErrorEventBus
import com.gitmob.app.core.share.ShareLinkLauncher
import com.gitmob.app.data.model.TrendingPeriod
import com.gitmob.app.data.model.TrendingRepo
import com.gitmob.app.data.repository.TrendingRepository
import com.gitmob.app.data.repository.trendingSearchQuery
import com.gitmob.app.ui.common.AccountViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TrendingViewModel @Inject constructor(
    private val repository: TrendingRepository,
    private val shareLinkLauncher: ShareLinkLauncher,
    private val errors: ErrorEventBus,
    session: AccountSession,
) : AccountViewModel(session) {

    data class State(
        /** 默认日榜。 */
        val period: TrendingPeriod = TrendingPeriod.DAILY,
        /** null = 全部语言。 */
        val language: String? = null,
        val items: List<TrendingRepo> = emptyList(),
        val loading: Boolean = false,
        val refreshing: Boolean = false,
        val failed: Boolean = false,
        /** 刷新失败但手里还有旧数据：保留列表，只提示一次，不铺满错误页。 */
        val staleOnFailure: Boolean = false,
        val loadingMore: Boolean = false,
        val hasMore: Boolean = false,
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var loadMoreJob: Job? = null
    private var loaded = false
    private var nextPage = 2

    fun loadIfNeeded() {
        if (loaded) return
        load(state.value.period, state.value.language)
    }

    fun selectPeriod(period: TrendingPeriod) {
        if (period == state.value.period) return
        // 清空后转圈：保留旧列表会让 animateItem 把两批不同 key 的卡片叠在一起。
        // 已缓存的组合会同步命中 MemoryCache，实际不转圈。
        mutableState.update { it.copy(period = period, items = emptyList(), failed = false, staleOnFailure = false, hasMore = false) }
        load(period, state.value.language)
    }

    fun selectLanguage(language: String?) {
        if (language == state.value.language) return
        mutableState.update { it.copy(language = language, items = emptyList(), failed = false, staleOnFailure = false, hasMore = false) }
        load(state.value.period, language)
    }

    fun refresh() {
        if (state.value.refreshing) return
        load(state.value.period, state.value.language, refreshing = true, force = true)
    }

    fun retry() {
        load(state.value.period, state.value.language)
    }

    /** 滚到底部时加载下一页。 */
    fun loadMore() {
        val current = state.value
        if (!current.hasMore || current.loading || current.refreshing || current.loadingMore) return
        val period = current.period
        val language = current.language
        val page = nextPage
        mutableState.update { it.copy(loadingMore = true) }
        loadMoreJob = viewModelScope.launch {
            when (val result = repository.getTrendingPage(period, language, page)) {
                is ApiResult.Success -> {
                    if (state.value.period != period || state.value.language != language) return@launch
                    nextPage = page + 1
                    mutableState.update { old ->
                        // Search API 翻页可能返回重复项，按 fullName 去重后再追加
                        val existing = old.items.mapTo(mutableSetOf()) { it.fullName }
                        val appended = result.data.items.filter { existing.add(it.fullName) }
                        old.copy(
                            items = old.items + appended,
                            hasMore = result.data.hasMore,
                            loadingMore = false,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    mutableState.update { it.copy(loadingMore = false, hasMore = false) }
                    errors.emit(result.error)
                }
            }
        }
    }

    /** 分享当前筛选条件对应的 GitHub 搜索页。 */
    fun share() {
        if (!accountEpoch.isCurrent) return
        val query = trendingSearchQuery(state.value.period, state.value.language)
        shareLinkLauncher.share("https://github.com/search?type=repositories&q=" + java.net.URLEncoder.encode(query, "UTF-8"))
    }

    private fun load(
        period: TrendingPeriod,
        language: String?,
        refreshing: Boolean = false,
        force: Boolean = false,
    ) {
        job?.cancel()
        loadMoreJob?.cancel()
        nextPage = 2
        mutableState.update {
            it.copy(
                loading = !refreshing,
                refreshing = refreshing,
                failed = false,
                staleOnFailure = false,
                loadingMore = false,
                hasMore = false,
            )
        }
        job = viewModelScope.launch {
            val result = repository.getTrending(period, language, force)
            if (state.value.period != period || state.value.language != language) return@launch
            when (result) {
                is ApiResult.Success -> {
                    loaded = true
                    mutableState.update {
                        it.copy(
                            items = result.data.items,
                            hasMore = result.data.hasMore,
                            loading = false,
                            refreshing = false,
                            failed = false,
                            staleOnFailure = false,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    // 已有数据时不清空：国内直连 api.github.com 也可能失败，旧榜总比空白页有用。
                    val keepItems = state.value.items.isNotEmpty()
                    mutableState.update {
                        it.copy(loading = false, refreshing = false, failed = !keepItems, staleOnFailure = keepItems)
                    }
                    errors.emit(result.error)
                }
            }
        }
    }
}
