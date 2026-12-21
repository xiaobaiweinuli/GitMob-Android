package com.gitmob.app.ui.trending

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gitmob.app.R
import com.gitmob.app.data.model.RepoCardData
import com.gitmob.app.data.model.TrendingPeriod
import com.gitmob.app.data.model.TrendingRepo
import com.gitmob.app.ui.common.ActionIconButton
import com.gitmob.app.ui.common.ListFeedback
import com.gitmob.app.ui.common.ListFeedbackState
import com.gitmob.app.ui.common.RepoCard

/**
 * 底部 Tab「排行榜」：GitHub Search API 按「近 N 天推送 + 星数阈值」排序，
 * 带周期与语言两级筛选、名次角标。数据层见 TrendingRepository。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrendingScreen(
    onRepoClick: (owner: String, name: String) -> Unit = { _, _ -> },
    /** 非空时显示返回按钮（从主页 push 进来的场景）；作为底部 Tab 时为 null。 */
    onBack: (() -> Unit)? = null,
    viewModel: TrendingViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) { viewModel.loadIfNeeded() }
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_tab_trending)) },
                navigationIcon = {
                    if (onBack != null) {
                        ActionIconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                            )
                        }
                    }
                },
                actions = {
                    ActionIconButton(onClick = viewModel::share) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.conversation_share))
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            PeriodChips(
                selected = state.period,
                onSelect = viewModel::selectPeriod,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LanguageChips(
                selected = state.language,
                onSelect = viewModel::selectLanguage,
            )
            if (state.staleOnFailure) {
                // 刷新失败但旧榜还在：列表保留，顶部一条提示，可手动重试
                StaleBanner(
                    message = stringResource(R.string.trending_stale),
                    onRetry = viewModel::refresh,
                    modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                )
            }
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val feedback = when {
                    state.loading && state.items.isEmpty() -> ListFeedbackState.LOADING
                    state.failed && state.items.isEmpty() -> ListFeedbackState.ERROR
                    state.items.isEmpty() -> ListFeedbackState.EMPTY
                    else -> ListFeedbackState.CONTENT
                }
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(
                            if (feedback == ListFeedbackState.CONTENT) state.items else emptyList(),
                            key = { _, repo -> repo.fullName },
                        ) { index, repo ->
                            Row(verticalAlignment = Alignment.Top) {
                                RankBadge(index + 1)
                                RepoCard(
                                    repo = repo.toCardData(),
                                    onClick = { onRepoClick(repo.owner, repo.name) },
                                    onForkSourceClick = { _, _ -> },
                                    onHomepageClick = {},
                                    modifier = Modifier.weight(1f),
                                    showOwner = true,
                                )
                            }
                        }
                        // 放到末尾：滚到这里才触发下一页，避免一进页面就连续翻页
                        if (feedback == ListFeedbackState.CONTENT && state.hasMore) {
                            item(key = "load_more") {
                                LaunchedEffect(state.items.size) { viewModel.loadMore() }
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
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
}

/**
 * 名次角标。与卡片首行标题同一基线：
 * 外层 Row 顶部对齐，内层再用一个固定高度的 Box 把数字压到标题那一行上，
 * 这样无论卡片描述有几行，序号都和一排的标题齐平。
 */
@Composable
private fun RankBadge(rank: Int) {
    Box(
        modifier = Modifier
            .width(30.dp)
            .height(IntrinsicSize.Min),
        contentAlignment = Alignment.TopCenter,
    ) {
        Text(
            text = rank.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (rank <= 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            // 卡片内 padding 是 16dp，标题 titleMedium 的行高约 24dp，
            // 这里对齐到标题行的视觉中线
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun StaleBanner(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onRetry, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.common_retry)) }
        }
    }
}

@Composable
private fun PeriodChips(
    selected: TrendingPeriod,
    onSelect: (TrendingPeriod) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TrendingPeriod.entries.forEach { period ->
            FilterChip(
                selected = period == selected,
                onClick = { onSelect(period) },
                shapes = FilterChipDefaults.shapes(),
                label = { Text(stringResource(period.labelRes)) },
            )
        }
    }
}

@Composable
private fun LanguageChips(selected: String?, onSelect: (String?) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            FilterChip(
                selected = selected == null,
                onClick = { onSelect(null) },
                shapes = FilterChipDefaults.shapes(),
                label = { Text(stringResource(R.string.trending_language_all)) },
            )
        }
        items(TRENDING_LANGUAGES) { language ->
            FilterChip(
                selected = language == selected,
                onClick = { onSelect(language) },
                shapes = FilterChipDefaults.shapes(),
                label = { Text(language) },
            )
        }
    }
}

/** 语言名直接进 Search API 的 `language:` 限定，不能本地化。 */
private val TRENDING_LANGUAGES = listOf(
    "Kotlin", "Java", "Python", "JavaScript", "TypeScript", "Go", "Rust",
    "C", "C++", "C#", "Swift", "Dart", "Ruby", "PHP", "Shell",
)

internal val TrendingPeriod.labelRes: Int
    get() = when (this) {
        TrendingPeriod.DAILY -> R.string.trending_period_daily
        TrendingPeriod.WEEKLY -> R.string.trending_period_weekly
        TrendingPeriod.MONTHLY -> R.string.trending_period_monthly
    }

/** Search API 没有 issue 数与主题，保持 RepoCard 只渲染有值的部分。 */
internal fun TrendingRepo.toCardData() = RepoCardData(
    name = name,
    ownerLogin = owner,
    description = description,
    homepageUrl = null,
    visibility = "PUBLIC",
    isArchived = false,
    isFork = false,
    forkedFromOwner = null,
    forkedFromName = null,
    languageName = language,
    languageColor = languageColor,
    stargazerCount = stars,
    forkCount = forks,
    openIssueCount = 0,
    topics = emptyList(),
    // 排行榜不显示分支名 chip
    defaultBranchName = null,
)
