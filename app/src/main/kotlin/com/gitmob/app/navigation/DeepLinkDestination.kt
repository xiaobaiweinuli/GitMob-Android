package com.gitmob.app.navigation

import android.net.Uri
import com.gitmob.app.data.model.RepoLinkKind
import com.gitmob.app.data.model.SearchCategory
import com.gitmob.app.data.repository.unquotedSearchTokens
import java.io.Serializable

/**
 * 外部 GitHub / Gist 链接解析出的内部导航目的地。
 * 详见技能 references/deep-linking.md。
 */
sealed class DeepLinkDestination : Serializable {
    data class GistDetail(val id: String) : DeepLinkDestination()
    data object BrowserUnavailable : DeepLinkDestination()
    data class Profile(val login: String) : DeepLinkDestination()
    data class Search(val query: String, val category: SearchCategory? = null, val repositoryScope: String? = null) : DeepLinkDestination()
    data class RepoOverview(val owner: String, val repo: String) : DeepLinkDestination()
    data class RepoCodeSearch(val owner: String, val repo: String, val query: String = "") : DeepLinkDestination()
    data class FileView(val owner: String, val repo: String, val ref: String, val path: String) : DeepLinkDestination()
    data class DirView(val owner: String, val repo: String, val ref: String, val path: String) : DeepLinkDestination()
    data class Compare(val owner: String, val repo: String, val base: String, val head: String, val originalUrl: String) : DeepLinkDestination()
    data class CommitDetail(val owner: String, val repo: String, val sha: String) : DeepLinkDestination()
    data class CommitList(val owner: String, val repo: String, val ref: String, val path: String?) : DeepLinkDestination()
    data class IssueDetail(val owner: String, val repo: String, val number: Int) : DeepLinkDestination()
    data class IssueList(val owner: String, val repo: String, val query: String = "") : DeepLinkDestination()
    data class PullRequestDetail(val owner: String, val repo: String, val number: Int) : DeepLinkDestination()
    data class PullRequestList(val owner: String, val repo: String, val query: String = "") : DeepLinkDestination()
    data class DiscussionDetail(val owner: String, val repo: String, val number: Int) : DeepLinkDestination()
    data class DiscussionList(val owner: String, val repo: String, val query: String = "") : DeepLinkDestination()
    data class Actions(val owner: String, val repo: String) : DeepLinkDestination()
    data class WorkflowRun(val owner: String, val repo: String, val runId: Long) : DeepLinkDestination()
    data class ReleaseList(val owner: String, val repo: String) : DeepLinkDestination()
    data class ReleaseDetail(val owner: String, val repo: String, val tag: String) : DeepLinkDestination()
    data class Contributors(val owner: String, val repo: String) : DeepLinkDestination()
    data object Unsupported : DeepLinkDestination()
}

object DeepLinkRouter {
    // Site namespaces must be excluded before either profile/repository or content routing.
    private val siteRoots = setOf(
        "about", "account", "apps", "business", "codespaces", "collections", "contact", "copilot",
        "customer-stories", "dashboard", "discussions", "enterprise", "events", "explore", "features", "issues",
        "join", "login", "logout", "marketplace", "new", "notifications", "organizations", "orgs",
        "password_reset", "pricing", "pulls", "readme", "repositories", "resources", "search", "security", "sessions",
        "settings", "signup", "site", "solutions", "sponsors", "stars", "topics", "trending", "users", "watching",
    )

    fun parse(uri: Uri): DeepLinkRequest {
        val segments = uri.pathSegments
        if (uri.host.equals("github.com", true) && segments.firstOrNull()?.lowercase() in siteRoots) {
            return DeepLinkRequest.Direct(parseDirect(uri))
        }
        if ((uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
            uri.host.equals("github.com", true) && segments.size >= 4
        ) {
            val kind = when (segments[2]) {
                "blob" -> RepoLinkKind.FILE
                "tree" -> RepoLinkKind.DIRECTORY
                "commits" -> RepoLinkKind.HISTORY
                else -> null
            }
            if (kind != null) {
                val tail = segments.drop(3)
                if (kind == RepoLinkKind.FILE && tail.size < 2) {
                    return DeepLinkRequest.Direct(DeepLinkDestination.Unsupported)
                }
                return DeepLinkRequest.RepositoryContent(segments[0], segments[1], kind, tail)
            }
        }
        return DeepLinkRequest.Direct(parseDirect(uri))
    }

    private fun parseDirect(uri: Uri): DeepLinkDestination {
        if (!uri.scheme.equals("https", ignoreCase = true) &&
            !uri.scheme.equals("http", ignoreCase = true)
        ) return DeepLinkDestination.Unsupported

        val segments = uri.pathSegments
        when {
            uri.host.equals("gist.github.com", ignoreCase = true) -> {
                val id = when (segments.size) {
                    1 -> segments[0]
                    2 -> segments[1]
                    else -> return DeepLinkDestination.Unsupported
                }
                return if (id.matches(Regex("[0-9a-fA-F]+"))) {
                    DeepLinkDestination.GistDetail(id)
                } else {
                    DeepLinkDestination.Unsupported
                }
            }
            !uri.host.equals("github.com", ignoreCase = true) -> return DeepLinkDestination.Unsupported
        }
        if (segments.isEmpty()) return DeepLinkDestination.Unsupported
        if (segments.first() == "search") {
            return if (segments.size == 1) parseSearch(uri) else DeepLinkDestination.Unsupported
        }
        if (segments.first() == "orgs" && segments.size == 2) {
            return DeepLinkDestination.Profile(segments[1])
        }
        if (segments.first().lowercase() in siteRoots) return DeepLinkDestination.Unsupported

        // https://github.com/{owner} —— 只有一段，是主页（用户或组织，运行时靠 repositoryOwner 查询判断）
        if (segments.size == 1) return DeepLinkDestination.Profile(segments[0])

        val owner = segments[0]
        val repo = segments.getOrNull(1) ?: return DeepLinkDestination.Unsupported

        if (segments.size == 2) return DeepLinkDestination.RepoOverview(owner, repo)

        if (segments.size == 3) {
            val query = uri.getQueryParameter("q").orEmpty()
            when (segments[2]) {
                "search" -> return parseSearch(uri, owner, repo)
                "issues" -> return DeepLinkDestination.IssueList(owner, repo, query)
                "pulls" -> return DeepLinkDestination.PullRequestList(owner, repo, query)
                "discussions" -> return DeepLinkDestination.DiscussionList(owner, repo, uri.getQueryParameter("discussions_q") ?: query)
            }
        }

        return when (segments.getOrNull(2)) {
            "compare" -> parseCompare(uri, owner, repo)
            "commit" -> {
                val sha = segments.getOrNull(3) ?: return DeepLinkDestination.Unsupported
                DeepLinkDestination.CommitDetail(owner, repo, sha)
            }
            "issues" -> {
                val number = segments.getOrNull(3)?.toIntOrNull()
                if (number != null) DeepLinkDestination.IssueDetail(owner, repo, number)
                else DeepLinkDestination.IssueList(owner, repo)
            }
            "pull" -> {
                val number = segments.getOrNull(3)?.toIntOrNull() ?: return DeepLinkDestination.Unsupported
                DeepLinkDestination.PullRequestDetail(owner, repo, number)
            }
            "pulls" -> DeepLinkDestination.PullRequestList(owner, repo)
            "discussions" -> {
                val number = segments.getOrNull(3)?.toIntOrNull()
                if (number != null) DeepLinkDestination.DiscussionDetail(owner, repo, number)
                else DeepLinkDestination.DiscussionList(owner, repo)
            }
            "actions" -> {
                val runId = if (segments.getOrNull(3) == "runs") segments.getOrNull(4)?.toLongOrNull() else null
                if (runId != null) DeepLinkDestination.WorkflowRun(owner, repo, runId)
                else DeepLinkDestination.Actions(owner, repo)
            }
            "releases" -> when (segments.getOrNull(3)) {
                null -> DeepLinkDestination.ReleaseList(owner, repo)
                "tag" -> {
                    val tag = segments.drop(4).joinToString("/")
                    if (tag.isNotBlank()) DeepLinkDestination.ReleaseDetail(owner, repo, tag)
                    else DeepLinkDestination.Unsupported
                }
                else -> DeepLinkDestination.Unsupported
            }
            "graphs" -> if (segments.getOrNull(3) == "contributors") {
                DeepLinkDestination.Contributors(owner, repo)
            } else {
                DeepLinkDestination.Unsupported
            }
            else -> DeepLinkDestination.Unsupported
        }
    }

    private fun parseCompare(uri: Uri, owner: String, repo: String): DeepLinkDestination {
        if (!uri.fragment.isNullOrEmpty() || uri.queryParameterNames.any { it != "expand" } ||
            ("expand" in uri.queryParameterNames && uri.getQueryParameters("expand") != listOf("1"))
        ) return DeepLinkDestination.Unsupported
        val encodedTail = uri.encodedPath.orEmpty().split('/', limit = 5).getOrNull(4)
            ?: return DeepLinkDestination.Unsupported
        val endpoints = Uri.decode(encodedTail).split("...")
        if (endpoints.size != 2 || endpoints.any { !isCompareRef(it) }) return DeepLinkDestination.Unsupported
        return DeepLinkDestination.Compare(owner, repo, endpoints[0], endpoints[1], uri.toString())
    }

    private fun isCompareRef(ref: String): Boolean =
        ref.isNotBlank() && ref != "@" && !ref.contains("..") && !ref.contains("@{") &&
            !ref.endsWith('.') && !ref.endsWith(".diff") && !ref.endsWith(".patch") &&
            ref.none { it.isWhitespace() || it.code < 32 || it.code == 127 || it in "~^:?*[\\" } &&
            ref.split('/').all { it.isNotEmpty() && !it.startsWith('.') && !it.endsWith(".lock") }

    private fun parseSearch(uri: Uri, owner: String? = null, repo: String? = null): DeepLinkDestination {
        val query = uri.getQueryParameter("q").orEmpty()
        val qualifiers = unquotedSearchTokens(query).map { it.trim('(', ')').lowercase() }
        val category = when (uri.getQueryParameter("type")?.lowercase()) {
            null, "" -> if (owner == null) null else SearchCategory.CODE
            "code", "codelegacy" -> SearchCategory.CODE
            "repositories" -> SearchCategory.REPOSITORIES
            // Older GitHub links use type=Issues for both issues and pull requests.
            "issues" -> if (qualifiers.any { it == "is:pr" || it == "type:pr" })
                SearchCategory.PULL_REQUESTS else SearchCategory.ISSUES
            "pullrequests" -> SearchCategory.PULL_REQUESTS
            "discussions" -> SearchCategory.DISCUSSIONS
            "users" -> if ("type:org" in qualifiers) SearchCategory.ORGANIZATIONS else SearchCategory.USERS
            "organizations" -> SearchCategory.ORGANIZATIONS
            else -> return DeepLinkDestination.Unsupported
        }
        if (owner == null || repo == null) return DeepLinkDestination.Search(query, category)
        return when (category) {
            SearchCategory.ISSUES -> DeepLinkDestination.IssueList(owner, repo, query)
            SearchCategory.PULL_REQUESTS -> DeepLinkDestination.PullRequestList(owner, repo, query)
            SearchCategory.DISCUSSIONS -> DeepLinkDestination.DiscussionList(owner, repo, query)
            SearchCategory.CODE -> DeepLinkDestination.RepoCodeSearch(owner, repo, query)
            else -> DeepLinkDestination.Search(query, category, repositoryScope = "$owner/$repo")
        }
    }
}
