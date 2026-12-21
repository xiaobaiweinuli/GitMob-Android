package com.gitmob.app.ui.stars

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gitmob.app.R
import com.gitmob.app.data.model.StarFilter
import com.gitmob.app.data.model.UserListSummary
import com.gitmob.app.ui.common.ActionIconButton
import com.gitmob.app.ui.common.EntryGroup
import com.gitmob.app.ui.common.ExpandableSection
import com.gitmob.app.ui.common.ExpansionArrow
import com.gitmob.app.ui.common.ListFeedback
import com.gitmob.app.ui.common.ListFeedbackState
import com.gitmob.app.ui.common.StarredRepoCard
import com.gitmob.app.ui.common.pressClickable

/**
 * 底部 Tab「星标」——当前登录用户的星标管理页（带列表筛选 Chip 行 + 下拉刷新 + 分页）。
 *
 * TopAppBar 处理 safeDrawing(Top+Horizontal)，内容应用 Scaffold 的 innerPadding；
 * 底部 NavigationBar 高度由外层 NavDisplay 统一处理，不需要 Screen 内部再挂 Spacer。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StarsScreen(
    onRepoClick: (owner: String, name: String) -> Unit = { _, _ -> },
    onForkSourceClick: (owner: String, name: String) -> Unit = { _, _ -> },
    onHomepageClick: (url: String) -> Unit = {},
    viewModel: StarsViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) { viewModel.loadIfNeeded() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searchExpanded) {
                        LaunchedEffect(Unit) {
                            searchFocus.requestFocus()
                            keyboard?.show()
                        }
                        val hint = stringResource(R.string.stars_search_hint)
                        TextField(
                            shape = TextFieldDefaults.roundedShape,
                            colors = TextFieldDefaults.tonalColors(),
                            value = state.query,
                            onValueChange = viewModel::updateQuery,
                            placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            textStyle = MaterialTheme.typography.bodyLarge,
                            singleLine = true,
                            trailingIcon = if (state.query.isNotEmpty()) {
                                {
                                    ActionIconButton(onClick = viewModel::clearQuery) {
                                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.stars_clear_search))
                                    }
                                }
                            } else null,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                keyboard?.hide()
                                focusManager.clearFocus()
                            }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(searchFocus)
                                .semantics { contentDescription = hint },
                        )
                    } else {
                        Text(stringResource(R.string.nav_tab_stars))
                    }
                },
                navigationIcon = {
                    AnimatedVisibility(visible = searchExpanded) {
                        ActionIconButton(onClick = {
                            searchExpanded = false
                            viewModel.clearQuery()
                            keyboard?.hide()
                            focusManager.clearFocus()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                        }
                    }
                },
                actions = {
                    if (!searchExpanded) {
                        ActionIconButton(onClick = { searchExpanded = true }) {
                            Icon(Icons.Default.Search, contentDescription = stringResource(R.string.stars_search))
                        }
                        ActionIconButton(onClick = viewModel::openCreateListDialog) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.stars_create_list))
                        }
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            ListsSection(
                lists = state.lists,
                selectedFilter = state.selectedFilter,
                expanded = state.listsSectionExpanded,
                onToggleExpanded = viewModel::toggleListsSectionExpanded,
                onSelectFilter = viewModel::selectFilter,
                onEditListClick = viewModel::openEditListDialog,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val visible = state.visibleRepos
                val feedback = when {
                    state.isLoading && state.repos.isEmpty() -> ListFeedbackState.LOADING
                    state.loadFailed -> ListFeedbackState.ERROR
                    state.repos.isEmpty() -> ListFeedbackState.EMPTY
                    // 有关键字但一条都没匹配上，走空态而不是留一片空白
                    visible.isEmpty() -> ListFeedbackState.EMPTY
                    else -> ListFeedbackState.CONTENT
                }
                PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(if (feedback == ListFeedbackState.CONTENT) visible else emptyList(), key = { it.id }) { repo ->
                            // 当前登录用户自己的星标 Tab：显示 viewer 专属操作按钮（添加到列表 + 取消星标）
                            StarredRepoCard(
                                repo = repo,
                                modifier = Modifier.animateItem(),
                                onClick = { onRepoClick(repo.ownerLogin, repo.name) },
                                onForkSourceClick = onForkSourceClick,
                                onHomepageClick = onHomepageClick,
                                showViewerActions = true,
                                onAddToListClick = { viewModel.openAddToList(repo) },
                                onUnstarClick = { viewModel.unstarRepo(repo) },
                                isUnstarring = repo.id in state.unstarringRepoIds,
                            )
                        }
                        // 搜索期间不翻页：过滤后列表长度变了，翻页触发会失真
                        if (feedback == ListFeedbackState.CONTENT && state.hasNextPage && state.query.isBlank()) {
                            item {
                                LaunchedEffect(state.repos.size) { viewModel.loadMore() }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                    ListFeedback(feedback, viewModel::retry)
                }
            }
        }
    }

    if (state.showCreateListDialog) {
        CreateListDialog(
            isSaving = state.isCreatingList,
            onDismiss = viewModel::dismissCreateListDialog,
            onConfirm = viewModel::createList,
        )
    }

    state.editingList?.let { editing ->
        EditListDialog(
            list = editing,
            isSaving = state.isSavingListEdit,
            onDismiss = viewModel::dismissEditListDialog,
            onConfirm = viewModel::saveListEdit,
            onDelete = { viewModel.deleteList(editing.id) },
        )
    }

    state.addToListTarget?.let { target ->
        AddToListBottomSheet(
            targetLabel = "${target.ownerLogin}/${target.name}",
            lists = state.lists,
            selection = state.addToListSelection,
            isLoadingSelection = state.isLoadingAddToListSelection,
            isSaving = state.isSavingAddToList,
            onToggle = viewModel::toggleListSelection,
            onCreateNewList = viewModel::openCreateListDialog,
            onDismiss = viewModel::dismissAddToList,
            onConfirm = viewModel::confirmAddToList,
        )
    }
}

@Composable
private fun ListsSection(
    lists: List<UserListSummary>,
    selectedFilter: StarFilter,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectFilter: (StarFilter) -> Unit,
    onEditListClick: (UserListSummary) -> Unit,
) {
    EntryGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressClickable(onClick = onToggleExpanded)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Menu, contentDescription = null)
            Text(
                stringResource(R.string.stars_my_lists),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
            ExpansionArrow(expanded)
        }

        ExpandableSection(expanded) {
            Column {
                ListRow(
                    icon = Icons.Default.Star,
                    label = stringResource(R.string.stars_all_stars),
                    count = null,
                    selected = selectedFilter is StarFilter.All,
                    onClick = { onSelectFilter(StarFilter.All) },
                )
                lists.forEach { list ->
                    ListRow(
                        icon = Icons.Default.Star,
                        label = list.name,
                        count = list.itemCount,
                        selected = (selectedFilter as? StarFilter.ByList)?.list?.id == list.id,
                        onClick = { onSelectFilter(StarFilter.ByList(list)) },
                        onEditClick = { onEditListClick(list) },
                    )
                }
            }
        }
    }
}


@Composable
private fun ListRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    onEditClick: (() -> Unit)? = null,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressClickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(label, modifier = Modifier.padding(start = 12.dp).weight(1f))
            count?.let { Text("$it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            onEditClick?.let {
                ActionIconButton(onClick = it, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.common_edit), modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
