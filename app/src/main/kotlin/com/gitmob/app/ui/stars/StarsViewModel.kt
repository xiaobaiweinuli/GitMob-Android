package com.gitmob.app.ui.stars

import com.gitmob.app.core.auth.AccountSession
import com.gitmob.app.ui.common.AccountViewModel
import androidx.lifecycle.viewModelScope
import com.gitmob.app.core.error.ApiResult
import com.gitmob.app.core.error.ErrorEventBus
import com.gitmob.app.core.event.RepoUpdateEvent
import com.gitmob.app.core.event.RepoUpdateEventBus
import com.gitmob.app.data.model.PagedStarredRepos
import com.gitmob.app.data.model.StarFilter
import com.gitmob.app.data.model.StarredRepo
import com.gitmob.app.data.model.UserListSummary
import com.gitmob.app.data.repository.StarRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StarsUiState(
    val lists: List<UserListSummary> = emptyList(),
    val selectedFilter: StarFilter = StarFilter.All,
    val repos: List<StarredRepo> = emptyList(),
    val totalCount: Int = 0,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loadFailed: Boolean = false,
    val hasNextPage: Boolean = false,
    val listsSectionExpanded: Boolean = false,
    val showCreateListDialog: Boolean = false,
    val isCreatingList: Boolean = false,
    val editingList: UserListSummary? = null,
    val isSavingListEdit: Boolean = false,
    val unstarringRepoIds: Set<String> = emptySet(),
    // "添加到列表"弹窗状态
    val addToListTarget: StarredRepo? = null,
    val addToListSelection: Set<String> = emptySet(),
    val isLoadingAddToListSelection: Boolean = false,
    val isSavingAddToList: Boolean = false,
    /** 本地搜索关键字；空串表示不过滤。 */
    val query: String = "",
) {
    /** 按关键字过滤后的列表，匹配仓库名、owner、描述与语言。 */
    val visibleRepos: List<StarredRepo>
        get() {
            val keyword = query.trim()
            if (keyword.isEmpty()) return repos
            return repos.filter { repo ->
                repo.name.contains(keyword, ignoreCase = true) ||
                    repo.ownerLogin.contains(keyword, ignoreCase = true) ||
                    repo.description?.contains(keyword, ignoreCase = true) == true ||
                    repo.languageName?.contains(keyword, ignoreCase = true) == true
            }
        }
}

@HiltViewModel
class StarsViewModel @Inject constructor(
    private val starRepository: StarRepository,
    private val repoUpdateEventBus: RepoUpdateEventBus,
    private val errorEventBus: ErrorEventBus,
    session: AccountSession,
) : AccountViewModel(session) {

    private val _state = MutableStateFlow(StarsUiState())
    val state: StateFlow<StarsUiState> = _state.asStateFlow()

    private var endCursor: String? = null
    private var loadedOnce = false
    private var addToListJob: Job? = null
    private var listsJob: Job? = null
    private var reposJob: Job? = null

    init {
        observeRepoUpdates()
    }

    /**
     * 仓库详情页星标切换后同步：取消星标的话从当前列表移除（不管当前在哪个筛选态），
     * 重新标星的话只更新已存在项的计数，不会凭一个事件就把完整卡片插进列表——
     * 那需要完整的仓库信息，事件里只有 owner/name/count，插入交给下次刷新处理。
     */
    private fun observeRepoUpdates() {
        viewModelScope.launch {
            repoUpdateEventBus.eventsFor(accountEpoch)
                .collect { event ->
                    if (event is RepoUpdateEvent.StarListsChanged) {
                        if (loadedOnce) {
                            loadLists(refresh = true)
                            if (_state.value.selectedFilter is StarFilter.ByList) loadRepos()
                        }
                        return@collect
                    }
                    if (event !is RepoUpdateEvent.StarChanged) return@collect
                    _state.update { state ->
                        if (!event.isStarred) {
                            state.copy(repos = state.repos.filterNot { it.ownerLogin == event.owner && it.name == event.name })
                        } else {
                            state.copy(repos = state.repos.map {
                                if (it.ownerLogin == event.owner && it.name == event.name) {
                                    it.copy(stargazerCount = event.stargazerCount)
                                } else it
                            })
                        }
                    }
                }
        }
    }

    fun loadIfNeeded() {
        if (loadedOnce) return
        loadedOnce = true
        loadLists()
        loadRepos()
    }

    private fun loadLists(refresh: Boolean = false) {
        listsJob?.cancel()
        listsJob = viewModelScope.launch {
            val result = if (refresh) starRepository.getListsFresh() else starRepository.getLists()
            ensureActive()
            when (result) {
                is ApiResult.Success -> _state.update { state ->
                    val selected = (state.selectedFilter as? StarFilter.ByList)?.list
                    state.copy(
                        lists = result.data,
                        selectedFilter = result.data.find { it.id == selected?.id }
                            ?.let { StarFilter.ByList(it) } ?: state.selectedFilter,
                    )
                }
                is ApiResult.Failure -> errorEventBus.emit(result.error)
            }
        }
    }

    fun selectFilter(filter: StarFilter) {
        if (_state.value.selectedFilter == filter) return
        _state.update { it.copy(selectedFilter = filter, repos = emptyList()) }
        loadRepos()
    }

    fun loadRepos(refresh: Boolean = false) {
        reposJob?.cancel()
        val filter = _state.value.selectedFilter
        _state.update { it.copy(isLoading = !refresh, isRefreshing = refresh, isLoadingMore = false, loadFailed = false) }
        reposJob = viewModelScope.launch {
            val result = if (refresh && filter == StarFilter.All) {
                starRepository.getAllViewerStarredFresh()
            } else {
                fetch(after = null, filter = filter)
            }
            ensureActive()
            applyFirstPage(result)
        }
    }

    fun refresh() {
        loadLists(refresh = true)
        loadRepos(refresh = true)
    }

    fun loadMore() {
        val current = _state.value
        if (current.isLoading || current.isRefreshing || current.isLoadingMore || !current.hasNextPage) return
        reposJob = viewModelScope.launch {
            _state.update { it.copy(isLoadingMore = true) }
            val result = fetch(after = endCursor, filter = current.selectedFilter)
            ensureActive()
            when (result) {
                is ApiResult.Success -> {
                    endCursor = result.data.endCursor
                    _state.update {
                        it.copy(repos = it.repos + result.data.items, hasNextPage = result.data.hasNextPage, isLoadingMore = false)
                    }
                }
                is ApiResult.Failure -> {
                    errorEventBus.emit(result.error)
                    _state.update { it.copy(isLoadingMore = false) }
                }
            }
        }
    }

    fun retry() = loadRepos()

    fun updateQuery(value: String) {
        if (_state.value.query == value) return
        _state.update { it.copy(query = value) }
    }

    fun clearQuery() = updateQuery("")

    fun toggleListsSectionExpanded() {
        _state.update { it.copy(listsSectionExpanded = !it.listsSectionExpanded) }
    }

    // ---- 编辑 / 删除列表 ----

    fun openEditListDialog(list: UserListSummary) { if (!_state.value.isSavingListEdit) _state.update { it.copy(editingList = list) } }
    fun dismissEditListDialog() { if (!_state.value.isSavingListEdit) _state.update { it.copy(editingList = null) } }

    fun saveListEdit(name: String, description: String?, isPrivate: Boolean) {
        val editing = _state.value.editingList ?: return
        if (_state.value.isSavingListEdit) return
        _state.update { it.copy(isSavingListEdit = true) }
        viewModelScope.launch {
            try {
                when (val result = starRepository.updateList(editing.id, name, description, isPrivate)) {
                    is ApiResult.Success -> _state.update { state ->
                        state.copy(
                            lists = state.lists.map { if (it.id == editing.id) result.data else it },
                            editingList = null,
                        )
                    }
                    is ApiResult.Failure -> {
                        errorEventBus.emit(result.error)
                    }
                }
            } finally {
                _state.update { it.copy(isSavingListEdit = false) }
            }
        }
    }

    fun deleteList(listId: String) {
        if (_state.value.isSavingListEdit) return
        _state.update { it.copy(isSavingListEdit = true) }
        viewModelScope.launch {
            try {
                when (val result = starRepository.deleteList(listId)) {
                    is ApiResult.Success -> _state.update { state ->
                        val stillOnDeletedList = (state.selectedFilter as? StarFilter.ByList)?.list?.id == listId
                        state.copy(
                            lists = state.lists.filterNot { it.id == listId },
                            editingList = null,
                            selectedFilter = if (stillOnDeletedList) StarFilter.All else state.selectedFilter,
                        )
                    }
                    is ApiResult.Failure -> {
                        errorEventBus.emit(result.error)
                    }
                }
                if ((_state.value.selectedFilter as? StarFilter.ByList)?.list?.id == null) loadRepos()
            } finally {
                _state.update { it.copy(isSavingListEdit = false) }
            }
        }
    }

    // ---- 取消星标 ----

    fun unstarRepo(repo: StarredRepo) {
        if (repo.id in _state.value.unstarringRepoIds) return
        _state.update { it.copy(unstarringRepoIds = it.unstarringRepoIds + repo.id) }
        viewModelScope.launch {
            try {
                when (val result = starRepository.unstarRepo(repo.id)) {
                    is ApiResult.Success -> {
                        _state.update { state ->
                            state.copy(repos = if (result.data.viewerHasStarred) {
                                state.repos.map { if (it.id == repo.id) it.copy(stargazerCount = result.data.stargazerCount) else it }
                            } else {
                                state.repos.filterNot { it.id == repo.id }
                            })
                        }
                        repoUpdateEventBus.emit(
                            RepoUpdateEvent.StarChanged(
                                owner = repo.ownerLogin,
                                name = repo.name,
                                isStarred = result.data.viewerHasStarred,
                                stargazerCount = result.data.stargazerCount,
                            ),
                        )
                    }
                    is ApiResult.Failure -> errorEventBus.emit(result.error)
                }
            } finally {
                _state.update { it.copy(unstarringRepoIds = it.unstarringRepoIds - repo.id) }
            }
        }
    }

    private suspend fun fetch(after: String?, filter: StarFilter): ApiResult<PagedStarredRepos> =
        when (filter) {
            StarFilter.All -> starRepository.getViewerStarred(after = after)
            is StarFilter.ByList -> starRepository.getListItems(filter.list.id, after)
        }

    private fun applyFirstPage(result: ApiResult<PagedStarredRepos>) {
        when (result) {
            is ApiResult.Success -> {
                endCursor = result.data.endCursor
                _state.update {
                    it.copy(
                        repos = result.data.items, totalCount = result.data.totalCount,
                        hasNextPage = result.data.hasNextPage,
                        isLoading = false, isRefreshing = false, loadFailed = false,
                    )
                }
            }
            is ApiResult.Failure -> {
                viewModelScope.launch { errorEventBus.emit(result.error) }
                _state.update { it.copy(isLoading = false, isRefreshing = false, loadFailed = it.repos.isEmpty()) }
            }
        }
    }

    // ---- 新建列表 ----

    fun openCreateListDialog() = _state.update { it.copy(showCreateListDialog = true) }
    fun dismissCreateListDialog() = _state.update { it.copy(showCreateListDialog = false) }

    fun createList(name: String, description: String?, isPrivate: Boolean) {
        if (name.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(isCreatingList = true) }
            when (val result = starRepository.createList(name, description, isPrivate)) {
                is ApiResult.Success -> _state.update {
                    it.copy(lists = it.lists + result.data, isCreatingList = false, showCreateListDialog = false)
                }
                is ApiResult.Failure -> {
                    errorEventBus.emit(result.error)
                    _state.update { it.copy(isCreatingList = false) }
                }
            }
        }
    }

    // ---- 添加到列表 ----

    fun openAddToList(repo: StarredRepo) {
        if (_state.value.isSavingAddToList) return
        addToListJob?.cancel()
        _state.update { it.copy(addToListTarget = repo, isLoadingAddToListSelection = true, addToListSelection = emptySet()) }
        addToListJob = viewModelScope.launch {
            val result = starRepository.getListsContaining(repo.id)
            ensureActive()
            when (result) {
                is ApiResult.Success -> _state.update {
                    it.copy(addToListSelection = result.data, isLoadingAddToListSelection = false)
                }
                is ApiResult.Failure -> {
                    // 与仓库详情页一致：读取失败时关闭选择器，避免把未知归属保存为空。
                    _state.update { it.copy(addToListTarget = null, isLoadingAddToListSelection = false) }
                    errorEventBus.emit(result.error)
                }
            }
        }
    }

    fun toggleListSelection(listId: String) {
        val current = _state.value
        if (current.addToListTarget == null || current.isLoadingAddToListSelection || current.isSavingAddToList) return
        _state.update { state ->
            val newSelection = if (listId in state.addToListSelection) {
                state.addToListSelection - listId
            } else {
                state.addToListSelection + listId
            }
            state.copy(addToListSelection = newSelection)
        }
    }

    fun dismissAddToList() {
        if (_state.value.isSavingAddToList) return
        addToListJob?.cancel()
        addToListJob = null
        _state.update {
            it.copy(addToListTarget = null, addToListSelection = emptySet(), isLoadingAddToListSelection = false)
        }
    }

    fun confirmAddToList() {
        val current = _state.value
        val target = current.addToListTarget ?: return
        if (current.isLoadingAddToListSelection || current.isSavingAddToList) return
        val selection = current.addToListSelection
        _state.update { it.copy(isSavingAddToList = true) }
        viewModelScope.launch {
            when (val result = starRepository.updateListsForItem(target.id, selection)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isSavingAddToList = false, addToListTarget = null) }
                    repoUpdateEventBus.emit(RepoUpdateEvent.StarListsChanged(target.ownerLogin, target.name, selection))
                }
                is ApiResult.Failure -> {
                    errorEventBus.emit(result.error)
                    _state.update { it.copy(isSavingAddToList = false) }
                }
            }
        }
    }
}
