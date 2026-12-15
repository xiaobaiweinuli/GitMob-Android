package com.gitmob.app.navigation

import com.gitmob.app.data.model.SearchCategory
import com.gitmob.app.data.model.RepoContentSource
import com.gitmob.app.data.model.RepoLinkTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import com.gitmob.app.data.model.RepoLinkKind
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// android.net.Uri 是 Android 框架类，纯 JVM 单测跑不了真实实现，需要 Robolectric，
// 但依然不需要模拟器/真机/APK，仍在 ./gradlew test 范围内几秒跑完。
// Robolectric 4.14 官方仅支持 JUnit4 的 @RunWith 机制，本项目所有测试统一 JUnit4
// （SKILL.md 第七节红线：只用 JUnit4，不引入 JUnit5，不混两套框架）。
// 指定 sdk=[34] 是因为 compileSdk=37 在 Robolectric 4.14 还没对应 android-all 影子实现，
// 选 34 保证 Uri.parse 等 API 可被 shadow 正确执行；manifest=NONE 避免去解析无用 manifest。
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class DeepLinkRouterTest {

    @Test fun repositoryLinksReachNativePagesWithOneDecodedQuery() {
        fun route(path: String) = direct(Uri.parse("https://github.com/$path")).toRoute()
        val owner = "xiaobaiweinuli"
        val repo = "GitMob-Android"
        assertEquals(RepoIssuesRoute(owner, repo, initialQuery = "is:issue state:open 发布"),
            route("$owner/$repo/issues?q=is%3Aissue+state%3Aopen+%E5%8F%91%E5%B8%83"))
        assertEquals(RepoIssuesRoute(owner, repo, initialQuery = "is:issue state:open 发布"), route("$owner/$repo/issues?q=is:issue state:open 发布"))
        assertEquals(RepoPullRequestsRoute("o", "r", initialQuery = "is:merged"), route("o/r/pulls?q=is:merged"))
        assertEquals(RepoDiscussionsRoute("o", "r", initialQuery = "category:Q&A"), route("o/r/discussions?discussions_q=category%3AQ%26A"))
        assertEquals(RepoDiscussionsRoute("o", "r", initialQuery = "C++"), route("o/r/discussions?q=C%2B%2B"))
        assertEquals(RepoCodeSearchRoute("o", "r", initialQuery = "C++"), route("o/r/search?q=C%2B%2B"))
        assertEquals(RepoCodeSearchRoute("o", "r"), route("o/r/search"))
        assertEquals(RepoIssueDetailRoute("o", "r", 12), route("o/r/issues/12?q=x"))
        assertEquals(RepoIssuesRoute("o", "r", initialQuery = "x"), route("o/r/search?q=x&type=issues"))
        assertEquals(RepoPullRequestsRoute("o", "r", initialQuery = "x"), route("o/r/search?q=x&type=pullrequests"))
        assertEquals(RepoDiscussionsRoute("o", "r", initialQuery = "x"), route("o/r/search?q=x&type=discussions"))
    }

    @Test fun globalCategoryLinksPreserveScopeAndEmptyQuery() {
        fun route(path: String) = direct(Uri.parse("https://github.com/$path")).toRoute()
        assertEquals(SearchRoute(query = "label:bug x"), route("search?q=label%3Abug+x"))
        for ((type, category) in listOf("users" to SearchCategory.USERS, "organizations" to SearchCategory.ORGANIZATIONS,
            "repositories" to SearchCategory.REPOSITORIES)) {
            assertEquals(SearchCategoryRoute("x", category, repositoryScope = "o/r"), route("o/r/search?type=$type&q=x"))
            assertEquals(SearchCategoryRoute("", category), route("search?type=$type"))
        }
        assertEquals(SearchCategoryRoute("C%2B", SearchCategory.CODE), route("search?type=code&q=C%252B"))
        assertEquals(null, route("search?type=topics&q=x"))
    }

    @Test
    fun `设备授权地址交给浏览器普通仓库仍正常解析`() {
        for (url in listOf("https://github.com/login/device", "https://github.com/login/device/?source=app#code")) {
            assertEquals(DeepLinkDestination.Unsupported, direct(Uri.parse(url)))
        }
        assertEquals(DeepLinkDestination.RepoOverview("owner", "device"), direct(Uri.parse("https://github.com/owner/device")))
    }

    @Test
    fun `Gist链接按域名解析并兼容旧版短ID`() {
        val id = "c38cacab22bf0fffb94b247e09a4d948"
        listOf(
            "https://gist.github.com/std-microblock/$id",
            "http://gist.github.com/$id",
            "https://gist.github.com/std-microblock/$id/?ref=share#file-main-kt",
            "HTTPS://GIST.GITHUB.COM/$id",
        ).forEach { url ->
            assertEquals(url, DeepLinkDestination.GistDetail(id), direct(Uri.parse(url)))
        }
        assertEquals(DeepLinkDestination.GistDetail("AbC123"), direct(Uri.parse("https://gist.github.com/AbC123")))
    }

    @Test
    fun `Gist非详情路径和无效ID交给浏览器`() {
        listOf("", "std-microblock", "discover", "std-microblock/not-a-gist", "owner/abc/revision",
            "owner/abc/raw", "owner/abc/archive.zip", "owner/abc/download", "owner/abc/def123",
        ).forEach { path ->
            val url = "https://gist.github.com/$path"
            assertEquals(url, DeepLinkDestination.Unsupported, direct(Uri.parse(url)))
        }
    }

    @Test
    fun `只接受HTTP协议和精确GitHub域名`() {
        listOf("https://example.com/owner/repo", "https://github.com.example.com/owner/repo",
            "https://gist.github.com.example.com/owner/abc", "https://gist.githubusercontent.com/owner/abc/raw/file",
            "ftp://github.com/owner/repo", "intent://gist.github.com/owner/abc", "/owner/repo",
        ).forEach { url ->
            assertEquals(url, DeepLinkDestination.Unsupported, direct(Uri.parse(url)))
        }
        assertEquals(DeepLinkDestination.RepoOverview("owner", "repo"), direct(Uri.parse("http://github.com/owner/repo")))
    }


    @Test fun contentLinksPreserveUnresolvedSegmentsIncludingSlashBranches() {
        fun request(path: String) = DeepLinkRouter.parse(Uri.parse("https://github.com/owner/repo/$path"))
        assertEquals(DeepLinkRequest.RepositoryContent("owner", "repo", RepoLinkKind.FILE, listOf("feature", "docs", "src", "App.kt")),
            request("blob/feature/docs/src/App.kt"))
        assertEquals(DeepLinkRequest.RepositoryContent("owner", "repo", RepoLinkKind.DIRECTORY, listOf("feature/docs", "api")),
            request("tree/feature%2Fdocs/api"))
        assertEquals(DeepLinkRequest.RepositoryContent("owner", "repo", RepoLinkKind.HISTORY, listOf("feature", "docs", "src")),
            request("commits/feature/docs/src"))
        val commit = "a".repeat(40)
        assertEquals(DeepLinkRequest.RepositoryContent("owner", "repo", RepoLinkKind.FILE, listOf(commit, "docs", "guide.md")),
            request("blob/$commit/docs/guide.md"))
        assertEquals(DeepLinkRequest.RepositoryContent("owner", "repo", RepoLinkKind.DIRECTORY, listOf(commit)),
            request("tree/$commit"))
        assertEquals(DeepLinkRequest.Direct(DeepLinkDestination.Unsupported), request("blob/main"))
    }

    @Test fun contentLinksOpenExistingPagesWithSerializableSources() {
        val source = RepoContentSource.Link(listOf("feature", "docs", "api"))
        val file = DeepLinkRequest.RepositoryContent("owner", "repo", RepoLinkKind.FILE, source.refAndPath).toRoute()
        val directory = DeepLinkRequest.RepositoryContent("owner", "repo", RepoLinkKind.DIRECTORY, source.refAndPath).toRoute()
        val history = DeepLinkRequest.RepositoryContent("owner", "repo", RepoLinkKind.HISTORY, source.refAndPath).toRoute()
        assertEquals(RepoFileDetailRoute("owner", "repo", source), file)
        assertEquals(RepoCodeRoute("owner", "repo", source), directory)
        assertEquals(RepoCommitsRoute("owner", "repo", source), history)
        assertEquals(file, Json.decodeFromString<RepoFileDetailRoute>(Json.encodeToString(file as RepoFileDetailRoute)))
        assertEquals(directory, Json.decodeFromString<RepoCodeRoute>(Json.encodeToString(directory as RepoCodeRoute)))
        assertEquals(history, Json.decodeFromString<RepoCommitsRoute>(Json.encodeToString(history as RepoCommitsRoute)))
        val known = RepoFileDetailRoute("owner", "repo", "feature/docs", "api/guide.md")
        assertEquals(RepoLinkTarget("feature/docs", "api/guide.md"), known.source)
        assertEquals(known, Json.decodeFromString<RepoFileDetailRoute>(Json.encodeToString(known)))
    }

    @Test fun commitDetailsAreAlreadyUnambiguous() {
        assertEquals(DeepLinkDestination.CommitDetail("owner", "repo", "abcdef1"),
            direct(Uri.parse("https://github.com/owner/repo/commit/abcdef1")))
    }

    private fun direct(uri: Uri): DeepLinkDestination = (DeepLinkRouter.parse(uri) as DeepLinkRequest.Direct).destination

    @Test
    fun `orgs前缀路径解析为Profile目的地`() {
        val uri = Uri.parse("https://github.com/orgs/github")
        assertEquals(DeepLinkDestination.Profile("github"), direct(uri))
    }

    @Test
    fun `单段路径解析为Profile目的地`() {
        val uri = Uri.parse("https://github.com/torvalds")
        assertEquals(DeepLinkDestination.Profile("torvalds"), direct(uri))
    }

    @Test
    fun `issues详情页解析出编号`() {
        val uri = Uri.parse("https://github.com/owner/repo/issues/42")
        assertEquals(DeepLinkDestination.IssueDetail("owner", "repo", 42), direct(uri))
    }

    @Test
    fun `issues列表页无编号`() {
        val uri = Uri.parse("https://github.com/owner/repo/issues")
        assertEquals(DeepLinkDestination.IssueList("owner", "repo"), direct(uri))
    }

    @Test
    fun `pulls列表和pull详情分别解析`() {
        assertEquals(DeepLinkDestination.PullRequestList("owner", "repo"), direct(Uri.parse("https://github.com/owner/repo/pulls")))
        assertEquals(DeepLinkDestination.PullRequestDetail("owner", "repo", 7), direct(Uri.parse("https://github.com/owner/repo/pull/7")))
    }

    @Test
    fun `actions列表和运行详情分别解析`() {
        assertEquals(DeepLinkDestination.Actions("owner", "repo"), direct(Uri.parse("https://github.com/owner/repo/actions")))
        assertEquals(DeepLinkDestination.WorkflowRun("owner", "repo", 123L), direct(Uri.parse("https://github.com/owner/repo/actions/runs/123")))
    }

    @Test
    fun `发行版和贡献者链接解析`() {
        assertEquals(DeepLinkDestination.ReleaseList("owner", "repo"), direct(Uri.parse("https://github.com/owner/repo/releases")))
        assertEquals(DeepLinkDestination.ReleaseDetail("owner", "repo", "v1.0.0"), direct(Uri.parse("https://github.com/owner/repo/releases/tag/v1.0.0")))
        assertEquals(DeepLinkDestination.ReleaseDetail("owner", "repo", "mobile/v1"), direct(Uri.parse("https://github.com/owner/repo/releases/tag/mobile/v1")))
        assertEquals(DeepLinkDestination.Contributors("owner", "repo"), direct(Uri.parse("https://github.com/owner/repo/graphs/contributors")))
    }

    @Test fun releaseDownloadsAndUnsupportedPathsDoNotOpenReleaseList() {
        for (path in listOf("download/v2.1.2/app.apk", "latest/download/app.zip", "latest", "new", "edit/v1", "tag")) {
            assertEquals(path, DeepLinkDestination.Unsupported, direct(Uri.parse("https://github.com/o/r/releases/$path")))
        }
    }
}
