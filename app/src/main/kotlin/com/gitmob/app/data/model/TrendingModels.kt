package com.gitmob.app.data.model

/** 排行榜的时间窗口，映射到 Search API 的 pushed:> 与 stars:> 阈值（借鉴 MyGitHub 的取法）。 */
enum class TrendingPeriod(val apiValue: String, val days: Int, val minStars: Int) {
    DAILY("daily", 2, 500),
    WEEKLY("weekly", 7, 3000),
    MONTHLY("monthly", 30, 5000),
}

/** 排行榜条目：来自 /search/repositories，字段与 RepoCard 渲染所需的子集对齐。 */
data class TrendingRepo(
    val owner: String,
    val name: String,
    val description: String?,
    val language: String?,
    val languageColor: String?,
    val stars: Int,
    val forks: Int,
    /** Search API 没有「周期新增星数」，用推送时间表示活跃度。 */
    val pushedAt: String?,
    /** 语言筛选生效时的 rank 序号由列表位置决定，无需存储。 */
    val defaultBranch: String? = null,
) {
    val fullName: String get() = "$owner/$name"
}
