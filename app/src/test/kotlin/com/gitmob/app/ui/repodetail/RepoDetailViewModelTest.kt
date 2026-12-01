package com.gitmob.app.ui.repodetail

import com.gitmob.app.testutil.libraryRepositoryStub

import app.cash.turbine.test
import androidx.lifecycle.viewModelScope
import com.gitmob.app.core.error.ApiError
import com.gitmob.app.core.error.ApiResult
import com.gitmob.app.core.error.BannerEvent
import com.gitmob.app.core.error.ErrorEventBus
import com.gitmob.app.core.event.RepoUpdateEvent
import com.gitmob.app.core.event.RepoUpdateEventBus
import com.gitmob.app.core.event.RepoTransferPendingStore
import com.gitmob.app.core.event.PendingRepositoryTransfer
import com.gitmob.app.core.markdown.MarkdownRenderer
import com.gitmob.app.core.permission.RepoCapabilities
import com.gitmob.app.core.permission.RepoPermission
import com.gitmob.app.core.permission.toCapabilities
import com.gitmob.app.data.model.RepositoryFork
import com.gitmob.app.data.model.RepositoryForkCheck
import androidx.lifecycle.SavedStateHandle
import com.gitmob.app.data.model.RepoDetail
import com.gitmob.app.data.model.RepoStarState
import com.gitmob.app.data.model.cardData
import com.gitmob.app.data.model.RepoReadme
import com.gitmob.app.data.model.CreatedRepository
import com.gitmob.app.data.model.RepositoryCreateOwner
import com.gitmob.app.data.model.RepositoryCreateOwnerPage
import com.gitmob.app.data.model.RepositoryCreateOwnerType
import com.gitmob.app.data.model.RepositoryTransferTarget
import com.gitmob.app.data.model.UserListSummary
import com.gitmob.app.data.repository.RepoDetailRepository
import com.gitmob.app.data.repository.RepoRepository
import com.gitmob.app.data.repository.StarRepository
import com.gitmob.app.testutil.MainDispatcherRule
import com.gitmob.app.testutil.AccountSessionRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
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
 *   - 不引入 Hilt，直接 new ViewModel(...)，注入 Mock 依赖
 *
 * 覆盖：
 *   - init + load 成功：detail 填充 + README render 后成 HTML，currentRef 用默认分支
 *   - README 缺失：readmeHtml 为 null，不算整页失败
 *   - detail 加载失败时 loadFailed 为 true，retry 成功
 *   - toggleStar 未星标转已星标：使用服务端 stargazerCount 且广播 StarChanged 事件
 *   - toggleStar 失败：不改任何状态
 *   - 跨 VM 事件：BranchSwitched 触发 currentRef 更新并重新加载 README
 *   - 并发：refresh + toggleStar 顺序执行不崩溃
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RepoDetailViewModelTest {
    @get:Rule val accounts = AccountSessionRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun fakeDetail(
        viewerHasStarred: Boolean = false,
        stargazerCount: Int = 42,
        branch: String = "main",
        description: String? = null,
        topics: List<String> = emptyList(),
        capabilities: RepoCapabilities = RepoCapabilities.NONE,
        ownerIsViewer: Boolean = false,
        forkingAllowed: Boolean = true,
    ) = RepoDetail(
        id = "R_123", name = "greetings", ownerLogin = "octo", ownerAvatarUrl = null,
        description = description, homepageUrl = null,
        isPrivate = false, isArchived = false, isTemplate = false, isFork = false,
        forkedFromOwner = null, forkedFromName = null,
        stargazerCount = stargazerCount, viewerHasStarred = viewerHasStarred,
        forkCount = 1, openIssueCount = 2, openPrCount = 3, watcherCount = 4,
        viewerSubscription = "UNSUBSCRIBED",
        licenseName = null, licenseSpdxId = null,
        branchCount = 1, defaultBranchName = branch,
        releaseCount = 0, latestReleaseName = null, latestReleaseTag = null,
        languageName = "Java", languageColor = "#b07219",
        topics = topics,
        capabilities = capabilities,
        ownerIsViewer = ownerIsViewer,
        forkingAllowed = forkingAllowed,
    )

    @Test
    fun `saving membership reloads server counts and keeps success when follow up fails`() = runTest {
        for (failRefresh in listOf(false, true)) {
            val stars = listRepository()
            val events = RepoUpdateEventBus()
            val vm = listViewModel(stars, events = events)
            val refreshed = listFixtures.map { it.copy(itemCount = 0) }
            coEvery { stars.getLists() } returns if (failRefresh) ApiResult.Failure(ApiError.NetworkError)
                else ApiResult.Success(refreshed)
            coEvery { stars.updateListsForItem("R_123", emptySet()) } returns ApiResult.Success(Unit)
            events.eventsFor(accounts.session.epoch).test {
                vm.openStarListSelector()
                vm.toggleStarList("L1")
                vm.saveStarLists()
                assertEquals(RepoUpdateEvent.StarListsChanged("octo", "greetings", emptySet()), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            advanceUntilIdle()
            assertFalse(vm.state.value.showStarListSelector)
            assertFalse(vm.state.value.isSavingStarLists)
            assertTrue(vm.state.value.starListMembership.isEmpty())
            assertEquals(!failRefresh, vm.state.value.starListsLoaded)
            if (!failRefresh) assertEquals(refreshed, vm.state.value.starLists)
            coVerify(exactly = 1) { stars.getListsContaining("R_123") }
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `consecutive membership events preserve the selector draft and ignore late counts`() = runTest(accounts.context) {
        val stars = listRepository()
        val events = RepoUpdateEventBus()
        val vm = listViewModel(stars, events = events)
        vm.openStarListSelector()
        vm.toggleStarList("L2")
        val pending = CompletableDeferred<ApiResult<List<UserListSummary>>>()
        coEvery { stars.getLists() } coAnswers { withContext(NonCancellable) { pending.await() } }
        events.emit(RepoUpdateEvent.StarListsChanged("another", "repo", setOf("L2")))
        advanceUntilIdle()
        assertTrue(vm.state.value.isLoadingStarLists)
        val refreshed = listFixtures.map { it.copy(itemCount = 9) }
        coEvery { stars.getLists() } returns ApiResult.Success(refreshed)
        events.emit(RepoUpdateEvent.StarListsChanged("another", "second", emptySet()))
        advanceUntilIdle()
        pending.complete(ApiResult.Success(listFixtures))
        advanceUntilIdle()
        assertEquals(refreshed, vm.state.value.starLists)
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        assertEquals(setOf("L1", "L2"), vm.state.value.starListSelection)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `membership refresh waits for creation and preserves the newly selected list`() = runTest(accounts.context) {
        for ((succeeds, refreshSucceeds) in listOf(true to true, false to true, false to false)) {
            val stars = listRepository()
            val events = RepoUpdateEventBus()
            val vm = listViewModel(stars, events = events)
            vm.openStarListSelector()
            vm.toggleStarList("L2")
            vm.openCreateListDialog()
            val created = listFixtures.first().copy(id = "L3", name = "New", itemCount = 0)
            val pending = CompletableDeferred<ApiResult<UserListSummary>>()
            coEvery { stars.createList("New", null, false) } coAnswers { pending.await() }
            vm.createList("New", null, false)
            events.emit(RepoUpdateEvent.StarListsChanged("another", "repo", emptySet()))
            advanceUntilIdle()
            coVerify(exactly = 1) { stars.getLists() }
            assertTrue(vm.state.value.isCreatingList)
            val refreshed = if (succeeds) listFixtures + created else listFixtures
            coEvery { stars.getLists() } returns if (refreshSucceeds) ApiResult.Success(refreshed)
                else ApiResult.Failure(ApiError.NetworkError)
            pending.complete(if (succeeds) ApiResult.Success(created) else ApiResult.Failure(ApiError.NetworkError))
            advanceUntilIdle()
            assertFalse(vm.state.value.isCreatingList)
            assertFalse(vm.state.value.isLoadingStarLists)
            assertEquals(refreshed, vm.state.value.starLists)
            assertEquals(refreshSucceeds, vm.state.value.showStarListSelector)
            assertEquals(!succeeds && refreshSucceeds, vm.state.value.showCreateListDialog)
            assertEquals(refreshSucceeds, vm.state.value.starListsLoaded)
            assertEquals(if (succeeds) setOf("L1", "L2", "L3") else setOf("L1", "L2"), vm.state.value.starListSelection)
            if (succeeds) {
                vm.toggleStarList("L3")
                assertEquals(setOf("L1", "L2"), vm.state.value.starListSelection)
            }
            coVerify(exactly = 2) { stars.getLists() }
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `favoritesRefreshOnEachSuccessfulLoadWhileHistoryRecordsOnlyOnce`() = runTest {
        val details = mockk<RepoDetailRepository>()
        val refreshedDetail = fakeDetail(stargazerCount = 84)
        coEvery { details.getRepoDetail(any(), any()) } returnsMany listOf(
            ApiResult.Failure(ApiError.NetworkError), ApiResult.Success(fakeDetail()), ApiResult.Success(refreshedDetail),
        )
        coEvery { details.getReadme(any(), any(), any()) } returns ApiResult.Success(null)
        val library = libraryRepositoryStub()
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, library, mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("octo", "greetings")
        advanceUntilIdle()
        coVerify(exactly = 0) { library.recordVisit(any(), any(), any()) }
        coVerify(exactly = 0) { library.refreshFavorite(any(), any(), any()) }
        vm.retry()
        advanceUntilIdle()
        vm.load()
        advanceUntilIdle()
        coVerify(exactly = 1) { library.recordVisit(accounts.session.epoch, "R_123", any()) }
        coVerify(exactly = 2) { library.refreshFavorite(accounts.session.epoch, "R_123", any()) }
        coVerify(exactly = 1) { library.refreshFavorite(accounts.session.epoch, "R_123", refreshedDetail.cardData()) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `pendingFavoriteRefreshDoesNotBlockHistoryOrContentAndFailureUsesErrorBus`() = runTest {
        val details = mockk<RepoDetailRepository>()
        val detail = fakeDetail()
        coEvery { details.getRepoDetail(any(), any()) } returns ApiResult.Success(detail)
        coEvery { details.getReadme(any(), any(), any()) } returns ApiResult.Success(null)
        val library = libraryRepositoryStub()
        val pendingRefresh = CompletableDeferred<ApiResult<Unit>>()
        coEvery { library.refreshFavorite(any(), any(), any()) } coAnswers { pendingRefresh.await() }
        val errors = ErrorEventBus()
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), makeFakeRenderer(), RepoUpdateEventBus(), errors, mockk(), RepoTransferPendingStore(), accounts.session, library, mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        errors.eventsFor(accounts.session.epoch).test {
            vm.init("octo", "greetings")
            advanceUntilIdle()
            assertEquals(detail, vm.state.value.detail)
            assertFalse(vm.state.value.isLoading)
            coVerify(exactly = 1) { library.recordVisit(accounts.session.epoch, detail.id, detail.cardData()) }
            pendingRefresh.complete(ApiResult.Failure(ApiError.Unknown("Local write failed")))
            assertEquals(BannerEvent.Error(ApiError.Unknown("Local write failed")), awaitItem())
            assertEquals(detail, vm.state.value.detail)
            assertFalse(vm.state.value.loadFailed)
        }
        vm.viewModelScope.cancel()
    }

    private val fakeMd = "# Hello\nworld"
    private val fakeHtml = "<h1>Hello</h1>\n<p>world</p>"

    private fun makeFakeRenderer(): MarkdownRenderer {
        val md = mockk<MarkdownRenderer>()
        every { md.renderToHtml(any()) } answers { firstArg<String>().let { "# $it" } } // 随便返回个什么
        return md
    }

    @Test
    fun `init加载成功时填充detail和render后的readme currentRef使用默认分支`() = runTest {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("octo", "greetings") } returns ApiResult.Success(fakeDetail())
        coEvery { detailRepo.getReadme("octo", "greetings", "main") } returns
                ApiResult.Success(RepoReadme(fakeMd, com.gitmob.app.data.model.RepoDocumentContext("octo", "greetings", "main", "docs/README.md"), false))
        val md = mockk<MarkdownRenderer>()
        every { md.renderToHtml(fakeMd) } returns fakeHtml

        val vm = RepoDetailViewModel(detailRepo, mockk(), mockk(), md, RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("octo", "greetings")
        val loadedState = withTimeout(5_000) {
            vm.state.first { it.readmeHtml == fakeHtml }
        }
        assertNotNull(loadedState.detail)
        assertEquals("main", loadedState.currentRef)
        assertEquals(fakeHtml, loadedState.readmeHtml)
        assertEquals(com.gitmob.app.data.model.RepoDocumentContext("octo", "greetings", "main", "docs/README.md"), loadedState.readmeContext)
        assertFalse(loadedState.isLoading)
        assertFalse(loadedState.isLoadingReadme)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `README缺失时readmeHtml为null detail依然加载成功不算整页失败`() = runTest {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("a", "b") } returns ApiResult.Success(fakeDetail())
        coEvery { detailRepo.getReadme("a", "b", "main") } returns
                ApiResult.Success(null)

        val vm = RepoDetailViewModel(detailRepo, mockk(), mockk(), makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("a", "b")
        assertNotNull(vm.state.value.detail)
        assertNull(vm.state.value.readmeHtml)
        assertFalse(vm.state.value.loadFailed)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `detail加载失败时loadFailed为true retry能再次请求`() = runTest {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("x", "y") } returns
                ApiResult.Failure(ApiError.NetworkError) andThen
                ApiResult.Success(fakeDetail())
        coEvery { detailRepo.getReadme(any(), any(), any()) } returns
                ApiResult.Failure(ApiError.Unknown("no"))

        val vm = RepoDetailViewModel(detailRepo, mockk(), mockk(), makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("x", "y")
        assertTrue(vm.state.value.loadFailed)
        assertNull(vm.state.value.detail)

        vm.retry()
        assertFalse(vm.state.value.loadFailed)
        assertNotNull(vm.state.value.detail)
        coVerify(exactly = 2) { detailRepo.getRepoDetail("x", "y") }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `toggleStar使用服务端数量而非本地加1并广播StarChanged事件`() = runTest {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("o", "n") } returns ApiResult.Success(
            fakeDetail(viewerHasStarred = false, stargazerCount = 907),
        )
        coEvery { detailRepo.getReadme(any(), any(), any()) } returns
                ApiResult.Failure(ApiError.Unknown("no"))
        val starRepo = mockk<StarRepository>()
        coEvery { starRepo.starRepo(any()) } returns ApiResult.Success(RepoStarState(true, 910))
        coEvery { starRepo.getLists() } returns ApiResult.Success(emptyList())
        coEvery { starRepo.getListsContaining(any()) } returns ApiResult.Success(emptySet())
        val bus = RepoUpdateEventBus()

        val vm = RepoDetailViewModel(detailRepo, mockk(), starRepo, makeFakeRenderer(), bus, ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("o", "n")
        assertFalse(vm.state.value.detail!!.viewerHasStarred)
        assertEquals(907, vm.state.value.detail!!.stargazerCount)

        bus.eventsFor(accounts.session.epoch).test {
            vm.toggleStar()
            assertTrue(vm.state.value.detail!!.viewerHasStarred)
            assertEquals(910, vm.state.value.detail!!.stargazerCount)
            val evt = awaitItem() as RepoUpdateEvent.StarChanged
            assertEquals(true, evt.isStarred)
            assertEquals(910, evt.stargazerCount)
            cancelAndIgnoreRemainingEvents()
        }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `取消最后一颗星使用服务端零计数`() = runTest {
        val stars = listRepository()
        coEvery { stars.unstarRepo("R_123") } returns ApiResult.Success(RepoStarState(false, 0))
        val vm = listViewModel(stars, detail = fakeDetail(viewerHasStarred = true, stargazerCount = 1))

        vm.toggleStar()

        assertFalse(vm.state.value.detail!!.viewerHasStarred)
        assertEquals(0, vm.state.value.detail!!.stargazerCount)
        assertFalse(vm.state.value.isStarring)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `详情同步其他页面的星标状态并忽略其他仓库`() = runTest(accounts.context) {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.getRepoDetail("o", "n") } returns ApiResult.Success(fakeDetail(viewerHasStarred = true))
        coEvery { details.getReadme(any(), any(), any()) } returns ApiResult.Success(null)
        val bus = RepoUpdateEventBus()
        val vm = RepoDetailViewModel(details, mockk(), listRepository(), makeFakeRenderer(), bus, ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("o", "n")

        bus.emit(RepoUpdateEvent.StarChanged("other", "n", false, 999))
        assertEquals(42, vm.state.value.detail!!.stargazerCount)
        assertTrue(vm.state.value.detail!!.viewerHasStarred)
        bus.emit(RepoUpdateEvent.StarChanged("o", "n", false, 24))
        assertEquals(24, vm.state.value.detail!!.stargazerCount)
        assertFalse(vm.state.value.detail!!.viewerHasStarred)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `toggleStar失败时不改detail任何字段`() = runTest {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("o", "n") } returns ApiResult.Success(
            fakeDetail(viewerHasStarred = false, stargazerCount = 7),
        )
        coEvery { detailRepo.getReadme(any(), any(), any()) } returns
                ApiResult.Failure(ApiError.Unknown("no"))
        val starRepo = mockk<StarRepository>()
        coEvery { starRepo.starRepo(any()) } returns ApiResult.Failure(ApiError.Forbidden)

        val vm = RepoDetailViewModel(detailRepo, mockk(), starRepo, makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("o", "n")
        vm.toggleStar()
        // 失败时 Success 分支的 update 不执行，保持原值
        assertFalse(vm.state.value.detail!!.viewerHasStarred)
        assertEquals(7, vm.state.value.detail!!.stargazerCount)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `跨VM事件_BranchSwitched会更新currentRef并重载README`() = runTest(accounts.context) {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("a", "b") } returns ApiResult.Success(fakeDetail(branch = "main"))
        coEvery { detailRepo.getReadme("a", "b", "main") } returns
                ApiResult.Success(RepoReadme("# main", com.gitmob.app.data.model.RepoDocumentContext("a", "b", "main", ".github/README.md"), false))
        coEvery { detailRepo.getReadme("a", "b", "dev") } returns
                ApiResult.Success(RepoReadme("# dev", com.gitmob.app.data.model.RepoDocumentContext("a", "b", "dev", "README.md"), false))

        val md = mockk<MarkdownRenderer>()
        every { md.renderToHtml("# main") } returns "<h1>main</h1>"
        every { md.renderToHtml("# dev") } returns "<h1>dev</h1>"

        val bus = RepoUpdateEventBus()
        val vm = RepoDetailViewModel(detailRepo, mockk(), mockk(), md, bus, ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("a", "b")
        withTimeout(5_000) {
            vm.state.first { it.readmeHtml == "<h1>main</h1>" }
        }

        bus.emit(RepoUpdateEvent.BranchSwitched(owner = "a", name = "b", ref = "dev"))
        val devState = withTimeout(5_000) {
            vm.state.first { it.currentRef == "dev" && it.readmeHtml == "<h1>dev</h1>" }
        }
        assertEquals("dev", devState.currentRef)
        assertEquals("<h1>dev</h1>", devState.readmeHtml)
        assertEquals("dev", devState.readmeContext?.ref)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `并发场景_refresh和toggleStar同时触发不崩溃`() = runTest {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("c", "d") } returns ApiResult.Success(fakeDetail())
        coEvery { detailRepo.getReadme(any(), any(), any()) } returns
                ApiResult.Failure(ApiError.Unknown("no"))
        val starRepo = mockk<StarRepository>()
        coEvery { starRepo.starRepo(any()) } returns ApiResult.Success(RepoStarState(true, 910))
        coEvery { starRepo.unstarRepo(any()) } returns ApiResult.Success(RepoStarState(false, 41))
        coEvery { starRepo.getLists() } returns ApiResult.Success(emptyList())
        coEvery { starRepo.getListsContaining(any()) } returns ApiResult.Success(emptySet())

        val vm = RepoDetailViewModel(detailRepo, mockk(), starRepo, makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("c", "d")
        vm.toggleStar()
        vm.retry()
        vm.toggleStar()
        assertFalse(vm.state.value.isLoading)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `continue checks target and opens confirmation before submitting a transfer`() = runTest {
        val repository = mockk<RepoDetailRepository>(relaxed = true)
        val vm = transferViewModel(repository)
        coEvery { repository.getTransferTarget("target", "greetings") } returns ApiResult.Success(transferTarget())
        coEvery { repository.transferRepository("octo", "greetings", "target", "greetings") } returns ApiResult.Success(Unit)

        vm.checkTransferTarget()
        advanceUntilIdle()

        assertTrue(vm.state.value.showTransferConfirmation)
        coVerify(exactly = 0) { repository.transferRepository(any(), any(), any(), any()) }
        vm.confirmManagement()
        advanceUntilIdle()
        assertTrue(vm.state.value.transferPending)
        assertEquals("octo", vm.state.value.detail?.ownerLogin)
        coVerify(exactly = 1) { repository.transferRepository("octo", "greetings", "target", "greetings") }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `transfer conflict or organization restriction stays on selection step`() = runTest {
        val repository = mockk<RepoDetailRepository>(relaxed = true)
        val vm = transferViewModel(repository)
        val target = transferTarget()
        listOf(target.copy(hasNameConflict = true), target.copy(account = target.account.copy(canCreateRepository = false))).forEach { blocked ->
            coEvery { repository.getTransferTarget("target", "greetings") } returns ApiResult.Success(blocked)
            vm.checkTransferTarget()
            advanceUntilIdle()
            assertEquals(blocked, vm.state.value.checkedTransferTarget)
            assertFalse(vm.state.value.showTransferConfirmation)
            vm.confirmManagement()
        }
        coVerify(exactly = 0) { repository.transferRepository(any(), any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `target and name edits invalidate transfer checks including in flight results`() = runTest {
        val repository = mockk<RepoDetailRepository>(relaxed = true)
        val vm = transferViewModel(repository)
        val pending = CompletableDeferred<ApiResult<RepositoryTransferTarget>>()
        coEvery { repository.getTransferTarget("target", "greetings") } coAnswers { pending.await() }
        vm.checkTransferTarget()
        vm.checkTransferTarget()
        assertTrue(vm.state.value.isCheckingTarget)

        vm.editName("renamed")
        pending.complete(ApiResult.Success(transferTarget()))
        advanceUntilIdle()
        assertNull(vm.state.value.checkedTransferTarget)
        assertFalse(vm.state.value.showTransferConfirmation)
        coVerify(exactly = 1) { repository.getTransferTarget("target", "greetings") }

        coEvery { repository.getTransferTarget("target", "renamed") } returns ApiResult.Success(transferTarget())
        vm.checkTransferTarget()
        advanceUntilIdle()
        assertTrue(vm.state.value.showTransferConfirmation)
        vm.editTransferLogin("other")
        assertNull(vm.state.value.checkedTransferTarget)
        assertFalse(vm.state.value.showTransferConfirmation)
        vm.confirmManagement()
        coVerify(exactly = 0) { repository.transferRepository(any(), any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    private fun transferTarget() = RepositoryTransferTarget(
        RepositoryCreateOwner("O1", "target", "Target", null, RepositoryCreateOwnerType.ORGANIZATION, true),
        hasNameConflict = false,
    )

    private fun transferViewModel(repository: RepoDetailRepository): RepoDetailViewModel {
        coEvery { repository.getRepoDetail("octo", "greetings") } returns ApiResult.Success(
            fakeDetail(capabilities = RepoPermission.ADMIN.toCapabilities()),
        )
        coEvery { repository.getReadme(any(), any(), any()) } returns ApiResult.Success(null)
        val owners = mockk<RepoRepository>(relaxed = true)
        coEvery { owners.getRepositoryCreateOwners(null) } returns ApiResult.Success(
            RepositoryCreateOwnerPage(
                RepositoryCreateOwner("U1", "octo", null, null, RepositoryCreateOwnerType.USER, true),
                emptyList(), false, null,
            ),
        )
        return RepoDetailViewModel(
            repository, owners, mockk(relaxed = true), makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true),
            savedStateHandle = SavedStateHandle(),
        ).apply {
            init("octo", "greetings")
            openManagement(RepoManagementAction.TRANSFER)
            selectTransferTarget(null)
            editTransferLogin("target")
        }
    }

    @Test
    fun `pending transfer survives detail view model recreation and pauses writes`() = runTest(accounts.context) {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("octo", "greetings") } returns ApiResult.Success(fakeDetail())
        coEvery { detailRepo.getReadme(any(), any(), any()) } returns ApiResult.Failure(ApiError.Unknown("no"))
        val starRepo = mockk<StarRepository>()
        val store = RepoTransferPendingStore().apply {
            mark(PendingRepositoryTransfer("R_123", "octo", "greetings", "new-owner", "greetings"))
        }

        val first = RepoDetailViewModel(detailRepo, mockk(), starRepo, makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), store, accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        first.init("octo", "greetings")
        assertTrue(first.state.value.transferPending)
        first.viewModelScope.cancel()

        val reopened = RepoDetailViewModel(detailRepo, mockk(), starRepo, makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), store, accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        reopened.init("octo", "greetings")
        assertTrue(reopened.state.value.transferPending)
        reopened.toggleStar()
        coVerify(exactly = 0) { starRepo.starRepo(any()) }
        reopened.viewModelScope.cancel()
    }

    @Test fun transferAddressChangeReplacesInFlightRefreshWithoutRestoringOldDetails() = runTest(accounts.context) {
        val details = mockk<RepoDetailRepository>(relaxUnitFun = true)
        val initial = fakeDetail()
        val updated = initial.copy(ownerLogin = "new-owner")
        coEvery { details.getRepoDetail("octo", "greetings") } returns ApiResult.Success(initial)
        coEvery { details.getReadme(any(), any(), any()) } returns ApiResult.Success(null)
        coEvery { details.getManagementIdentity(initial.id) } returns ApiResult.Success(CreatedRepository("new-owner", "greetings"))
        val store = RepoTransferPendingStore().apply {
            mark(PendingRepositoryTransfer(initial.id, "octo", "greetings", "new-owner", "greetings"))
        }
        val vm = RepoDetailViewModel(details, mockk(relaxed = true), mockk(relaxed = true), makeFakeRenderer(),
            RepoUpdateEventBus(), ErrorEventBus(), mockk(), store, accounts.session,
            libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("octo", "greetings")
        advanceUntilIdle()
        val oldAddress = CompletableDeferred<ApiResult<RepoDetail>>()
        val newAddress = CompletableDeferred<ApiResult<RepoDetail>>()
        coEvery { details.getRepoDetail("octo", "greetings") } coAnswers { withContext(NonCancellable) { oldAddress.await() } }
        coEvery { details.getRepoDetail("new-owner", "greetings") } coAnswers { newAddress.await() }
        vm.refresh()
        vm.checkTransferStatus()
        advanceUntilIdle()
        coVerify(exactly = 1) { details.getRepoDetail("new-owner", "greetings") }
        oldAddress.complete(ApiResult.Success(initial.copy(description = "stale")))
        advanceUntilIdle()
        assertTrue(vm.state.value.isLoading)
        assertFalse(vm.state.value.isRefreshing)
        assertEquals(initial, vm.state.value.detail)
        newAddress.complete(ApiResult.Success(updated))
        advanceUntilIdle()
        assertEquals(updated, vm.state.value.detail)
        assertFalse(vm.state.value.isLoading)
        assertFalse(vm.state.value.transferPending)
        coVerify(exactly = 1) { details.getReadme("new-owner", "greetings", "main") }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `partial topics update reloads server state after saving information`() = runTest {
        val detailRepo = mockk<RepoDetailRepository>(relaxed = true)
        val initial = fakeDetail(
            description = "old",
            topics = listOf("old-topic"),
            capabilities = RepoPermission.ADMIN.toCapabilities(),
        )
        val reloaded = initial.copy(description = "new", topics = listOf("android"))
        coEvery { detailRepo.getRepoDetail("octo", "greetings") } returnsMany listOf(
            ApiResult.Success(initial),
            ApiResult.Success(reloaded),
        )
        coEvery { detailRepo.getReadme(any(), any(), any()) } returns ApiResult.Failure(ApiError.Unknown("no"))
        coEvery { detailRepo.getAllTopics("octo", "greetings") } returns ApiResult.Success(initial.topics)
        coEvery { detailRepo.updateSettings("R_123", description = "new", homepageUrl = "") } returns
            ApiResult.Success(CreatedRepository("octo", "greetings"))
        coEvery { detailRepo.updateTopics("R_123", listOf("android", "bad-topic")) } returns
            ApiResult.Success(listOf("bad-topic"))
        val viewModel = RepoDetailViewModel(
            detailRepo,
            mockk(relaxed = true),
            mockk(relaxed = true),
            makeFakeRenderer(),
            RepoUpdateEventBus(),
            ErrorEventBus(),
            mockk(),
            RepoTransferPendingStore(),
            accounts.session,
            library = libraryRepositoryStub(),
            documentRepository = mockk(relaxUnitFun = true),
            savedStateHandle = SavedStateHandle(),
        )
        viewModel.init("octo", "greetings")
        advanceUntilIdle()

        viewModel.openManagement(RepoManagementAction.INFORMATION)
        advanceUntilIdle()
        viewModel.editDescription("new")
        viewModel.editTopics("android bad-topic")
        viewModel.confirmManagement()
        advanceUntilIdle()

        assertEquals("new", viewModel.state.value.detail?.description)
        assertEquals(listOf("android"), viewModel.state.value.detail?.topics)
        assertNull(viewModel.state.value.managementAction)
        coVerify(exactly = 2) { detailRepo.getRepoDetail("octo", "greetings") }
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `star list membership loads with detail and is reused by the selector`() = runTest {
        val detailRepo = mockk<RepoDetailRepository>()
        coEvery { detailRepo.getRepoDetail("octo", "greetings") } returns ApiResult.Success(
            fakeDetail(viewerHasStarred = true),
        )
        coEvery { detailRepo.getReadme(any(), any(), any()) } returns ApiResult.Failure(ApiError.Unknown("no"))
        val starRepo = mockk<StarRepository>()
        val list = UserListSummary("L1", "Android", "android", null, false, 1)
        coEvery { starRepo.getLists() } returns ApiResult.Success(listOf(list))
        coEvery { starRepo.getListsContaining("R_123") } returns ApiResult.Success(setOf("L1"))
        val viewModel = RepoDetailViewModel(
            detailRepo, mockk(), starRepo, makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true),
            savedStateHandle = SavedStateHandle(),
        )
        viewModel.init("octo", "greetings")
        advanceUntilIdle()

        coVerify(exactly = 1) { starRepo.getLists() }
        coVerify(exactly = 1) { starRepo.getListsContaining("R_123") }
        assertEquals(setOf("L1"), viewModel.state.value.starListMembership)
        assertTrue(viewModel.state.value.starListsLoaded)
        assertFalse(viewModel.state.value.showStarListSelector)
        viewModel.openStarListSelector()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.showStarListSelector)
        assertEquals(setOf("L1"), viewModel.state.value.starListSelection)
        viewModel.dismissStarListSelector()
        viewModel.openStarListSelector()
        coVerify(exactly = 1) { starRepo.getLists() }
        coVerify(exactly = 1) { starRepo.getListsContaining("R_123") }
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `unstarred detail does not read lists or open the selector`() = runTest {
        val stars = mockk<StarRepository>()
        val vm = listViewModel(stars, detail = fakeDetail())
        vm.openStarListSelector()

        assertFalse(vm.state.value.showStarListSelector)
        assertFalse(vm.state.value.starListsLoaded)
        coVerify(exactly = 0) { stars.getLists() }
        coVerify(exactly = 0) { stars.getListsContaining(any()) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `successful empty lists and membership are reused and can be saved`() = runTest {
        val stars = listRepository()
        coEvery { stars.getLists() } returns ApiResult.Success(emptyList())
        coEvery { stars.getListsContaining("R_123") } returns ApiResult.Success(emptySet())
        coEvery { stars.updateListsForItem("R_123", emptySet()) } returns ApiResult.Success(Unit)
        val vm = listViewModel(stars)

        assertTrue(vm.state.value.starListsLoaded)
        assertTrue(vm.state.value.starListMembership.isEmpty())
        vm.openStarListSelector()
        vm.saveStarLists()

        assertFalse(vm.state.value.showStarListSelector)
        coVerify(exactly = 2) { stars.getLists() }
        coVerify(exactly = 1) { stars.getListsContaining("R_123") }
        coVerify(exactly = 1) { stars.updateListsForItem("R_123", emptySet()) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `selector reuses an in flight read and closing it still completes the summary`() = runTest {
        val stars = listRepository()
        val pending = CompletableDeferred<ApiResult<List<UserListSummary>>>()
        coEvery { stars.getLists() } coAnswers { pending.await() }
        val vm = listViewModel(stars)

        assertTrue(vm.state.value.isLoadingStarLists)
        assertTrue(vm.state.value.actionsEnabled)
        vm.openStarListSelector()
        vm.openStarListSelector()
        vm.toggleStarList("L2")
        vm.openCreateListDialog()
        vm.saveStarLists()
        assertTrue(vm.state.value.showStarListSelector)
        assertFalse(vm.state.value.showCreateListDialog)
        assertTrue(vm.state.value.starListSelection.isEmpty())
        vm.dismissStarListSelector()
        assertTrue(vm.state.value.isLoadingStarLists)

        pending.complete(ApiResult.Success(listFixtures))
        advanceUntilIdle()

        assertFalse(vm.state.value.showStarListSelector)
        assertFalse(vm.state.value.isLoadingStarLists)
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        vm.openStarListSelector()
        assertEquals(setOf("L1"), vm.state.value.starListSelection)
        coVerify(exactly = 1) { stars.getLists() }
        coVerify(exactly = 1) { stars.getListsContaining("R_123") }
        coVerify(exactly = 0) { stars.updateListsForItem(any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `either read failure retains the saved summary and reopening retries before replacement`() = runTest {
        for (failMetadata in listOf(true, false)) {
            val stars = listRepository()
            val errors = ErrorEventBus()
            val vm = listViewModel(stars, errors = errors)
            if (failMetadata) {
                coEvery { stars.getLists() } returns ApiResult.Failure(ApiError.NetworkError) andThen ApiResult.Success(listFixtures)
            } else {
                coEvery { stars.getListsContaining("R_123") } returns ApiResult.Failure(ApiError.Forbidden) andThen ApiResult.Success(setOf("L1"))
            }
            errors.eventsFor(accounts.session.epoch).test {
                vm.retry()
                assertEquals(BannerEvent.Error(if (failMetadata) ApiError.NetworkError else ApiError.Forbidden), awaitItem())
            }

            assertFalse(vm.state.value.starListsLoaded)
            assertFalse(vm.state.value.isLoadingStarLists)
            assertFalse(vm.state.value.loadFailed)
            assertEquals(setOf("L1"), vm.state.value.starListMembership)
            vm.saveStarLists()
            coVerify(exactly = 0) { stars.updateListsForItem(any(), any()) }
            vm.openStarListSelector()
            assertTrue(vm.state.value.starListsLoaded)
            assertEquals(setOf("L1"), vm.state.value.starListSelection)
            coVerify(exactly = 3) { stars.getLists() }
            coVerify(exactly = if (failMetadata) 2 else 3) { stars.getListsContaining("R_123") }
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `membership failure while selector is open closes it without an incomplete write`() = runTest {
        val stars = listRepository()
        val pending = CompletableDeferred<ApiResult<Set<String>>>()
        coEvery { stars.getListsContaining("R_123") } coAnswers { pending.await() }
        val vm = listViewModel(stars)
        vm.openStarListSelector()
        vm.saveStarLists()
        pending.complete(ApiResult.Failure(ApiError.NetworkError))
        advanceUntilIdle()

        assertFalse(vm.state.value.showStarListSelector)
        assertFalse(vm.state.value.starListsLoaded)
        assertFalse(vm.state.value.isLoadingStarLists)
        coVerify(exactly = 0) { stars.updateListsForItem(any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `cancelled selection never changes the saved summary and reopening discards the draft`() = runTest {
        val stars = listRepository()
        val vm = listViewModel(stars)
        vm.openStarListSelector()
        vm.toggleStarList("L2")

        assertEquals(setOf("L1", "L2"), vm.state.value.starListSelection)
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        vm.dismissStarListSelector()
        vm.toggleStarList("L2")
        vm.openStarListSelector()

        assertEquals(setOf("L1"), vm.state.value.starListSelection)
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        coVerify(exactly = 0) { stars.updateListsForItem(any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `failed list save retains the draft and only successful retry updates membership`() = runTest {
        val stars = listRepository()
        coEvery { stars.updateListsForItem("R_123", setOf("L1", "L2")) } returns
            ApiResult.Failure(ApiError.NetworkError) andThen ApiResult.Success(Unit)
        val vm = listViewModel(stars)
        vm.openStarListSelector()
        vm.toggleStarList("L2")
        vm.saveStarLists()

        assertTrue(vm.state.value.showStarListSelector)
        assertFalse(vm.state.value.isSavingStarLists)
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        assertEquals(setOf("L1", "L2"), vm.state.value.starListSelection)
        vm.saveStarLists()

        assertFalse(vm.state.value.showStarListSelector)
        assertEquals(setOf("L1", "L2"), vm.state.value.starListMembership)
        coVerify(exactly = 2) { stars.updateListsForItem("R_123", setOf("L1", "L2")) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `detail refresh cannot overwrite editing or saving and reload after save reads fresh membership`() = runTest {
        val stars = listRepository()
        val details = mockk<RepoDetailRepository>()
        val pending = CompletableDeferred<ApiResult<Unit>>()
        coEvery { stars.updateListsForItem("R_123", setOf("L1", "L2")) } coAnswers { pending.await() }
        val vm = listViewModel(stars, details)
        vm.openStarListSelector()
        vm.toggleStarList("L2")
        vm.retry()
        vm.saveStarLists()
        vm.retry()
        vm.saveStarLists()
        vm.toggleStarList("L2")
        vm.dismissStarListSelector()

        assertTrue(vm.state.value.isSavingStarLists)
        assertTrue(vm.state.value.showStarListSelector)
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        coVerify(exactly = 1) { details.getRepoDetail("octo", "greetings") }
        coVerify(exactly = 1) { stars.getListsContaining("R_123") }
        pending.complete(ApiResult.Success(Unit))
        advanceUntilIdle()
        assertEquals(setOf("L1", "L2"), vm.state.value.starListMembership)

        coEvery { stars.getListsContaining("R_123") } returns ApiResult.Success(setOf("L2"))
        vm.retry()
        assertEquals(setOf("L2"), vm.state.value.starListMembership)
        coVerify(exactly = 2) { details.getRepoDetail("octo", "greetings") }
        coVerify(exactly = 2) { stars.getListsContaining("R_123") }
        coVerify(exactly = 1) { stars.updateListsForItem("R_123", setOf("L1", "L2")) }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `unstar cancels old membership and its late result cannot overwrite a newer save`() = runTest {
        val stars = listRepository()
        val pending = CompletableDeferred<ApiResult<Set<String>>>()
        coEvery { stars.getListsContaining("R_123") } coAnswers { withContext(NonCancellable) { pending.await() } }
        coEvery { stars.unstarRepo("R_123") } returns ApiResult.Success(RepoStarState(false, 41))
        coEvery { stars.starRepo("R_123") } returns ApiResult.Success(RepoStarState(true, 42))
        coEvery { stars.updateListsForItem("R_123", setOf("L1", "L2")) } returns ApiResult.Success(Unit)
        val vm = listViewModel(stars)

        vm.toggleStar()
        assertFalse(vm.state.value.detail!!.viewerHasStarred)
        assertFalse(vm.state.value.isLoadingStarLists)
        assertTrue(vm.state.value.starListMembership.isEmpty())
        coEvery { stars.getListsContaining("R_123") } returns ApiResult.Success(setOf("L2"))
        vm.toggleStar()
        vm.openStarListSelector()
        vm.toggleStarList("L1")
        vm.saveStarLists()
        pending.complete(ApiResult.Success(setOf("L1")))
        advanceUntilIdle()

        assertTrue(vm.state.value.detail!!.viewerHasStarred)
        assertTrue(vm.state.value.starListsLoaded)
        assertEquals(setOf("L1", "L2"), vm.state.value.starListMembership)
        coVerify(exactly = 2) { stars.getListsContaining("R_123") }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `failed unstar resumes membership loading after cancelling the old read`() = runTest {
        val stars = listRepository()
        val pending = CompletableDeferred<ApiResult<Set<String>>>()
        coEvery { stars.getListsContaining("R_123") } coAnswers { pending.await() }
        coEvery { stars.unstarRepo("R_123") } returns ApiResult.Failure(ApiError.Forbidden)
        val vm = listViewModel(stars)
        coEvery { stars.getListsContaining("R_123") } returns ApiResult.Success(setOf("L1"))

        vm.toggleStar()
        pending.complete(ApiResult.Success(emptySet()))
        advanceUntilIdle()

        assertTrue(vm.state.value.detail!!.viewerHasStarred)
        assertTrue(vm.state.value.starListsLoaded)
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        coVerify(exactly = 2) { stars.getListsContaining("R_123") }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `background membership read does not block fork or management submission`() = runTest {
        val stars = listRepository()
        val pending = CompletableDeferred<ApiResult<Set<String>>>()
        coEvery { stars.getListsContaining("R_123") } coAnswers { pending.await() }
        justRun { stars.invalidateAllCaches() }
        val details = mockk<RepoDetailRepository>(relaxed = true)
        val detail = fakeDetail(viewerHasStarred = true, capabilities = RepoPermission.ADMIN.toCapabilities())
        val vm = listViewModel(stars, details, detail)
        coEvery { details.setArchived("R_123", true) } returns ApiResult.Success(Unit)
        coEvery { details.getRepoDetail("octo", "greetings") } returns ApiResult.Success(detail.copy(isArchived = true))

        vm.createFork()
        vm.openManagement(RepoManagementAction.ARCHIVE)
        vm.confirmManagement()

        assertTrue(vm.state.value.isLoadingStarLists)
        assertTrue(vm.state.value.detail!!.isArchived)
        assertTrue(vm.state.value.fork.visible)
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        coVerify(exactly = 1) { details.setArchived("R_123", true) }
        pending.complete(ApiResult.Success(setOf("L1")))
        advanceUntilIdle()
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `in flight star request blocks all action entries`() = runTest {
        val stars = listRepository()
        val details = mockk<RepoDetailRepository>()
        val pending = CompletableDeferred<ApiResult<RepoStarState>>()
        coEvery { stars.unstarRepo("R_123") } coAnswers { pending.await() }
        val vm = listViewModel(stars, details, fakeDetail(viewerHasStarred = true, capabilities = RepoPermission.ADMIN.toCapabilities()))

        vm.toggleStar()
        assertTrue(vm.state.value.isStarring)
        assertFalse(vm.state.value.actionsEnabled)
        vm.toggleStar()
        vm.toggleStar()
        vm.createFork()
        vm.openStarListSelector()
        vm.openManagement(RepoManagementAction.ARCHIVE)

        assertFalse(vm.state.value.showStarListSelector)
        assertNull(vm.state.value.managementAction)
        coVerify(exactly = 1) { stars.unstarRepo("R_123") }
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        pending.complete(ApiResult.Success(RepoStarState(false, 0)))
        advanceUntilIdle()
        assertTrue(vm.state.value.actionsEnabled)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `new list remains draft membership until the selection is saved`() = runTest {
        val stars = listRepository()
        val created = UserListSummary("L3", "New", "new", null, false, 0)
        coEvery { stars.createList("New", null, false) } returns ApiResult.Success(created)
        val vm = listViewModel(stars)
        vm.openStarListSelector()
        vm.openCreateListDialog()
        vm.createList("New", null, false)

        assertEquals(listFixtures + created, vm.state.value.starLists)
        assertEquals(setOf("L1", "L3"), vm.state.value.starListSelection)
        assertEquals(setOf("L1"), vm.state.value.starListMembership)
        vm.dismissStarListSelector()
        vm.openStarListSelector()
        assertEquals(setOf("L1"), vm.state.value.starListSelection)
        coVerify(exactly = 0) { stars.updateListsForItem(any(), any()) }
        vm.viewModelScope.cancel()
    }

    private val personal = RepositoryCreateOwner("VIEWER", "viewer", null, null, RepositoryCreateOwnerType.USER, true)
    private val organization = RepositoryCreateOwner("ORG", "organization", null, null, RepositoryCreateOwnerType.ORGANIZATION, true)
    private val acceptedFork = RepositoryFork("FORK", "VIEWER", "viewer", "renamed")

    private fun forkViewModel(
        details: RepoDetailRepository,
        source: RepoDetail = fakeDetail().copy(viewerId = "VIEWER", viewerLogin = "viewer", ownerId = "UPSTREAM", description = "upstream"),
        saved: SavedStateHandle = SavedStateHandle(),
        organizationTarget: RepositoryCreateOwner = organization,
    ): RepoDetailViewModel {
        val owners = mockk<RepoRepository>()
        coEvery { owners.getRepositoryCreateOwners(null) } returns ApiResult.Success(RepositoryCreateOwnerPage(personal, listOf(organizationTarget), false, null))
        coEvery { details.getRepoDetail(any(), any()) } returns ApiResult.Success(source)
        coEvery { details.getReadme(any(), any(), any()) } returns ApiResult.Success(null)
        return RepoDetailViewModel(details, owners, mockk(), makeFakeRenderer(), RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true), saved).apply { init("octo", "greetings") }
    }

    @Test fun forkEntryOnlyOpensDialogAndPreservesPerTargetDrafts() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        val vm = forkViewModel(details)
        vm.createFork()
        vm.editForkName("personal-name")
        vm.selectForkTarget("ORG")
        assertEquals("greetings", vm.state.value.fork.draft?.name)
        vm.editForkName("org-name")
        vm.selectForkTarget("VIEWER")
        assertEquals("personal-name", vm.state.value.fork.draft?.name)
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun existingRenamedPersonalForkChangesEntryAndDoesNotSubmit() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(acceptedFork, false))
        val vm = forkViewModel(details)
        vm.createFork()
        assertEquals("viewer/renamed", vm.state.value.fork.personalFork?.fullName)
        assertEquals(ForkPhase.EXISTING, vm.state.value.fork.draft?.phase)
        vm.submitFork()
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun viewerOwnedForkIsRecognizedWithoutLookingForAnotherPersonalFork() = runTest {
        val details = mockk<RepoDetailRepository>()
        val source = fakeDetail(ownerIsViewer = true).copy(
            isFork = true, ownerId = "VIEWER", ownerLogin = "viewer",
            viewerId = "VIEWER", viewerLogin = "viewer", name = "renamed",
            description = "my fork", forkedFromOwner = "upstream", forkedFromName = "original",
            capabilities = RepoPermission.ADMIN.toCapabilities(),
        )
        val vm = forkViewModel(details, source)
        assertEquals(
            RepositoryFork(source.id, "VIEWER", "viewer", "renamed"),
            vm.state.value.fork.personalFork,
        )
        coVerify(exactly = 0) { details.checkForkTarget(any(), any(), any()) }
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun someoneElsesForkDoesNotImplyPersonalFork() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        val source = fakeDetail().copy(
            isFork = true, ownerId = "OTHER", viewerId = "VIEWER", viewerLogin = "viewer",
            forkedFromOwner = "upstream", forkedFromName = "original",
        )
        val vm = forkViewModel(details, source)
        assertNull(vm.state.value.fork.personalFork)
        coVerify(exactly = 1) { details.checkForkTarget(source, personal, source.name) }
        vm.viewModelScope.cancel()
    }

    @Test fun sourceOwnedByViewerStillOffersOrganization() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        val vm = forkViewModel(details, fakeDetail(ownerIsViewer = true).copy(ownerId = "VIEWER", viewerId = "VIEWER", viewerLogin = "viewer"))
        assertNull(vm.state.value.fork.personalFork)
        vm.createFork()
        assertEquals(listOf(organization), vm.state.value.fork.targets)
        assertEquals("ORG", vm.state.value.fork.selectedId)
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun acceptedForkStaysPendingWithoutLocalCountIncrementAndCannotPostTwice() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        coEvery { details.createFork(any(), personal, any()) } returns ApiResult.Success(acceptedFork)
        coEvery { details.confirmFork(any(), personal, acceptedFork) } returns ApiResult.Success(null)
        val vm = forkViewModel(details)
        vm.createFork()
        vm.submitFork()
        vm.submitFork()
        advanceUntilIdle()
        assertEquals(ForkPhase.PENDING, vm.state.value.fork.draft?.phase)
        assertEquals(1, vm.state.value.detail?.forkCount)
        vm.dismissFork()
        vm.createFork()
        vm.submitFork()
        vm.retryForkCheck()
        advanceUntilIdle()
        coVerify(exactly = 1) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun confirmedForkCompletesWithoutUpdatingSettings() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        coEvery { details.createFork(any(), any(), any()) } returns ApiResult.Success(acceptedFork)
        coEvery { details.confirmFork(any(), any(), any()) } returns ApiResult.Success(acceptedFork)
        val vm = forkViewModel(details)
        vm.createFork()
        vm.submitFork()
        advanceUntilIdle()
        assertEquals(ForkPhase.COMPLETE, vm.state.value.fork.draft?.phase)
        coVerify(exactly = 0) { details.updateSettings(any(), any(), any(), any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun networkTimeoutChecksTargetWithoutRepeatingPost() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        coEvery { details.createFork(any(), any(), any()) } returns ApiResult.Failure(ApiError.NetworkError)
        val vm = forkViewModel(details)
        vm.createFork()
        vm.submitFork()
        assertEquals(ForkPhase.UNCERTAIN, vm.state.value.fork.draft?.phase)
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(acceptedFork, false))
        coEvery { details.confirmFork(any(), any(), any()) } returns ApiResult.Success(acceptedFork)
        vm.retryForkCheck()
        assertEquals(ForkPhase.COMPLETE, vm.state.value.fork.draft?.phase)
        coVerify(exactly = 1) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun pendingTargetSurvivesViewModelRecreation() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        coEvery { details.createFork(any(), any(), any()) } returns ApiResult.Success(acceptedFork)
        coEvery { details.confirmFork(any(), any(), any()) } returns ApiResult.Success(null)
        val saved = SavedStateHandle()
        val vm = forkViewModel(details, saved = saved)
        vm.createFork(); vm.submitFork(); advanceUntilIdle()
        vm.viewModelScope.cancel()
        val recreated = forkViewModel(details, saved = saved)
        recreated.createFork()
        assertEquals(ForkPhase.PENDING, recreated.state.value.fork.draft?.phase)
        assertEquals("FORK", recreated.state.value.fork.draft?.repository?.id)
        recreated.submitFork()
        coVerify(exactly = 1) { details.createFork(any(), any(), any()) }
        recreated.viewModelScope.cancel()
    }

    @Test fun staleNameCheckDoesNotOverwriteNewDraft() = runTest {
        val details = mockk<RepoDetailRepository>()
        val slow = CompletableDeferred<ApiResult<RepositoryForkCheck>>()
        coEvery { details.checkForkTarget(any(), any(), any()) } coAnswers { withContext(NonCancellable) { slow.await() } }
        val vm = forkViewModel(details)
        vm.createFork()
        coEvery { details.checkForkTarget(any(), any(), "new-name") } returns ApiResult.Success(RepositoryForkCheck(null, false))
        vm.editForkName("new-name")
        slow.complete(ApiResult.Success(RepositoryForkCheck(acceptedFork, false)))
        advanceUntilIdle()
        assertEquals("new-name", vm.state.value.fork.draft?.name)
        assertEquals(ForkPhase.READY, vm.state.value.fork.draft?.phase)
        assertNull(vm.state.value.fork.draft?.repository)
        vm.viewModelScope.cancel()
    }

    @Test fun organizationExistingForkDoesNotMarkPersonalEntry() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        coEvery { details.checkForkTarget(any(), organization, any()) } returns ApiResult.Success(RepositoryForkCheck(acceptedFork.copy(ownerId = "ORG", owner = "organization"), false))
        val vm = forkViewModel(details)
        vm.createFork(); vm.selectForkTarget("ORG")
        assertEquals(ForkPhase.EXISTING, vm.state.value.fork.draft?.phase)
        assertNull(vm.state.value.fork.personalFork)
        vm.viewModelScope.cancel()
    }

    @Test fun organizationWithoutCreatePermissionCanSelectAndOpenExistingFork() = runTest {
        val target = organization.copy(canCreateRepository = false)
        val existing = acceptedFork.copy(ownerId = target.id, owner = target.login)
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        coEvery { details.checkForkTarget(any(), target, any()) } returns ApiResult.Success(RepositoryForkCheck(existing, false))
        val vm = forkViewModel(details, organizationTarget = target)

        vm.createFork()
        vm.selectForkTarget(target.id)
        vm.submitFork()

        assertEquals(target, vm.state.value.fork.target)
        assertEquals(ForkPhase.EXISTING, vm.state.value.fork.draft?.phase)
        assertEquals(existing, vm.state.value.fork.draft?.repository)
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun unknownAndConflictingTargetsCannotSubmit() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Failure(ApiError.Forbidden)
        val vm = forkViewModel(details)
        vm.createFork()
        assertEquals(ForkPhase.CHECK_FAILED, vm.state.value.fork.draft?.phase)
        vm.submitFork()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, true))
        vm.retryForkCheck()
        assertEquals(ForkPhase.CONFLICT, vm.state.value.fork.draft?.phase)
        vm.submitFork()
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    @Test fun returningToDetailRechecksDeletedPersonalFork() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(acceptedFork, false))
        val vm = forkViewModel(details)
        vm.onResume()
        assertEquals(acceptedFork, vm.state.value.fork.personalFork)
        coEvery { details.checkForkTarget(any(), any(), any()) } returns ApiResult.Success(RepositoryForkCheck(null, false))
        vm.onResume()
        assertNull(vm.state.value.fork.personalFork)
        assertEquals(ForkPhase.READY, vm.state.value.fork.drafts["VIEWER"]?.phase)
        vm.viewModelScope.cancel()
    }

    @Test fun accountChangeRejectsLateForkCheck() = runTest {
        val details = mockk<RepoDetailRepository>()
        val delayed = CompletableDeferred<ApiResult<RepositoryForkCheck>>()
        coEvery { details.checkForkTarget(any(), any(), any()) } coAnswers { withContext(NonCancellable) { delayed.await() } }
        val vm = forkViewModel(details)
        vm.createFork()
        accounts.session.replace(emptyList(), null)
        delayed.complete(ApiResult.Success(RepositoryForkCheck(acceptedFork, false)))
        advanceUntilIdle()
        assertNull(vm.state.value.fork.personalFork)
        coVerify(exactly = 0) { details.createFork(any(), any(), any()) }
        vm.viewModelScope.cancel()
    }

    private val listFixtures = listOf(
        UserListSummary("L1", "Android", "android", null, false, 1),
        UserListSummary("L2", "Tools", "tools", null, false, 2),
    )

    private fun listRepository() = mockk<StarRepository>().also { stars ->
        coEvery { stars.getLists() } returns ApiResult.Success(listFixtures)
        coEvery { stars.getListsContaining("R_123") } returns ApiResult.Success(setOf("L1"))
    }

    private fun listViewModel(
        stars: StarRepository,
        details: RepoDetailRepository = mockk(),
        detail: RepoDetail = fakeDetail(viewerHasStarred = true),
        errors: ErrorEventBus = ErrorEventBus(),
        events: RepoUpdateEventBus = RepoUpdateEventBus(),
    ): RepoDetailViewModel {
        coEvery { details.getRepoDetail("octo", "greetings") } returns ApiResult.Success(detail)
        coEvery { details.getReadme(any(), any(), any()) } returns ApiResult.Success(null)
        return RepoDetailViewModel(
            details, mockk(relaxed = true), stars, makeFakeRenderer(), events, errors, mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), mockk(relaxUnitFun = true),
            savedStateHandle = SavedStateHandle(),
        ).apply { init("octo", "greetings") }
    }

    @Test fun updatingAnImageInvalidatesReadmeResourcesAndReloadsIdenticalMarkdown() = runTest {
        val detailRepo = mockk<RepoDetailRepository>()
        val images = mockk<com.gitmob.app.data.repository.RepoDocumentRepository>(relaxUnitFun = true)
        val updates = RepoUpdateEventBus()
        coEvery { detailRepo.getRepoDetail("octo", "greetings") } returns ApiResult.Success(fakeDetail())
        val readme = RepoReadme(fakeMd, com.gitmob.app.data.model.RepoDocumentContext("octo", "greetings", "main", "docs/README.md"), false)
        coEvery { detailRepo.getReadme("octo", "greetings", "main") } returns ApiResult.Success(readme)
        val renderer = mockk<MarkdownRenderer>()
        every { renderer.renderToHtml(fakeMd) } returns fakeHtml
        val vm = RepoDetailViewModel(detailRepo, mockk(), mockk(), renderer, updates, ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session, libraryRepositoryStub(), images, savedStateHandle = SavedStateHandle())
        vm.init("octo", "greetings")
        val initial = withTimeout(5_000) { vm.state.first { it.readmeHtml == fakeHtml } }
        advanceUntilIdle()
        io.mockk.verify(exactly = 0) { images.invalidate(any(), any()) }
        val pending = CompletableDeferred<ApiResult<RepoReadme?>>()
        coEvery { detailRepo.getReadme("octo", "greetings", "main") } coAnswers { pending.await() }
        kotlinx.coroutines.withContext(accounts.context) {
            updates.emit(RepoUpdateEvent.CodeChanged("octo", "greetings", "main", "commit", listOf("docs/image.png")))
        }
        vm.load()
        advanceUntilIdle()
        pending.complete(ApiResult.Success(readme))
        val refreshed = withTimeout(5_000) { vm.state.first { it.readmeHtml == fakeHtml && it.readmeRevision > initial.readmeRevision } }
        assertEquals(initial.readmeContext, refreshed.readmeContext)
        io.mockk.verify(exactly = 1) { images.invalidate(com.gitmob.app.data.model.RepoDocumentContext("octo", "greetings", "main", ""), null) }
        coVerify(exactly = 2) { detailRepo.getReadme("octo", "greetings", "main") }
        vm.viewModelScope.cancel()
    }

    @Test fun readmeRetryKeepsRepositoryDetailAndClearsOnlyItsOwnFailure() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.getRepoDetail("o", "r") } returns ApiResult.Success(fakeDetail())
        coEvery { details.getReadme("o", "r", "main") } returnsMany listOf(
            ApiResult.Failure(ApiError.NetworkError), ApiResult.Success(null),
        )
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), makeFakeRenderer(),
            RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session,
            libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("o", "r")
        assertEquals(ApiError.NetworkError, vm.state.value.readmeError)
        assertNotNull(vm.state.value.detail)
        assertFalse(vm.state.value.loadFailed)
        vm.retryReadme()
        assertNull(vm.state.value.readmeError)
        assertNull(vm.state.value.readmeContext)
        assertFalse(vm.state.value.readmeTruncated)
        assertFalse(vm.state.value.isLoadingReadme)
        coVerify(exactly = 1) { details.getRepoDetail("o", "r") }
        coVerify(exactly = 2) { details.getReadme("o", "r", "main") }
        vm.viewModelScope.cancel()
    }

    @Test fun oldBranchReadmeFailureCannotOverwriteNewBranch() = runTest(accounts.context) {
        val details = mockk<RepoDetailRepository>()
        val pending = CompletableDeferred<ApiResult<RepoReadme?>>()
        coEvery { details.getRepoDetail("o", "r") } returns ApiResult.Success(fakeDetail())
        coEvery { details.getReadme("o", "r", "main") } coAnswers {
            withContext(NonCancellable) { pending.await() }
        }
        coEvery { details.getReadme("o", "r", "dev") } returns ApiResult.Success(null)
        val updates = RepoUpdateEventBus()
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), makeFakeRenderer(),
            updates, ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session,
            libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("o", "r")
        assertTrue(vm.state.value.isLoadingReadme)
        updates.emit(RepoUpdateEvent.BranchSwitched("o", "r", "dev"))
        pending.complete(ApiResult.Failure(ApiError.NetworkError))
        advanceUntilIdle()
        assertEquals("dev", vm.state.value.currentRef)
        assertNull(vm.state.value.readmeError)
        assertNull(vm.state.value.readmeContext)
        assertFalse(vm.state.value.isLoadingReadme)
        vm.viewModelScope.cancel()
    }

    @Test fun unchangedReadmeKeepsRenderingOnResumeAndReloadsResourcesOnlyOnPullRefresh() = runTest {
        val details = mockk<RepoDetailRepository>()
        val resources = mockk<com.gitmob.app.data.repository.RepoDocumentRepository>(relaxUnitFun = true)
        val readme = RepoReadme(fakeMd, com.gitmob.app.data.model.RepoDocumentContext("o", "r", "main", "README.md"), false)
        coEvery { details.getRepoDetail("o", "r") } returns ApiResult.Success(fakeDetail())
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Success(readme)
        val renderer = mockk<MarkdownRenderer>()
        every { renderer.renderToHtml(fakeMd) } returns fakeHtml
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), renderer,
            RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session,
            libraryRepositoryStub(), resources, savedStateHandle = SavedStateHandle())
        vm.init("o", "r")
        val initial = withTimeout(5_000) { vm.state.first { it.readmeHtml == fakeHtml } }
        advanceUntilIdle()
        vm.onResume()
        val automatic = CompletableDeferred<ApiResult<RepoReadme?>>()
        coEvery { details.getReadme("o", "r", "main") } coAnswers { automatic.await() }
        vm.onResume()
        assertTrue(vm.state.value.isLoadingReadme)
        assertFalse(vm.state.value.isRefreshing)
        assertEquals(initial.readmeHtml, vm.state.value.readmeHtml)
        automatic.complete(ApiResult.Success(readme.copy()))
        advanceUntilIdle()
        assertEquals(initial.readmeRevision, vm.state.value.readmeRevision)
        io.mockk.verify(exactly = 0) { resources.invalidate(any(), any()) }

        val manual = CompletableDeferred<ApiResult<RepoReadme?>>()
        coEvery { details.getReadme("o", "r", "main") } coAnswers { manual.await() }
        vm.refresh()
        vm.refresh()
        vm.onResume()
        assertTrue(vm.state.value.isRefreshing)
        assertFalse(vm.state.value.isLoading)
        assertEquals(initial.readmeHtml, vm.state.value.readmeHtml)
        assertFalse(vm.state.value.actionsEnabled)
        coVerify(exactly = 3) { details.getRepoDetail("o", "r") }
        coVerify(exactly = 3) { details.getReadme("o", "r", "main") }
        manual.complete(ApiResult.Success(readme.copy()))
        advanceUntilIdle()
        assertFalse(vm.state.value.isRefreshing)
        assertEquals(initial.readmeRevision + 1, vm.state.value.readmeRevision)
        io.mockk.verify(exactly = 1) { renderer.renderToHtml(fakeMd) }
        io.mockk.verify(exactly = 1) { resources.invalidate(readme.context.copy(filePath = ""), null) }
        vm.viewModelScope.cancel()
    }

    @Test fun changedReadmeUpdatesRenderingAndMissingReadmeClearsIt() = runTest {
        val details = mockk<RepoDetailRepository>()
        val readme = RepoReadme(fakeMd, com.gitmob.app.data.model.RepoDocumentContext("o", "r", "main", "README.md"), false)
        coEvery { details.getRepoDetail("o", "r") } returns ApiResult.Success(fakeDetail())
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Success(readme)
        val renderer = mockk<MarkdownRenderer>()
        every { renderer.renderToHtml(fakeMd) } returns fakeHtml
        every { renderer.renderToHtml("# Updated") } returns "<h1>Updated</h1>"
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), renderer,
            RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session,
            libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("o", "r")
        withTimeout(5_000) { vm.state.first { it.readmeHtml == fakeHtml } }
        advanceUntilIdle()
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Success(readme.copy(markdown = "# Updated"))
        vm.load()
        withTimeout(5_000) { vm.state.first { it.readmeHtml == "<h1>Updated</h1>" } }
        advanceUntilIdle()
        io.mockk.verify(exactly = 2) { renderer.renderToHtml(any()) }
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Success(null)
        vm.load()
        advanceUntilIdle()
        assertNull(vm.state.value.readmeHtml)
        assertNull(vm.state.value.readmeContext)
        assertFalse(vm.state.value.isLoadingReadme)
        vm.viewModelScope.cancel()
    }

    @Test fun readmeRefreshFailureKeepsContentButAccessLossClearsIt() = runTest {
        val details = mockk<RepoDetailRepository>()
        val resources = mockk<com.gitmob.app.data.repository.RepoDocumentRepository>(relaxUnitFun = true)
        val readme = RepoReadme(fakeMd, com.gitmob.app.data.model.RepoDocumentContext("o", "r", "main", "README.md"), false)
        coEvery { details.getRepoDetail("o", "r") } returns ApiResult.Success(fakeDetail())
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Success(readme)
        val renderer = mockk<MarkdownRenderer>()
        every { renderer.renderToHtml(fakeMd) } returns fakeHtml
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), renderer,
            RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session,
            libraryRepositoryStub(), resources, savedStateHandle = SavedStateHandle())
        vm.init("o", "r")
        val initial = withTimeout(5_000) { vm.state.first { it.readmeHtml == fakeHtml } }
        advanceUntilIdle()
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Failure(ApiError.NetworkError)
        vm.refresh()
        advanceUntilIdle()
        assertEquals(fakeHtml, vm.state.value.readmeHtml)
        assertEquals(initial.readmeRevision, vm.state.value.readmeRevision)
        assertEquals(ApiError.NetworkError, vm.state.value.readmeError)
        assertFalse(vm.state.value.isRefreshing)
        io.mockk.verify(exactly = 0) { resources.invalidate(any(), any()) }
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Failure(ApiError.Forbidden)
        vm.refresh()
        advanceUntilIdle()
        assertNull(vm.state.value.readmeHtml)
        assertNull(vm.state.value.readmeContext)
        assertFalse(vm.state.value.isRefreshing)
        vm.viewModelScope.cancel()
    }

    @Test fun branchSwitchClearsPreviousDocumentAndCancelledRefreshCannotRestoreIt() = runTest(accounts.context) {
        val details = mockk<RepoDetailRepository>()
        val readme = RepoReadme(fakeMd, com.gitmob.app.data.model.RepoDocumentContext("o", "r", "main", "README.md"), false)
        coEvery { details.getRepoDetail("o", "r") } returns ApiResult.Success(fakeDetail())
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Success(readme)
        val renderer = mockk<MarkdownRenderer>()
        every { renderer.renderToHtml(fakeMd) } returns fakeHtml
        val updates = RepoUpdateEventBus()
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), renderer,
            updates, ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session,
            libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("o", "r")
        withTimeout(5_000) { vm.state.first { it.readmeHtml == fakeHtml } }
        advanceUntilIdle()
        val oldBranch = CompletableDeferred<ApiResult<RepoReadme?>>()
        val newBranch = CompletableDeferred<ApiResult<RepoReadme?>>()
        coEvery { details.getReadme("o", "r", "main") } coAnswers { withContext(NonCancellable) { oldBranch.await() } }
        coEvery { details.getReadme("o", "r", "dev") } coAnswers { newBranch.await() }
        vm.refresh()
        updates.emit(RepoUpdateEvent.BranchSwitched("o", "r", "dev"))
        assertNull(vm.state.value.readmeHtml)
        assertNull(vm.state.value.readmeContext)
        oldBranch.complete(ApiResult.Success(readme))
        advanceUntilIdle()
        assertTrue(vm.state.value.isRefreshing)
        assertNull(vm.state.value.readmeHtml)
        newBranch.complete(ApiResult.Success(null))
        advanceUntilIdle()
        assertFalse(vm.state.value.isRefreshing)
        assertFalse(vm.state.value.isLoadingReadme)
        assertEquals("dev", vm.state.value.currentRef)
        vm.viewModelScope.cancel()
    }

    @Test fun cancelledRefreshStopsLoadingIndicators() = runTest {
        val details = mockk<RepoDetailRepository>()
        coEvery { details.getRepoDetail("o", "r") } returns ApiResult.Success(fakeDetail())
        coEvery { details.getReadme("o", "r", "main") } returns ApiResult.Success(null)
        val vm = RepoDetailViewModel(details, mockk(), mockk(relaxed = true), makeFakeRenderer(),
            RepoUpdateEventBus(), ErrorEventBus(), mockk(), RepoTransferPendingStore(), accounts.session,
            libraryRepositoryStub(), mockk(relaxUnitFun = true), savedStateHandle = SavedStateHandle())
        vm.init("o", "r")
        advanceUntilIdle()
        coEvery { details.getReadme("o", "r", "main") } coAnswers { kotlinx.coroutines.awaitCancellation() }
        vm.refresh()
        assertTrue(vm.state.value.isRefreshing)
        assertTrue(vm.state.value.isLoadingReadme)
        vm.viewModelScope.cancel()
        advanceUntilIdle()
        assertFalse(vm.state.value.isRefreshing)
        assertFalse(vm.state.value.isLoadingReadme)
    }

}
