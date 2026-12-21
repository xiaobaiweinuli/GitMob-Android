package com.gitmob.app.data.repository

import com.gitmob.app.core.cache.MemoryCache
import com.gitmob.app.core.error.ApiResult
import com.gitmob.app.core.error.HttpStatusException
import com.gitmob.app.core.error.UserVisibleException
import com.gitmob.app.core.error.safeCall
import com.gitmob.app.core.network.GHApiClient
import com.gitmob.app.data.model.TrendingPeriod
import com.gitmob.app.data.model.TrendingRepo
import com.gitmob.app.R
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 排行榜数据源：GitHub Search API（`/search/repositories`），不是抓 Trending 网页。
 *
 * 取法借鉴 MyGitHub：用 `stars:>阈值 pushed:>日期` 近似「近 N 天热门」，
 * 阈值按周期递减（日榜 2 天 500 星、周榜 7 天 3000 星、月榜 30 天 5000 星）。
 * 好处是走 REST 有结构化 JSON、支持语言筛选与分页、不会因网页改版失效；
 * 代价是拿不到「今日新增星数」，改用 pushed_at 表示活跃度。
 */
@Singleton
class TrendingRepository @Inject constructor(
    private val api: GHApiClient,
) {
    private val cache = MemoryCache<CacheKey, TrendingPage>(TRENDING_CACHE_TTL_MS)

    /** 第一页；命中缓存直接返回，[force] 时（下拉刷新）总是重新抓取。 */
    suspend fun getTrending(
        period: TrendingPeriod,
        language: String? = null,
        force: Boolean = false,
    ): ApiResult<TrendingPage> {
        val key = CacheKey(period, language)
        if (!force) cache.get(key)?.let { return ApiResult.Success(it) }
        return fetchPage(period, language, page = 1).also { result ->
            if (result is ApiResult.Success) cache.set(key, result.data)
        }
    }

    /**
     * 后续页。Search API 只在第一页排序稳定，翻页可能出现重复，
     * 由调用方按 fullName 去重；同时它最多只能翻到 1000 条。
     */
    suspend fun getTrendingPage(
        period: TrendingPeriod,
        language: String?,
        page: Int,
    ): ApiResult<TrendingPage> = fetchPage(period, language, page)

    private suspend fun fetchPage(
        period: TrendingPeriod,
        language: String?,
        page: Int,
    ): ApiResult<TrendingPage> = safeCall {
        val response = try {
            api.get<RestRepoSearchResponse>(searchPath(period, language, page))
        } catch (error: HttpStatusException) {
            // Search API 对不合法查询返回 422；限流仍走通用 429 映射
            if (error.code == 422) throw UserVisibleException(R.string.search_invalid_query)
            throw error
        }
        val items = response.items.mapNotNull(::toTrendingRepo)
        val received = (page - 1) * PER_PAGE + items.size
        TrendingPage(
            items = items,
            // 拿满一页且没触到 1000 条上限，才认为还有下一页
            hasMore = items.size == PER_PAGE && received < SEARCH_ACCESSIBLE_LIMIT,
        )
    }

    private data class CacheKey(val period: TrendingPeriod, val language: String?)

    private companion object {
        /** 与 GistRepository.GIST_CACHE_TTL_MS 保持一致。 */
        const val TRENDING_CACHE_TTL_MS = 5 * 60_000L
    }
}

/** 单页条数，取 Search API 允许的最大值。 */
private const val PER_PAGE = 30

/** Search API 最多只能翻到 1000 条结果。 */
private const val SEARCH_ACCESSIBLE_LIMIT = 1000

/** 组装 Search API 查询串；语言为空时不加 language: 限定。 */
internal fun trendingSearchQuery(period: TrendingPeriod, language: String?, today: LocalDate = LocalDate.now()): String {
    val since = today.minusDays(period.days.toLong()).format(DateTimeFormatter.ISO_LOCAL_DATE)
    val lang = language?.takeIf { it.isNotBlank() }?.let { " language:$it" }.orEmpty()
    return "stars:>${period.minStars} pushed:>$since$lang"
}

internal fun searchPath(period: TrendingPeriod, language: String?, page: Int = 1): String =
    "/search/repositories?q=" + URLEncoder.encode(trendingSearchQuery(period, language), StandardCharsets.UTF_8.name()) +
        "&sort=stars&order=desc&per_page=$PER_PAGE&page=$page"

private fun toTrendingRepo(item: RestSearchRepo): TrendingRepo? {
    val owner = item.owner?.login ?: return null
    if (owner.isBlank() || item.name.isBlank()) return null
    return TrendingRepo(
        owner = owner,
        name = item.name,
        description = item.description?.takeIf { it.isNotBlank() },
        language = item.language?.takeIf { it.isNotBlank() },
        languageColor = null,
        stars = item.stargazersCount,
        forks = item.forksCount,
        pushedAt = item.pushedAt,
        defaultBranch = item.defaultBranch,
    )
}

/** 一页排行榜结果。 */
data class TrendingPage(val items: List<TrendingRepo>, val hasMore: Boolean)

@Serializable
internal data class RestRepoSearchResponse(
    @SerialName("total_count") val totalCount: Int = 0,
    @SerialName("incomplete_results") val incomplete: Boolean = false,
    val items: List<RestSearchRepo> = emptyList(),
)

@Serializable
internal data class RestSearchRepo(
    val name: String = "",
    val owner: RestSearchOwner? = null,
    val description: String? = null,
    val language: String? = null,
    @SerialName("stargazers_count") val stargazersCount: Int = 0,
    @SerialName("forks_count") val forksCount: Int = 0,
    @SerialName("pushed_at") val pushedAt: String? = null,
    @SerialName("default_branch") val defaultBranch: String? = null,
)

@Serializable
internal data class RestSearchOwner(val login: String = "")
