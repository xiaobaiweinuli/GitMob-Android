package com.gitmob.app.ui.stars

import app.cash.turbine.test
import androidx.lifecycle.viewModelScope
import com.gitmob.app.core.error.ApiError
import com.gitmob.app.core.error.ApiResult
import com.gitmob.app.data.model.RepoStarState
import com.gitmob.app.core.error.BannerEvent
import com.gitmob.app.core.error.ErrorEventBus
import com.gitmob.app.core.event.RepoUpdateEvent
import com.gitmob.app.core.event.RepoUpdateEventBus
import com.gitmob.app.data.model.PagedStarredRepos
import com.gitmob.app.data.model.StarFilter
import com.gitmob.app.data.model.StarredRepo
import com.gitmob.app.data.model.UserListSummary
import com.gitmob.app.data.repository.StarRepository
import com.gitmob.app.testutil.MainDispatcherRule
import com.gitmob.app.testutil.AccountSessionRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 纯 JVM 单元测试（直接跑 ./gradlew testDebugUnitTest，
 * 不需要模拟器/真机/APK 安装）。
 *
 * 符合 SKILL.md 第七节「测试规范」ViewModel 范式：
 *   - JUnit4 + kotlinx-coroutines-test + MockK
 *   - MainDispatcherRule
 *   - 不通过 Hilt，直接 new ViewModel(...)，注入 Mock Repository
 *
 * 覆盖：
 *   - 初次加载成功：lists + repos 填充，totalCount 正确，loading 复位
 *   - 初次加载失败 → retry 成功（失败恢复）
 *   - refresh 重置游标并重新请求 lists 和 repos
 *   - selectFilter 切换 All/ByList：清空当前 repos 并重新加载对应数据源
 *   - hasNextPage=true 时 loadMore 追加
 *   - unstarRepo 成功：本地从 repos 里移除并广播 StarChanged 事件
 *   - 跨 VM 事件：收到 StarChanged(isStarred=false) 时从本页移除对应条目
 *   - 并发：refresh + loadMore 顺序执行不崩
 */
class StarsViewModelTest {
    @get:Rule val accounts = AccountSessionRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun fakeLists() = listOf(
        UserListSummary(id = "L1", name = "Work", slug = "work", description = null, isPrivate = false, itemCount = 3),
        UserListSummary(id = "L2", name = "Fun", slug = "fun", description = null, isPrivate = true, itemCount = 7),
    )

    private fun fakeStarred(prefix: String, count: Int, hasNext: Boolean = false) = PagedStarredRepos(
        totalCount = count,
        items = (1..count).map { i ->
            StarredRepo(
                id = "$prefix-$i", name = "repo$i", url = "https://github.com/$prefix/repo$i",
                description = null, homepageUrl = null,
                ownerLogin = prefix, ownerAvatarUrl = null,
                isPrivate = false, isArchived = false,
                languageName = "Kotlin", languageColor = "#A97BFF",
                stargazerCount = i * 10, forkCount = 0, openIssueCount = 0,
                topics = emptyList(), defaultBranchName = "main",
            )
        },
        hasNextPage = hasNext,
        endCursor = if (hasNext) "cur" else null,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `membership event replaces pending counts and pagination with fresh selected list`() = runTest(accounts.context) {
        val stars = mockk<StarRepository>()
        val events = RepoUpdateEventBus()
        val oldCounts = CompletableDeferred<ApiResult<List<UserListSummary>>>()
        val oldPage = CompletableDeferred<ApiResult<PagedStarredRepos>>()
        coEvery { stars.getLists() } coAnswers { withContext(NonCancellable) { oldCounts.await() } }
        coEvery { stars.getViewerStarred(after = null) } returns ApiResult.Success(fakeStarred("all", 2))
        coEvery { stars.getListItems("L1", null) } returns ApiResult.Success(fakeStarred("list", 2, hasNext = true))
        coEvery { stars.getListItems("L1", "cur") } coAnswers { withContext(NonCancellable) { oldPage.await() } }
        val vm = StarsViewModel(stars, events, ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        vm.selectFilter(StarFilter.ByList(fakeLists().first()))
        vm.loadMore()
        val freshLists = fakeLists().map { it.copy(itemCount = 1) }
        coEvery { stars.getListsFresh() } returns ApiResult.Success(freshLists)
        coEvery { stars.getListItems("L1", null) } returns ApiResult.Success(fakeStarred("list", 1))
        events.emit(RepoUpdateEvent.StarListsChanged("list", "repo2", emptySet()))
        oldCounts.complete(ApiResult.Success(fakeLists()))
        oldPage.complete(ApiResult.Success(fakeStarred("old", 3)))
        advanceUntilIdle()
        assertEquals(freshLists, vm.state.value.lists)
        assertEquals(1, (vm.state.value.selectedFilter as StarFilter.ByList).list.itemCount)
        assertEquals(1, vm.state.value.totalCount)
        assertEquals(listOf("list-1"), vm.state.value.repos.map { it.id })
        assertFalse(vm.state.value.isLoadingMore)
        coVerify(exactly = 1) { stars.getViewerStarred(after = null) }
        vm.viewModelScope.cancel()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `successful list assignment broadcasts and refreshes counts without reloading all stars`() = runTest {
        val stars = mockk<StarRepository>()
        val events = RepoUpdateEventBus()
        coEvery { stars.getLists() } returns ApiResult.Success(fakeLists())
        coEvery { stars.getViewerStarred(after = null) } returns ApiResult.Success(fakeStarred("repo", 1))
        coEvery { stars.getListsContaining("repo-1") } returns ApiResult.Success(setOf("L1"))
        coEvery { stars.updateListsForItem("repo-1", emptySet()) } returns ApiResult.Success(Unit)
        val refreshed = fakeLists().map { it.copy(itemCount = 2) }
        coEvery { stars.getListsFresh() } returns ApiResult.Success(refreshed)
        val vm = StarsViewModel(stars, events, ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        events.eventsFor(accounts.session.epoch).test {
            vm.openAddToList(vm.state.value.repos.single())
            vm.toggleListSelection("L1")
            vm.confirmAddToList()
            assertEquals(RepoUpdateEvent.StarListsChanged("repo", "repo1", emptySet()), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        advanceUntilIdle()
        assertNull(vm.state.value.addToListTarget)
        assertEquals(refreshed, vm.state.value.lists)
        coVerify(exactly = 1) { stars.getViewerStarred(after = null) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `初次加载成功时填充lists和repos以及totalCount`() = runTest {
        val starRepo = mockk<StarRepository>()
        coEvery { starRepo.getLists() } returns ApiResult.Success(fakeLists())
        coEvery { starRepo.getViewerStarred(after = null) } returns ApiResult.Success(fakeStarred("a", 5))

        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()

        assertFalse(vm.state.value.isLoading)
        assertEquals(2, vm.state.value.lists.size)
        assertEquals(5, vm.state.value.repos.size)
        assertEquals(5, vm.state.value.totalCount)
        assertFalse(vm.state.value.loadFailed)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `初次加载失败时loadFailed为true retry成功`() = runTest {
        val starRepo = mockk<StarRepository>()
        coEvery { starRepo.getLists() } returns ApiResult.Success(fakeLists())
        coEvery { starRepo.getViewerStarred(after = null) } returns
                ApiResult.Failure(ApiError.NetworkError) andThen
                ApiResult.Success(fakeStarred("b", 2))

        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        assertTrue(vm.state.value.loadFailed)
        assertEquals(0, vm.state.value.repos.size)

        vm.retry()
        assertFalse(vm.state.value.loadFailed)
        assertEquals(2, vm.state.value.repos.size)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `selectFilter切换时清空repos并重载对应筛选源`() = runTest {
        val starRepo = mockk<StarRepository>()
        val allPage = fakeStarred("all", 3)
        val listPage = fakeStarred("list", 2)
        coEvery { starRepo.getLists() } returns ApiResult.Success(fakeLists())
        coEvery { starRepo.getViewerStarred(after = null) } returns ApiResult.Success(allPage)
        coEvery { starRepo.getListItems("L1", null) } returns ApiResult.Success(listPage)

        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        val allSize = vm.state.value.repos.size
        assertTrue(vm.state.value.selectedFilter is StarFilter.All)

        vm.selectFilter(StarFilter.ByList(fakeLists().first()))
        assertTrue(vm.state.value.selectedFilter is StarFilter.ByList)
        // 切换后 repos 大小应该等于按 list 查询的数量
        assertEquals(listPage.items.size, vm.state.value.repos.size)
        // 切换到同样的 filter 时（重复选 ByList）不会再发请求（因为 selectFilter 有 early return 判等）
        vm.selectFilter(StarFilter.ByList(fakeLists().first()))
        assertEquals(listPage.items.size, vm.state.value.repos.size)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `同一仓库在全部分组再回到全部时保持完整预勾选`() = runTest {
        val starRepo = mockk<StarRepository>()
        val page = fakeStarred("same", 1)
        val membership = setOf("L1", "L2")
        coEvery { starRepo.getLists() } returns ApiResult.Success(fakeLists())
        coEvery { starRepo.getListsFresh() } returns ApiResult.Success(fakeLists())
        coEvery { starRepo.getViewerStarred(null) } returns ApiResult.Success(page)
        coEvery { starRepo.getListItems("L1", null) } returns ApiResult.Success(page.copy(items = page.items.map { it.copy() }))
        coEvery { starRepo.getListsContaining("same-1") } returns ApiResult.Success(membership)
        coEvery { starRepo.updateListsForItem("same-1", membership) } returns ApiResult.Success(Unit)

        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        for (filter in listOf(StarFilter.All, StarFilter.ByList(fakeLists().first()), StarFilter.All)) {
            vm.selectFilter(filter)
            vm.openAddToList(vm.state.value.repos.single())
            assertEquals(membership, vm.state.value.addToListSelection)
            assertFalse(vm.state.value.isLoadingAddToListSelection)
            vm.dismissAddToList()
        }
        vm.openAddToList(vm.state.value.repos.single())
        vm.confirmAddToList()
        coVerify(exactly = 4) { starRepo.getListsContaining("same-1") }
        coVerify(exactly = 1) { starRepo.updateListsForItem("same-1", membership) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `归属读取期间不能提交且读取失败关闭弹窗并提示错误`() = runTest {
        val starRepo = mockk<StarRepository>()
        val pending = CompletableDeferred<ApiResult<Set<String>>>()
        coEvery { starRepo.getListsContaining("repo-1") } coAnswers { pending.await() }
        val errors = ErrorEventBus()
        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), errors, accounts.session)

        errors.eventsFor(accounts.session.epoch).test {
            vm.openAddToList(fakeStarred("repo", 1).items.single())
            assertTrue(vm.state.value.isLoadingAddToListSelection)
            vm.toggleListSelection("L1")
            vm.confirmAddToList()
            assertTrue(vm.state.value.addToListSelection.isEmpty())
            coVerify(exactly = 0) { starRepo.updateListsForItem(any(), any()) }

            pending.complete(ApiResult.Failure(ApiError.NetworkError))
            assertEquals(BannerEvent.Error(ApiError.NetworkError), awaitItem())
            assertNull(vm.state.value.addToListTarget)
            assertFalse(vm.state.value.isLoadingAddToListSelection)
            vm.confirmAddToList()
            coVerify(exactly = 0) { starRepo.updateListsForItem(any(), any()) }
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `打开另一个仓库时取消旧归属请求且不覆盖新勾选`() = runTest {
        val starRepo = mockk<StarRepository>()
        val pending = CompletableDeferred<ApiResult<Set<String>>>()
        var cancelled = false
        coEvery { starRepo.getListsContaining("old-1") } coAnswers {
            try {
                pending.await()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        coEvery { starRepo.getListsContaining("new-1") } returns ApiResult.Success(setOf("L2"))
        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)

        vm.openAddToList(fakeStarred("old", 1).items.single())
        vm.openAddToList(fakeStarred("new", 1).items.single())
        assertTrue(cancelled)
        pending.complete(ApiResult.Success(setOf("L1")))
        assertEquals("new-1", vm.state.value.addToListTarget?.id)
        assertEquals(setOf("L2"), vm.state.value.addToListSelection)
        assertFalse(vm.state.value.isLoadingAddToListSelection)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `关闭弹窗取消归属请求并清理加载状态`() = runTest {
        val starRepo = mockk<StarRepository>()
        val pending = CompletableDeferred<ApiResult<Set<String>>>()
        var cancelled = false
        coEvery { starRepo.getListsContaining(any()) } coAnswers {
            try {
                pending.await()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)
        vm.openAddToList(fakeStarred("repo", 1).items.single())
        vm.dismissAddToList()
        assertTrue(cancelled)
        assertNull(vm.state.value.addToListTarget)
        assertFalse(vm.state.value.isLoadingAddToListSelection)
        pending.complete(ApiResult.Success(setOf("L1")))
        assertTrue(vm.state.value.addToListSelection.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun `保存过程中不重复提交或切换目标仓库`() = runTest {
        val starRepo = mockk<StarRepository>()
        val pendingSave = CompletableDeferred<ApiResult<Unit>>()
        coEvery { starRepo.getListsContaining("repo-1") } returns ApiResult.Success(setOf("L1"))
        coEvery { starRepo.updateListsForItem("repo-1", setOf("L1")) } coAnswers { pendingSave.await() }
        coEvery { starRepo.getLists() } returns ApiResult.Success(fakeLists())
        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)

        vm.openAddToList(fakeStarred("repo", 1).items.single())
        vm.confirmAddToList()
        vm.confirmAddToList()
        vm.toggleListSelection("L2")
        vm.dismissAddToList()
        vm.openAddToList(fakeStarred("other", 1).items.single())
        assertEquals("repo-1", vm.state.value.addToListTarget?.id)
        assertEquals(setOf("L1"), vm.state.value.addToListSelection)
        coVerify(exactly = 1) { starRepo.updateListsForItem(any(), any()) }
        coVerify(exactly = 0) { starRepo.getListsContaining("other-1") }
        pendingSave.complete(ApiResult.Success(Unit))
        assertFalse(vm.state.value.isSavingAddToList)
        assertNull(vm.state.value.addToListTarget)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `hasNextPage为true时loadMore追加repos`() = runTest {
        val starRepo = mockk<StarRepository>()
        val p1 = fakeStarred("p1", 3, hasNext = true)
        val p2 = fakeStarred("p2", 2, hasNext = false)
        coEvery { starRepo.getLists() } returns ApiResult.Success(emptyList())
        coEvery { starRepo.getViewerStarred(after = null) } returns ApiResult.Success(p1)
        coEvery { starRepo.getViewerStarred(after = "cur") } returns ApiResult.Success(p2)

        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        assertEquals(3, vm.state.value.repos.size)
        assertTrue(vm.state.value.hasNextPage)

        vm.loadMore()
        assertEquals(5, vm.state.value.repos.size)
        assertFalse(vm.state.value.hasNextPage)
        coVerify(exactly = 1) { starRepo.getViewerStarred(after = "cur") }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `unstarRepo成功时从repos里移除对应条目并广播StarChanged`() = runTest {
        val starRepo = mockk<StarRepository>()
        val bus = RepoUpdateEventBus()
        coEvery { starRepo.getLists() } returns ApiResult.Success(emptyList())
        coEvery { starRepo.getViewerStarred(after = null) } returns ApiResult.Success(fakeStarred("u", 3))
        coEvery { starRepo.unstarRepo(any()) } returns ApiResult.Success(RepoStarState(false, 24))

        val vm = StarsViewModel(starRepo, bus, ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        val beforeSize = vm.state.value.repos.size // 3
        val target = vm.state.value.repos[1] // id=u-2, name=repo2, ownerLogin=u
        val expectedCountAfter = 24

        bus.eventsFor(accounts.session.epoch).test {
            vm.unstarRepo(target)
            assertEquals(beforeSize - 1, vm.state.value.repos.size)
            assertFalse(vm.state.value.repos.any { it.id == target.id })

            // expectMostRecentItem 拿到最新的事件
            val latest = expectMostRecentItem()
            if (latest is RepoUpdateEvent.StarChanged) {
                assertEquals("u", latest.owner)
                assertEquals("repo2", latest.name)
                assertFalse(latest.isStarred)
                assertEquals(expectedCountAfter, latest.stargazerCount)
            } else {
                // 如果不是 StarChanged，说明顺序不对（unstarRepo 之前 ViewModel init 里 collect 的事件先到了），那等下一个
                val next = awaitItem()
                assertTrue(next is RepoUpdateEvent.StarChanged)
                val evt = next as RepoUpdateEvent.StarChanged
                assertEquals("u", evt.owner)
                assertEquals("repo2", evt.name)
                assertFalse(evt.isStarred)
                assertEquals(expectedCountAfter, evt.stargazerCount)
            }
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `取消后服务器仍已星标时保留仓库并同步服务器数量`() = runTest {
        val starRepo = mockk<StarRepository>()
        coEvery { starRepo.getLists() } returns ApiResult.Success(emptyList())
        coEvery { starRepo.getViewerStarred(after = null) } returns ApiResult.Success(fakeStarred("u", 1))
        coEvery { starRepo.unstarRepo(any()) } returns ApiResult.Success(RepoStarState(true, 15))
        val bus = RepoUpdateEventBus()
        val vm = StarsViewModel(starRepo, bus, ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()

        bus.eventsFor(accounts.session.epoch).test {
            vm.unstarRepo(vm.state.value.repos.single())
            assertEquals(15, vm.state.value.repos.single().stargazerCount)
            assertEquals(RepoUpdateEvent.StarChanged("u", "repo1", true, 15), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `跨VM事件_收到StarChanged取消星标时从repos移除对应条目`() = runTest(accounts.context) {
        val starRepo = mockk<StarRepository>()
        val bus = RepoUpdateEventBus()
        coEvery { starRepo.getLists() } returns ApiResult.Success(emptyList())
        coEvery { starRepo.getViewerStarred(after = null) } returns ApiResult.Success(fakeStarred("v", 3))

        val vm = StarsViewModel(starRepo, bus, ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        assertEquals(3, vm.state.value.repos.size)

        // 发一个"取消星标"事件 → StarsViewModel 的 StarChanged 分支里 isStarred=false 会 filterNot 掉
        bus.emit(
            RepoUpdateEvent.StarChanged(
                owner = "v", name = "repo2", isStarred = false, stargazerCount = 10,
            ),
        )
        kotlinx.coroutines.delay(20)
        assertEquals(2, vm.state.value.repos.size)
        assertFalse(vm.state.value.repos.any { it.ownerLogin == "v" && it.name == "repo2" })
        vm.viewModelScope.cancel()
    }

    @Test
    fun `并发场景_refresh加loadMore不崩溃`() = runTest {
        val starRepo = mockk<StarRepository>()
        coEvery { starRepo.getLists() } returns ApiResult.Success(fakeLists())
        coEvery { starRepo.getListsFresh() } returns ApiResult.Success(fakeLists())
        coEvery { starRepo.getViewerStarred(after = null) } returns
                ApiResult.Success(fakeStarred("x", 3, hasNext = true))
        coEvery { starRepo.getAllViewerStarredFresh() } returns
                ApiResult.Success(fakeStarred("fresh", 3, hasNext = true))
        coEvery { starRepo.getViewerStarred(after = "cur") } returns
                ApiResult.Success(fakeStarred("y", 1, hasNext = false))

        val vm = StarsViewModel(starRepo, RepoUpdateEventBus(), ErrorEventBus(), accounts.session)
        vm.loadIfNeeded()
        vm.refresh()
        vm.loadMore()
        assertFalse(vm.state.value.isLoading)
        assertFalse(vm.state.value.isRefreshing)
        assertFalse(vm.state.value.isLoadingMore)
        coVerify(exactly = 1) { starRepo.getListsFresh() }
        coVerify(exactly = 1) { starRepo.getAllViewerStarredFresh() }
        vm.viewModelScope.cancel()
    }
}
