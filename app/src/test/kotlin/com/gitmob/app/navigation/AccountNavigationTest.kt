package com.gitmob.app.navigation

import com.gitmob.app.testutil.libraryRepositoryStub

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.gitmob.app.R
import com.gitmob.app.core.auth.AccountContext
import com.gitmob.app.core.auth.AccountSession
import com.gitmob.app.core.markdown.CommonMarkRenderer
import com.gitmob.app.core.permission.RepoPermission
import com.gitmob.app.core.permission.toCapabilities
import com.gitmob.app.data.model.IssueTemplate
import com.gitmob.app.data.model.IssueTemplateLoadResult
import com.gitmob.app.data.model.IssueFormField
import com.gitmob.app.data.model.IssueFormCheckboxOption
import com.gitmob.app.data.model.IssueLabel
import com.gitmob.app.data.model.IssueMilestone
import com.gitmob.app.data.model.SimpleUser
import com.gitmob.app.data.model.RepoIssuePage
import com.gitmob.app.data.repository.RepoIssueRepository
import com.gitmob.app.ui.repoissues.RepoIssueEditorViewModel
import com.gitmob.app.ui.repoissues.RepoIssueListViewModel
import com.gitmob.app.core.error.ApiError
import com.gitmob.app.core.error.ApiResult
import com.gitmob.app.core.error.ErrorEventBus
import com.gitmob.app.core.event.GistUpdateEventBus
import com.gitmob.app.core.event.RepoUpdateEventBus
import com.gitmob.app.core.event.RepoTransferPendingStore
import com.gitmob.app.core.preferences.ThemePreferenceStore
import com.gitmob.app.data.model.FollowState
import com.gitmob.app.data.model.GHUser
import com.gitmob.app.data.model.GistCommentPage
import com.gitmob.app.data.model.GistDetail
import com.gitmob.app.data.model.GistUser
import com.gitmob.app.data.model.GistCategory
import com.gitmob.app.data.model.GistListItem
import com.gitmob.app.data.model.GistPage
import com.gitmob.app.data.model.GistSort
import com.gitmob.app.data.model.GistVisibility
import com.gitmob.app.data.model.GitHubAccount
import com.gitmob.app.data.model.PagedStarredRepos
import com.gitmob.app.data.model.RepoLinkTarget
import com.gitmob.app.data.model.RepoFilters
import com.gitmob.app.data.model.RepoList
import com.gitmob.app.data.model.RepoListItem
import com.gitmob.app.data.model.RepoVisibility
import com.gitmob.app.data.model.RepositoryCreateOwner
import com.gitmob.app.data.model.RepositoryCreateOwnerType
import com.gitmob.app.data.model.RepositoryListOwnerContext
import com.gitmob.app.data.model.ViewerProfile
import com.gitmob.app.data.repository.AuthRepository
import com.gitmob.app.data.repository.GistRepository
import com.gitmob.app.data.repository.RepoRepository
import com.gitmob.app.data.repository.RepoDetailRepository
import com.gitmob.app.data.repository.StarRepository
import com.gitmob.app.data.repository.TranslationRepository
import com.gitmob.app.data.translation.*
import com.gitmob.app.data.repository.UserRepository
import com.gitmob.app.testutil.AccountSessionRule
import com.gitmob.app.testutil.MainDispatcherRule
import com.gitmob.app.ui.common.awaitSoraEditor
import com.gitmob.app.ui.common.AccountViewModel
import com.gitmob.app.ui.gist.GistDetailViewModel
import com.gitmob.app.ui.gist.GistCreateViewModel
import com.gitmob.app.ui.gist.GistViewModel
import com.gitmob.app.ui.home.HomeViewModel
import com.gitmob.app.ui.login.LoginViewModel
import com.gitmob.app.ui.repocode.RepoFileDetailViewModel
import com.gitmob.app.ui.repos.ReposViewModel
import com.gitmob.app.ui.repodetail.RepoDetailViewModel
import com.gitmob.app.ui.settings.NetworkAccelerationViewModel
import com.gitmob.app.ui.settings.SettingsViewModel
import com.gitmob.app.ui.stars.StarsViewModel
import com.gitmob.app.ui.theme.ThemePreference
import dagger.hilt.android.ViewModelLifecycle
import dagger.hilt.android.components.ViewModelComponent
import dagger.hilt.android.internal.builders.ViewModelComponentBuilder
import dagger.hilt.android.internal.lifecycle.HiltViewModelFactory
import dagger.hilt.internal.GeneratedComponent
import dagger.hilt.internal.GeneratedComponentManager
import com.gitmob.app.ui.translation.TranslationPhase
import com.gitmob.app.ui.translation.TranslationViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy
import java.time.Instant
import javax.inject.Provider

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountNavigationTest {
    private val accounts = AccountSessionRule()
    private val composeRule = createEmptyComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(MainDispatcherRule()).around(accounts).around(composeRule)
    private val fixture = NavigationFixture(accounts.session)
    private var controller: ActivityController<HostActivity>? = null

    @After
    fun closeActivity() {
        composeRule.runOnUiThread { controller?.close() }
        HostActivity.fixture?.session?.epoch?.job?.cancel()
        HostActivity.fixture = null
    }

    @Test
    fun `real five tabs retain default Hilt view models filters and scroll within one session`() {
        launch()
        val epoch = accounts.session.epoch
        val home = fixture.model<HomeViewModel>()
        tab(R.string.common_repository)
        val repos = fixture.model<ReposViewModel>()
        composeRule.onNodeWithContentDescription(text(R.string.repos_search)).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("  Alpha draft  ")
        composeRule.runOnIdle { repos.selectVisibility(RepoVisibility.PRIVATE) }
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(12)
        val repoTop = composeRule.onNodeWithText("alpha-repo-12").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top

        tab(R.string.nav_tab_stars)
        val stars = fixture.model<StarsViewModel>()
        composeRule.onNodeWithText(text(R.string.stars_my_lists)).performClick()
        tab(R.string.nav_tab_gist)
        val gist = fixture.model<GistViewModel>()
        composeRule.runOnIdle {
            gist.selectCategory(GistCategory.ORIGINAL)
            gist.selectSort(GistSort.OLDEST_CREATED)
            gist.selectVisibility(GistVisibility.PRIVATE)
        }
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(12)
        val gistTop = composeRule.onNodeWithText("alpha-gist-12").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        tab(R.string.nav_tab_settings)
        val settings = fixture.model<SettingsViewModel>()
        expandAccounts("alpha")

        tab(R.string.common_repository)
        assertSame(repos, fixture.model<ReposViewModel>())
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
        assertEquals("  Alpha draft  ", repos.state.value.filters.query)
        assertEquals(repoTop, composeRule.onNodeWithText("alpha-repo-12").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top, 1f)
        tab(R.string.nav_tab_gist)
        assertSame(gist, fixture.model<GistViewModel>())
        assertEquals(GistVisibility.PRIVATE, gist.state.value.selectedVisibility)
        assertEquals(gistTop, composeRule.onNodeWithText("alpha-gist-12").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top, 1f)
        tab(R.string.nav_tab_stars)
        assertSame(stars, fixture.model<StarsViewModel>())
        assertTrue(stars.state.value.listsSectionExpanded)
        tab(R.string.nav_tab_settings)
        assertSame(settings, fixture.model<SettingsViewModel>())
        composeRule.onNodeWithText("@beta").assertExists()
        tab(R.string.nav_tab_home)
        assertSame(home, fixture.model<HomeViewModel>())

        // 同一类型在 Tab 根和真实 push entry 中也不能共用 Store/SavedStateHandle。
        composeRule.onNode(hasText(text(R.string.common_repository)) and hasClickAction() and !tabRole).performClick()
        composeRule.waitForIdle()
        val pushedRepos = fixture.model<ReposViewModel>()
        assertNotSame(repos, pushedRepos)
        assertNotSame(fixture.creation(repos).handle, fixture.creation(pushedRepos).handle)
        assertEquals(RepoFilters(), pushedRepos.state.value.filters)
        assertEquals(2, fixture.creations.count { it.model is ReposViewModel })
        assertTrue(fixture.creations.all { it.model.accountEpoch === epoch })
    }

    @Test
    fun `favorites and advanced settings reuse the account model across entry owners`() {
        launch()
        val shared = fixture.model<com.gitmob.app.ui.library.AccountLibraryViewModel>()
        composeRule.onNodeWithText(text(R.string.favorites_title)).performScrollTo().performClick()
        composeRule.onNodeWithText(text(R.string.favorites_default_group)).performClick()
        composeRule.onNodeWithText(text(R.string.library_no_favorites)).assertExists()
        assertSame(shared, fixture.model<com.gitmob.app.ui.library.AccountLibraryViewModel>())
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        tab(R.string.nav_tab_settings)
        composeRule.onNodeWithText(text(R.string.advanced_settings)).performScrollTo().performClick()
        composeRule.onNodeWithText(text(R.string.favorites_enable)).assertExists()
        assertSame(shared, fixture.model<com.gitmob.app.ui.library.AccountLibraryViewModel>())
        assertEquals(1, fixture.creations.count { it.model is com.gitmob.app.ui.library.AccountLibraryViewModel })
        switchTo(fixture.beta)
        assertNotSame(shared, fixture.model<com.gitmob.app.ui.library.AccountLibraryViewModel>())
        assertTrue(fixture.creation(shared).cleared)
    }

    @Test
    fun `real About entry ignores same frame duplicate clicks and returns to the settings root`() {
        launch()
        tab(R.string.nav_tab_settings)
        val settings = fixture.model<SettingsViewModel>()
        val about = composeRule.onNodeWithText(text(R.string.settings_about)).performScrollTo()
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        composeRule.runOnIdle {
            about()
            about()
        }
        composeRule.onNodeWithContentDescription(text(R.string.about_logo_desc)).assertExists()
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.settings_about)).assertExists()
        assertSame(settings, fixture.model<SettingsViewModel>())
    }

    @Test
    fun `real translation entry and rapid toolbar back preserve the advanced settings page`() {
        launch()
        tab(R.string.nav_tab_settings)
        composeRule.onNodeWithText(text(R.string.advanced_settings)).performScrollTo().performClick()
        val openTranslation = composeRule.onNodeWithText(text(R.string.translation_title)).performScrollTo()
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        val advancedTranslation = fixture.model<TranslationViewModel>()
        composeRule.runOnIdle {
            openTranslation()
            openTranslation()
        }
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertDoesNotExist()
        assertNotSame(advancedTranslation, fixture.model<TranslationViewModel>())
        val back = composeRule.onNodeWithContentDescription(text(R.string.common_back))
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        composeRule.runOnIdle {
            back()
            back()
        }
        composeRule.onNodeWithText(text(R.string.advanced_settings)).assertIsDisplayed()
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertIsDisplayed()
    }

    @Test
    fun `switch discards every tab store saved state permission draft and old controls`() {
        launch()
        visitAllTabs()
        val previous = fixture.creations.toList()
        tab(R.string.common_repository)
        val repos = fixture.model<ReposViewModel>()
        composeRule.onNodeWithContentDescription(text(R.string.repo_create_title)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(text(R.string.repos_search)).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("alpha-only")
        composeRule.runOnIdle { repos.selectVisibility(RepoVisibility.PRIVATE) }
        tab(R.string.nav_tab_gist)
        val gist = fixture.model<GistViewModel>()
        composeRule.runOnIdle { gist.selectVisibility(GistVisibility.PRIVATE) }
        composeRule.onNodeWithContentDescription(text(R.string.gist_create_title)).performClick()
        composeRule.waitForIdle()
        val draft = fixture.model<GistCreateViewModel>()
        composeRule.onNodeWithText(text(R.string.gist_create_description_optional)).performTextInput("alpha draft")
        composeRule.runOnIdle { draft.updateFilename(0, "alpha.txt") }

        switchTo(fixture.beta)

        assertTrue((previous + fixture.creation(draft)).all { it.cleared })
        assertTrue((previous + fixture.creation(draft)).all { !it.model.viewModelScope.coroutineContext[kotlinx.coroutines.Job]!!.isActive })
        assertEquals("beta", fixture.model<HomeViewModel>().state.value.profile!!.user.login)
        composeRule.onNodeWithContentDescription(text(R.string.gist_create_title)).assertDoesNotExist()
        composeRule.onNode(hasText(text(R.string.nav_tab_home)) and tabRole).assertExists()
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        composeRule.runOnIdle { draft.create() }
        coVerify(exactly = 0) { fixture.gists.createGist(any(), any(), any()) }

        tab(R.string.common_repository)
        assertEquals(RepoFilters(), fixture.model<ReposViewModel>().state.value.filters)
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        composeRule.onNodeWithText("beta-repo-00").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(text(R.string.repo_create_title)).assertDoesNotExist()
        tab(R.string.nav_tab_gist)
        assertEquals(GistVisibility.ALL, fixture.model<GistViewModel>().state.value.selectedVisibility)
        composeRule.onNodeWithText("beta-gist-00").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(text(R.string.gist_create_title)).performClick()
        composeRule.waitForIdle()
        assertEquals("", fixture.model<GistCreateViewModel>().state.value.description)
        assertEquals("", fixture.model<GistCreateViewModel>().state.value.files.single().filename)

        switchTo(fixture.alpha)
        tab(R.string.common_repository)
        assertEquals(RepoFilters(), fixture.model<ReposViewModel>().state.value.filters)
        assertNotSame(repos, fixture.model<ReposViewModel>())
        assertNotSame(fixture.creation(repos).handle, fixture.creation(fixture.model<ReposViewModel>()).handle)
    }

    @Test
    fun `real settings account choice replaces session without carrying expanded account state`() {
        launch()
        tab(R.string.nav_tab_settings)
        val oldModels = fixture.creations.toList()
        expandAccounts("alpha")
        composeRule.onNode(hasText("@beta") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).performClick()
        composeRule.waitForIdle()

        coVerify(exactly = 1) { fixture.auth.switchAccount(fixture.beta.key) }
        assertEquals(fixture.beta.key, accounts.session.state.value.activeAccount!!.key)
        assertTrue(oldModels.all { it.cleared })
        tab(R.string.nav_tab_settings)
        composeRule.onNodeWithText("@beta").assertExists()
        composeRule.onNodeWithText(text(R.string.accounts_pat)).assertDoesNotExist()
        assertFalse(fixture.model<LoginViewModel>().state.value.isLoading)
    }

    @Test
    fun `configuration recreation retains all five stores handles and session saveable state`() {
        launch()
        visitAllTabs()
        tab(R.string.common_repository)
        val repos = fixture.model<ReposViewModel>()
        composeRule.onNodeWithContentDescription(text(R.string.repos_search)).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("retained")
        composeRule.runOnIdle { repos.selectVisibility(RepoVisibility.PRIVATE) }
        tab(R.string.nav_tab_gist)
        composeRule.runOnIdle { fixture.model<GistViewModel>().selectCategory(GistCategory.FORKED) }
        tab(R.string.nav_tab_settings)
        expandAccounts("alpha")
        val epoch = accounts.session.epoch
        val models = fixture.creations.toList()
        val activity = controller!!.get()

        composeRule.runOnUiThread { controller!!.recreate() }
        composeRule.waitForIdle()

        assertNotSame(activity, controller!!.get())
        assertSame(epoch, accounts.session.epoch)
        assertEquals(models.size, fixture.creations.size)
        assertTrue(models.none { it.cleared })
        composeRule.onNodeWithText("@beta").assertExists()
        tab(R.string.common_repository)
        assertSame(repos, fixture.model<ReposViewModel>())
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
        assertEquals("retained", repos.state.value.filters.query)
        tab(R.string.nav_tab_gist)
        assertEquals(GistCategory.FORKED, fixture.model<GistViewModel>().state.value.selectedCategory)

        composeRule.runOnUiThread { controller!!.close(); controller = null }
        assertTrue(models.all { it.cleared })
    }

    @Test
    fun `translation survives configuration recreation and stops when its entry is removed`() {
        val target = TranslationTarget("gist:abc123:description", "Deep link abc123")
        var response = CompletableDeferred<String>()
        every { fixture.translations.configuration } returns MutableStateFlow(
            TranslationConfiguration(TranslationPreferences(enabled = true)),
        )
        coEvery { fixture.translations.document(any(), any()) } coAnswers {
            val content = firstArg<TranslationTarget>()
            Result.success(TranslationDocument(content, listOf(content.content),
                listOf(TranslationSpan(0, content.content.length, listOf(0)))))
        }
        every { fixture.translations.translateDocument(any(), any(), any(), any()) } answers {
            flow {
                emit(TranslationUpdate.RequestStarted)
                emit(TranslationUpdate.Batch(mapOf(0 to response.await())))
            }
        }
        launch(DeepLinkDestination.GistDetail("abc123"))
        val vm = fixture.model<TranslationViewModel>()
        composeRule.runOnIdle { vm.open(target); vm.request() }
        assertTrue(vm.state.value.entries.getValue(target.identity).running)
        val activity = controller!!.get()

        composeRule.runOnUiThread { controller!!.recreate() }
        composeRule.waitForIdle()

        assertNotSame(activity, controller!!.get())
        assertSame(vm, fixture.model<TranslationViewModel>())
        assertTrue(vm.state.value.entries.getValue(target.identity).running)
        composeRule.runOnIdle { response.complete("Translated description") }
        composeRule.onNodeWithText("Translated description").assertIsDisplayed()
        assertEquals(TranslationPhase.COMPLETE, vm.state.value.entries.getValue(target.identity).phase)
        coVerify(exactly = 1) { fixture.translations.document(target, TranslationProvider.EDGE) }
        verify(exactly = 1) { fixture.translations.translateDocument(any(), any(), any(), any()) }

        val updated = target.copy(content = "Updated description")
        composeRule.runOnIdle {
            response = CompletableDeferred()
            vm.open(updated)
            vm.request()
        }
        assertTrue(vm.state.value.entries.getValue(updated.identity).running)
        composeRule.runOnUiThread { controller!!.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        assertTrue(fixture.creation(vm).cleared)
        assertFalse(vm.viewModelScope.isActive)
        composeRule.runOnIdle { response.complete("Late result") }
        assertTrue(vm.state.value.entries.getValue(updated.identity).translations.isEmpty())
    }

    @Test
    fun `冷启动Gist深链进入已有详情页并消费一次`() {
        launch(DeepLinkDestination.GistDetail("abc123"))
        composeRule.onAllNodesWithText("Deep link abc123")[0].assertIsDisplayed()
        coVerify(exactly = 1) { fixture.gists.getGist("abc123") }
        assertEquals(null, fixture.deepLinkDestination)
        assertEquals(1, fixture.consumedDeepLinks)
        assertTrue(fixture.creations.none { it.model is HomeViewModel })
    }

    @Test
    fun `未登录的Gist深链在登录后继续打开`() {
        launch(DeepLinkDestination.GistDetail("abc123"), loggedIn = false)
        coVerify(exactly = 0) { fixture.gists.getGist(any()) }
        assertEquals(0, fixture.consumedDeepLinks)
        switchTo(fixture.alpha)
        composeRule.onAllNodesWithText("Deep link abc123")[0].assertIsDisplayed()
        coVerify(exactly = 1) { fixture.gists.getGist("abc123") }
        assertEquals(1, fixture.consumedDeepLinks)
    }

    @Test
    fun `运行中收到Gist深链会打开对应详情`() {
        launch()
        composeRule.runOnIdle { fixture.deepLinkDestination = DeepLinkDestination.GistDetail("def456") }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Deep link def456")[0].assertIsDisplayed()
        coVerify(exactly = 1) { fixture.gists.getGist("def456") }
        assertEquals(1, fixture.consumedDeepLinks)
    }

    private fun unresolvedRepositoryLink() = DeepLinkRequest.RepositoryContent(
        "owner", "repo", com.gitmob.app.data.model.RepoLinkKind.FILE, listOf("feature", "docs", "guide.md"),
    )

    private val progress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private fun pressBack() {
        composeRule.runOnUiThread { controller!!.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    @Test
    fun `cold unresolved link immediately opens the file page and back creates Home`() {
        coEvery { fixture.repoGit.resolveLink(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        launch(request = unresolvedRepositoryLink())
        composeRule.onAllNodes(isDialog()).assertCountEquals(0)
        composeRule.onNodeWithText(text(R.string.repo_file_content), substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(text(R.string.common_more)).assertDoesNotExist()
        composeRule.onAllNodes(progress).assertCountEquals(1)
        val file = fixture.model<RepoFileDetailViewModel>()
        assertTrue(fixture.creations.none { it.model is HomeViewModel })
        assertEquals(null, fixture.pendingDeepLink)
        assertEquals(1, fixture.consumedDeepLinks)
        pressBack()
        assertTrue(fixture.creations.any { it.model is HomeViewModel })
        assertTrue(fixture.creation(file).cleared)
    }

    @Test
    fun `warm unresolved target survives recreation and back restores the previous page`() {
        val response = CompletableDeferred<ApiResult<RepoLinkTarget>>()
        coEvery { fixture.repoGit.resolveLink(any(), any(), any(), any()) } coAnswers {
            withContext(NonCancellable) { response.await() }
        }
        launch()
        tab(R.string.nav_tab_settings)
        val settings = fixture.model<SettingsViewModel>()
        composeRule.runOnIdle { fixture.pendingDeepLink = PendingDeepLink(unresolvedRepositoryLink()) }
        composeRule.waitForIdle()
        val file = fixture.model<RepoFileDetailViewModel>()
        composeRule.runOnUiThread { controller!!.recreate() }
        composeRule.waitForIdle()
        assertSame(file, fixture.model<RepoFileDetailViewModel>())
        composeRule.onAllNodes(isDialog()).assertCountEquals(0)
        composeRule.onAllNodes(progress).assertCountEquals(1)
        composeRule.onNodeWithText(text(R.string.settings_about)).assertDoesNotExist()
        coVerify(exactly = 1) { fixture.repoGit.resolveLink(any(), any(), any(), any()) }
        pressBack()
        composeRule.runOnIdle { response.complete(ApiResult.Success(RepoLinkTarget("feature/docs", "guide.md"))) }
        composeRule.waitForIdle()
        assertSame(settings, fixture.model<SettingsViewModel>())
        assertFalse(fixture.creation(settings).cleared)
        assertTrue(fixture.creation(file).cleared)
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertIsSelected()
        composeRule.onAllNodes(progress).assertCountEquals(0)
        coVerify(exactly = 0) { fixture.repoGit.getPathContent(any(), any(), any(), any()) }
        assertEquals(null, fixture.pendingDeepLink)
        assertEquals(1, fixture.consumedDeepLinks)
    }

    @Test
    fun `cold resolution failure retries in the same file page`() {
        coEvery { fixture.repoGit.resolveLink(any(), any(), any(), any()) } returnsMany listOf(
            ApiResult.Failure(ApiError.NetworkError),
            ApiResult.Success(RepoLinkTarget("feature/docs", "guide.md")),
        )
        coEvery { fixture.repoGit.getPathContent(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        launch(request = unresolvedRepositoryLink())
        val file = fixture.model<RepoFileDetailViewModel>()
        composeRule.onAllNodes(isDialog()).assertCountEquals(0)
        composeRule.onNodeWithText(text(R.string.common_load_failed)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.common_retry)).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(progress).assertCountEquals(1)
        composeRule.onNodeWithText("guide.md", substring = true).assertIsDisplayed()
        assertSame(file, fixture.model<RepoFileDetailViewModel>())
        coVerify(exactly = 2) { fixture.repoGit.resolveLink(any(), any(), any(), any()) }
        coVerify(exactly = 1) { fixture.repoGit.getPathContent("owner", "repo", "feature/docs", "guide.md") }
        assertEquals(1, fixture.consumedDeepLinks)
        assertTrue(fixture.creations.none { it.model is HomeViewModel })
    }

    @Test
    fun `warm resolution failure uses page retry and the global error banner`() {
        val response = CompletableDeferred<ApiResult<RepoLinkTarget>>()
        var attempts = 0
        coEvery { fixture.repoGit.resolveLink(any(), any(), any(), any()) } coAnswers {
            if (++attempts == 1) response.await() else awaitCancellation()
        }
        launch()
        tab(R.string.nav_tab_settings)
        val settings = fixture.model<SettingsViewModel>()
        composeRule.runOnIdle { fixture.pendingDeepLink = PendingDeepLink(unresolvedRepositoryLink()) }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnIdle { response.complete(ApiResult.Failure(ApiError.NetworkError)) }
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(text(R.string.error_network)).assertIsDisplayed()
        composeRule.onAllNodes(isDialog()).assertCountEquals(0)
        composeRule.onAllNodes(progress).assertCountEquals(0)
        composeRule.onNodeWithText(text(R.string.common_retry)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.settings_about)).assertDoesNotExist()
        assertSame(settings, fixture.model<SettingsViewModel>())
        assertEquals(null, fixture.pendingDeepLink)
        assertEquals(1, fixture.consumedDeepLinks)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithText(text(R.string.common_retry)).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(progress).assertCountEquals(1)
        assertEquals(2, attempts)
        pressBack()
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertIsSelected()
    }

    @Test
    fun `home trending entry pushes a page with a back button and returns home`() {
        launch()
        // 主页「排行榜」行是 push，不是切 Tab
        composeRule.onNode(hasText(text(R.string.nav_tab_trending)) and hasClickAction() and !tabRole)
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        // 进入后左上角有返回
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        composeRule.waitForIdle()
        // 回到主页
        composeRule.onNode(hasText(text(R.string.nav_tab_home)) and tabRole).assertIsSelected()
    }

    @Test
    fun `toolbar back from resolving file page ignores a late response`() {
        val response = CompletableDeferred<ApiResult<RepoLinkTarget>>()
        coEvery { fixture.repoGit.resolveLink(any(), any(), any(), any()) } coAnswers {
            withContext(NonCancellable) { response.await() }
        }
        launch()
        tab(R.string.nav_tab_settings)
        composeRule.runOnIdle { fixture.pendingDeepLink = PendingDeepLink(unresolvedRepositoryLink()) }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { response.complete(ApiResult.Success(RepoLinkTarget("feature/docs", "guide.md"))) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(text(R.string.settings_about)).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodes(progress).assertCountEquals(0)
        coVerify(exactly = 0) { fixture.repoGit.getPathContent(any(), any(), any(), any()) }
    }

    @Test
    fun `newer direct link stays visible when the previous file resolves`() {
        val response = CompletableDeferred<ApiResult<RepoLinkTarget>>()
        coEvery { fixture.repoGit.resolveLink(any(), any(), any(), any()) } coAnswers { response.await() }
        coEvery { fixture.repoGit.getPathContent(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        launch(request = unresolvedRepositoryLink())
        composeRule.runOnIdle { fixture.deepLinkDestination = DeepLinkDestination.GistDetail("abc123") }
        composeRule.waitForIdle()
        composeRule.runOnIdle { response.complete(ApiResult.Success(RepoLinkTarget("feature/docs", "guide.md"))) }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Deep link abc123")[0].assertIsDisplayed()
        assertEquals(2, fixture.consumedDeepLinks)
        assertTrue(fixture.creations.none { it.model is HomeViewModel })
    }

    @Test
    fun `cold resolved link loads the exact target without creating Home`() {
        val response = CompletableDeferred<ApiResult<RepoLinkTarget>>()
        coEvery { fixture.repoGit.resolveLink(any(), any(), any(), any()) } coAnswers { response.await() }
        coEvery { fixture.repoGit.getPathContent(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        launch(request = unresolvedRepositoryLink())
        val file = fixture.model<RepoFileDetailViewModel>()
        composeRule.onAllNodes(progress).assertCountEquals(1)
        composeRule.runOnIdle { response.complete(ApiResult.Success(RepoLinkTarget("feature/docs", "guide.md"))) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("guide.md", substring = true).assertIsDisplayed()
        assertSame(file, fixture.model<RepoFileDetailViewModel>())
        coVerify(exactly = 1) { fixture.repoGit.getPathContent("owner", "repo", "feature/docs", "guide.md") }
        assertTrue(fixture.creations.none { it.model is HomeViewModel })
        assertEquals(null, fixture.pendingDeepLink)
        assertEquals(1, fixture.consumedDeepLinks)
    }

    @Test
    fun `warm resolved link stays in the file page and back restores the original page`() {
        val response = CompletableDeferred<ApiResult<RepoLinkTarget>>()
        coEvery { fixture.repoGit.resolveLink(any(), any(), any(), any()) } coAnswers { response.await() }
        coEvery { fixture.repoGit.getPathContent(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        launch()
        tab(R.string.nav_tab_settings)
        val settings = fixture.model<SettingsViewModel>()
        composeRule.runOnIdle { fixture.pendingDeepLink = PendingDeepLink(unresolvedRepositoryLink()) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(text(R.string.settings_about)).assertDoesNotExist()
        val file = fixture.model<RepoFileDetailViewModel>()
        composeRule.runOnIdle { response.complete(ApiResult.Success(RepoLinkTarget("feature/docs", "guide.md"))) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("guide.md", substring = true).assertIsDisplayed()
        assertSame(file, fixture.model<RepoFileDetailViewModel>())
        coVerify(exactly = 1) { fixture.repoGit.getPathContent("owner", "repo", "feature/docs", "guide.md") }
        assertEquals(null, fixture.pendingDeepLink)
        assertEquals(1, fixture.consumedDeepLinks)
        pressBack()
        assertSame(settings, fixture.model<SettingsViewModel>())
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertIsSelected()
    }

    @Test
    fun `cold repository link displays the target without creating Home`() {
        launch(DeepLinkDestination.RepoOverview("tanmoumou252", "skill_toolkit"))
        composeRule.onNodeWithText("skill_toolkit").assertIsDisplayed()
        coVerify(exactly = 1) { fixture.repoDetails.getRepoDetail("tanmoumou252", "skill_toolkit") }
        assertTrue(fixture.creations.none { it.model is HomeViewModel })
        assertEquals(1, fixture.consumedDeepLinks)
    }

    @Test
    fun `warm repository link removes the previous page without the ordinary fade`() {
        launch()
        tab(R.string.nav_tab_settings)
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnIdle {
            fixture.deepLinkDestination = DeepLinkDestination.RepoOverview("OpenMinis", "ish-pkgs")
        }
        // Allow snapshot/effect delivery and scene disposal (six frames in Robolectric),
        // while staying well below the ordinary 260 ms fade.
        repeat(8) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("ish-pkgs").assertIsDisplayed()
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertDoesNotExist()
        coVerify(exactly = 1) { fixture.repoDetails.getRepoDetail("OpenMinis", "ish-pkgs") }
        assertEquals(1, fixture.consumedDeepLinks)
        composeRule.mainClock.autoAdvance = true
        composeRule.runOnIdle { controller!!.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertIsDisplayed()
    }

    @Test
    fun `successive repository links keep their history and duplicate targets only consume once per delivery`() {
        launch(DeepLinkDestination.RepoOverview("tanmoumou252", "skill_toolkit"))
        repeat(2) {
            composeRule.runOnIdle {
                fixture.deepLinkDestination = DeepLinkDestination.RepoOverview("OpenMinis", "ish-pkgs")
            }
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("ish-pkgs").assertIsDisplayed()
        assertEquals(3, fixture.consumedDeepLinks)
        coVerify(exactly = 1) { fixture.repoDetails.getRepoDetail("OpenMinis", "ish-pkgs") }
        composeRule.runOnIdle { controller!!.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("skill_toolkit").assertIsDisplayed()
    }

    @Test
    fun `recreation restores the consumed deep link stack and does not reopen it after back`() {
        launch(DeepLinkDestination.GistDetail("abc123"))
        val detail = fixture.model<GistDetailViewModel>()
        composeRule.runOnUiThread { controller!!.recreate() }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Deep link abc123")[0].assertIsDisplayed()
        assertSame(detail, fixture.model<GistDetailViewModel>())
        composeRule.runOnIdle { controller!!.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { controller!!.recreate() }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(text(R.string.nav_tab_settings)) and tabRole).assertIsDisplayed()
        composeRule.onNodeWithText("Deep link abc123").assertDoesNotExist()
        assertEquals(null, fixture.deepLinkDestination)
        assertEquals(1, fixture.consumedDeepLinks)
        coVerify(exactly = 1) { fixture.gists.getGist("abc123") }
    }

    @Test
    fun `process recreation restores consumed deep link without consuming it again`() {
        launch(DeepLinkDestination.GistDetail("abc123"))
        val oldEpoch = fixture.session.epoch
        val detail = fixture.model<GistDetailViewModel>()

        val restored = restoreInNewProcess(fixture.alpha)

        assertFalse(oldEpoch.id == restored.session.epoch.id)
        composeRule.onAllNodesWithText("Deep link abc123")[0].assertIsDisplayed()
        assertNotSame(detail, restored.model<GistDetailViewModel>())
        assertEquals(null, restored.deepLinkDestination)
        assertEquals(0, restored.consumedDeepLinks)
        composeRule.runOnIdle { controller!!.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { controller!!.recreate() }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(text(R.string.nav_tab_home)) and tabRole).assertIsDisplayed()
        composeRule.onNodeWithText("Deep link abc123").assertDoesNotExist()
    }

    @Test
    fun `process recreation restores selected tab history and other tab saved filters`() {
        launch()
        tab(R.string.common_repository)
        val repos = fixture.model<ReposViewModel>()
        composeRule.onNodeWithContentDescription(text(R.string.repos_search)).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("alpha-only")
        composeRule.runOnIdle { repos.selectVisibility(RepoVisibility.PRIVATE) }
        tab(R.string.nav_tab_settings)
        composeRule.onNodeWithText(text(R.string.settings_about)).performScrollTo().performClick()

        val restored = restoreInNewProcess(fixture.alpha)

        composeRule.onNodeWithContentDescription(text(R.string.about_logo_desc)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        composeRule.onNodeWithText(text(R.string.settings_about)).assertExists()
        tab(R.string.common_repository)
        assertNotSame(repos, restored.model<ReposViewModel>())
        assertEquals("alpha-only", restored.model<ReposViewModel>().state.value.filters.query)
        assertEquals(RepoVisibility.PRIVATE, restored.model<ReposViewModel>().state.value.filters.visibility)
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    @Test
    fun `same account new session clears detail and does not restore it on recreation`() {
        launch(DeepLinkDestination.GistDetail("abc123"))
        val detail = fixture.model<GistDetailViewModel>()

        switchTo(fixture.alpha)

        assertTrue(fixture.creation(detail).cleared)
        composeRule.onNode(hasText(text(R.string.nav_tab_home)) and tabRole).assertIsDisplayed()
        composeRule.runOnUiThread { controller!!.recreate() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Deep link abc123").assertDoesNotExist()
        assertEquals(1, fixture.consumedDeepLinks)
    }

    @Test
    fun `浏览器不可用时未登录也能显示全局错误`() {
        composeRule.mainClock.autoAdvance = false
        launch(DeepLinkDestination.BrowserUnavailable, loggedIn = false)
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(null, fixture.deepLinkDestination)
        assertEquals(1, fixture.consumedDeepLinks)
        composeRule.onNodeWithText(text(R.string.deep_link_browser_unavailable)).assertIsDisplayed()
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    fun editorDraftSurvivesChildNavigationAndActivityRecreation() {
        launch(DeepLinkDestination.IssueList("owner", "repo"))
        openIssueEditor()
        val vm = fixture.model<RepoIssueEditorViewModel>()
        composeRule.runOnIdle {
            vm.editTitle("Unsent title")
            vm.bodyState.edit { replace(0, length, "Unsent body"); selection = TextRange(2, 5) }
        }
        composeRule.onNodeWithText("repo").performClick()
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        assertSame(vm, fixture.model<RepoIssueEditorViewModel>())
        composeRule.onNodeWithText("Unsent title").assertExists()
        assertEditorContent("Unsent body", TextRange(2, 5))
        composeRule.runOnUiThread { controller!!.recreate() }
        composeRule.waitForIdle()
        assertSame(vm, fixture.model<RepoIssueEditorViewModel>())
        composeRule.onNodeWithText("Unsent title").assertExists()
        assertEditorContent("Unsent body", TextRange(2, 5))
        assertEquals(TextRange(2, 5), vm.bodyState.selection)
    }

    @Test
    fun editorPoppedEntryStartsWithFreshDraft() {
        launch(DeepLinkDestination.IssueList("owner", "repo"))
        openIssueEditor()
        val first = fixture.model<RepoIssueEditorViewModel>()
        composeRule.runOnIdle {
            first.editTitle("Discarded title")
            first.bodyState.edit { replace(0, length, "Discarded body") }
        }
        composeRule.onNodeWithContentDescription(text(R.string.common_back)).performClick()
        composeRule.waitForIdle()
        assertTrue(fixture.creation(first).cleared)
        openIssueEditor()
        val second = fixture.model<RepoIssueEditorViewModel>()
        assertNotSame(first, second)
        assertEquals("", second.state.value.draft.title)
        assertEquals("", second.bodyState.text.toString())
        composeRule.onNodeWithText("Discarded title").assertDoesNotExist()
    }

    @Test
    fun editorDraftRestoresThroughSavedStateAfterProcessRecreation() {
        launch(DeepLinkDestination.IssueList("owner", "repo"))
        openIssueEditor(template = true)
        val first = fixture.model<RepoIssueEditorViewModel>()
        composeRule.runOnIdle {
            first.editTitle("Restored form")
            first.editText("version", "")
            first.textareaStates.getValue("logs").edit {
                replace(0, length, "User logs")
                selection = TextRange(2, 6)
            }
            first.editSelection("platform", setOf(1))
            first.editSelection("terms", setOf(0))
            first.confirmMetadata(setOf("L1"), emptySet(), "M1")
        }
        val expected = first.state.value.draft
        val restored = restoreInNewProcess(fixture.alpha)
        val second = restored.model<RepoIssueEditorViewModel>()
        assertNotSame(first, second)
        assertEquals(expected, second.state.value.draft)
        composeRule.onNodeWithText("Restored form").assertExists()
        assertEquals("User logs", second.textareaStates.getValue("logs").text.toString())
        assertEquals(TextRange(2, 6), second.textareaStates.getValue("logs").selection)
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Logs"))
        assertEditorContent("User logs", TextRange(2, 6))
        composeRule.onNodeWithText("Default version").assertDoesNotExist()
    }

    @Test
    fun editorBodyAndSelectionRestoreInNewProcess() {
        launch(DeepLinkDestination.IssueList("owner", "repo"))
        openIssueEditor()
        val first = fixture.model<RepoIssueEditorViewModel>()
        composeRule.runOnIdle {
            first.editTitle("Restored title")
            first.bodyState.edit { replace(0, length, "Restored body"); selection = TextRange(1, 7) }
        }
        val restored = restoreInNewProcess(fixture.alpha)
        val second = restored.model<RepoIssueEditorViewModel>()
        assertNotSame(first, second)
        assertEquals("Restored body", second.bodyState.text.toString())
        assertEquals(TextRange(1, 7), second.bodyState.selection)
        composeRule.onNodeWithText("Restored title").assertExists()
        assertEditorContent("Restored body", TextRange(1, 7))
    }

    private fun assertEditorContent(text: String, selection: TextRange) {
        val editor = composeRule.awaitSoraEditor(controller!!.get().window.decorView)
        composeRule.runOnIdle {
            assertEquals(text, editor.text.toString())
            assertEquals(selection.min, editor.cursor.left)
            assertEquals(selection.max, editor.cursor.right)
        }
    }

    private fun openIssueEditor(template: Boolean = false) {
        composeRule.onNodeWithContentDescription(text(R.string.issue_new)).performClick()
        composeRule.onNodeWithText(if (template) "Editor test template" else text(R.string.issue_template_blank)).performClick()
        composeRule.waitForIdle()
    }

    private fun launch(destination: DeepLinkDestination? = null, loggedIn: Boolean = true, request: DeepLinkRequest? = null) {
        fixture.deepLinkDestination = destination
        if (request != null) fixture.pendingDeepLink = PendingDeepLink(request)
        if (loggedIn) accounts.session.replace(listOf(fixture.alpha, fixture.beta), fixture.alpha.key)
        else accounts.session.replace(emptyList(), null)
        HostActivity.fixture = fixture
        composeRule.runOnUiThread { controller = Robolectric.buildActivity(HostActivity::class.java).setup() }
        composeRule.waitForIdle()
    }

    private fun restoreInNewProcess(account: GitHubAccount): NavigationFixture {
        val restored = NavigationFixture(AccountSession())
        restored.session.replace(listOf(restored.alpha, restored.beta), account.key)
        composeRule.runOnUiThread {
            val saved = Bundle()
            controller!!.pause().stop().saveInstanceState(saved).destroy()
            fixture.session.epoch.job.cancel()
            // 通过 Parcel 和全新 Activity/AccountSession 恢复，不保留旧 ViewModelStore。
            val parcel = Parcel.obtain()
            val state = try {
                saved.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                Bundle.CREATOR.createFromParcel(parcel).apply {
                    classLoader = HostActivity::class.java.classLoader
                }
            } finally {
                parcel.recycle()
            }
            HostActivity.fixture = restored
            controller = Robolectric.buildActivity(HostActivity::class.java).setup(state)
        }
        composeRule.waitForIdle()
        return restored
    }

    private fun visitAllTabs() {
        listOf(R.string.common_repository, R.string.nav_tab_stars, R.string.nav_tab_gist, R.string.nav_tab_settings).forEach(::tab)
    }

    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private fun tab(resource: Int) {
        composeRule.onNode(hasText(text(resource)) and tabRole).performClick()
        composeRule.waitForIdle()
    }

    private fun expandAccounts(login: String) {
        composeRule.onNode(hasText("@$login") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
    }

    private fun switchTo(account: GitHubAccount) {
        composeRule.runOnIdle { accounts.session.replace(listOf(fixture.alpha, fixture.beta), account.key) }
        composeRule.waitForIdle()
    }

    private fun text(resource: Int) = ApplicationProvider.getApplicationContext<Context>().getString(resource)

    class HostActivity : ComponentActivity(), GeneratedComponentManager<Any> {
        companion object { internal var fixture: NavigationFixture? = null }
        override fun generatedComponent(): Any = checkNotNull(fixture).activityComponent
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val data = checkNotNull(fixture)
            setContent {
                MaterialTheme {
                    val state by data.session.state.collectAsStateWithLifecycle()
                    GitMobNavGraph(
                        state, data.session, data.errors, data.repoEvents, ThemePreference(), false,
                        pendingDeepLink = data.pendingDeepLink,
                        onDeepLinkConsumed = { id -> if (data.pendingDeepLink?.id == id) { data.pendingDeepLink = null; data.consumedDeepLinks++ } },
                        onDeepLinkRequested = { data.pendingDeepLink = PendingDeepLink(it) },
                    )
                }
            }
        }
    }
}

/** 只替换 Hilt 组件绑定；Screen 的默认 hiltViewModel、真实 Factory/extras/handle 和导航均不替换。 */
internal class NavigationFixture(val session: AccountSession) {
    val alpha = GitHubAccount("1", 1, "U_1", "alpha", "Alpha")
    val beta = GitHubAccount("2", 2, "U_2", "beta", "Beta")
    val users = mockk<UserRepository>()
    private val repos = mockk<RepoRepository>(relaxUnitFun = true)
    private val issues = mockk<RepoIssueRepository>()
    val repoDetails = mockk<RepoDetailRepository>()
    val repoGit = mockk<com.gitmob.app.data.repository.RepoGitRepository>()
    val gists = mockk<GistRepository>()
    val translations = mockk<TranslationRepository>()
    var pendingDeepLink by mutableStateOf<PendingDeepLink?>(null)
    var deepLinkDestination: DeepLinkDestination?
        get() = (pendingDeepLink?.request as? DeepLinkRequest.Direct)?.destination
        set(value) { pendingDeepLink = value?.let { PendingDeepLink(DeepLinkRequest.Direct(it)) } }
    var consumedDeepLinks = 0
    private val stars = mockk<StarRepository>()
    val auth = mockk<AuthRepository>()
    private val preferences = mockk<ThemePreferenceStore>()
    private val trending = mockk<com.gitmob.app.data.repository.TrendingRepository>().apply {
        coEvery { getTrending(any(), any(), any()) } returns ApiResult.Success(
            com.gitmob.app.data.repository.TrendingPage(emptyList(), hasMore = false),
        )
    }
    private val shareLinks = mockk<com.gitmob.app.core.share.ShareLinkLauncher>(relaxUnitFun = true)
    private val networkAcceleration = mockk<com.gitmob.app.data.repository.NetworkAccelerationRepository>().apply {
        every { settings } returns MutableStateFlow(null)
        coEvery { initialize() } returns ApiResult.Success(com.gitmob.app.core.preferences.RawAccelerationSettings())
    }
    val errors = ErrorEventBus()
    val repoEvents = RepoUpdateEventBus()
    private val gistEvents = GistUpdateEventBus()
    val creations = mutableListOf<Creation>()
    data class Creation(val model: AccountViewModel, val handle: SavedStateHandle, var cleared: Boolean = false)

    init {
        val template = IssueTemplate("Editor test template", null, "Template title", "editor.yml", listOf("bug"), listOf("alpha"), listOf(
            IssueFormField.Input("version", "Version", value = "Default version"),
            IssueFormField.Textarea("logs", "Logs", value = "Default logs"),
            IssueFormField.Dropdown("platform", "Platform", options = listOf("Linux", "Windows"), defaultIndex = 0),
            IssueFormField.Checkboxes("terms", "Terms", options = listOf(IssueFormCheckboxOption("Accept"))),
        ))
        coEvery { issues.getIssues("owner", "repo", any(), any()) } returns ApiResult.Success(
            RepoIssuePage("R1", RepoPermission.ADMIN, RepoPermission.ADMIN.toCapabilities(), true, true, 0, emptyList(), false, null))
        coEvery { issues.getIssueTemplates("owner", "repo") } returns ApiResult.Success(IssueTemplateLoadResult(true, listOf(template)))
        coEvery { issues.getLabels("owner", "repo") } returns ApiResult.Success(listOf(IssueLabel("L1", "bug", "ff0000", null)))
        coEvery { issues.getMilestones("owner", "repo") } returns ApiResult.Success(listOf(IssueMilestone("M1", 1, "Milestone", "OPEN", null)))
        coEvery { issues.getAssignableUsers("owner", "repo") } returns ApiResult.Success(listOf(SimpleUser("alpha", null, null, null, "U1")))
        // Keep the API pending: navigation must show the target independently of network latency.
        coEvery { repoDetails.getRepoDetail(any(), any()) } coAnswers { awaitCancellation() }
        every { translations.configuration } returns MutableStateFlow(TranslationConfiguration())
        coEvery { gists.getGist(any()) } coAnswers {
            val id = firstArg<String>()
            ApiResult.Success(GistDetail(
                id = id, nodeId = "node_$id", url = "https://gist.github.com/owner/$id",
                description = "Deep link $id", isPublic = true, owner = GistUser("owner", null, null),
                files = emptyList(), commentCount = 0, commentsEnabled = false,
                createdAt = "2026-01-01T00:00:00Z", updatedAt = "2026-01-01T00:00:00Z",
                forkOf = null, latestVersion = "sha", viewerLogin = "alpha", isStarred = false,
                stargazerCount = 0, forkCount = 0,
            ))
        }
        coEvery { gists.getComments(any(), any()) } returns ApiResult.Success(GistCommentPage(emptyList(), null))
        coEvery { gists.getOldestVersion(any()) } returns ApiResult.Success(null)
        every { users.profileUpdatesFor(any()) } returns emptyFlow()
        every { auth.accountState } returns session.state
        coEvery { auth.switchAccount(any()) } coAnswers {
            session.replace(session.state.value.accounts, firstArg())
            ApiResult.Success(Unit)
        }
        coEvery { users.getViewerProfile() } coAnswers {
            val login = AccountContext.ensureCurrent().login!!
            ApiResult.Success(ViewerProfile(GHUser("U_$login", login, "Profile $login"), null, 1, 0,
                pinnedRepos = emptyList(), followState = FollowState(true, false, false)))
        }
        coEvery { repos.getRepos(any(), any(), any(), any()) } coAnswers {
            val login = AccountContext.ensureCurrent().login!!
            val owner = RepositoryCreateOwner("U_$login", login, "Repos $login", null, RepositoryCreateOwnerType.USER, login == "alpha")
            val items = (0..24).map { index ->
                RepoListItem("$login-repo-${index.toString().padStart(2, '0')}", login, null, null,
                    RepoVisibility.PRIVATE, false, false, true, Instant.EPOCH, Instant.EPOCH, null,
                    null, null, null, null, 0, 0, 0, emptyList(), "main")
            }
            ApiResult.Success(RepoList(items.size, items, false, null, RepositoryListOwnerContext(owner)))
        }
        coEvery { stars.getLists() } returns ApiResult.Success(emptyList())
        coEvery { stars.getViewerStarred(any()) } returns ApiResult.Success(PagedStarredRepos(0, emptyList(), false, null))
        coEvery { gists.getGists(any(), any(), any(), any(), any()) } coAnswers {
            val login = AccountContext.ensureCurrent().login!!
            val items = (0..24).map { index ->
                GistListItem("$login-$index", "$login-$index", login, "$login-gist-${index.toString().padStart(2, '0')}",
                    "https://gist.github.com/$login/$index", false, false, true, "2026-01-01T00:00:00Z",
                    "2026-01-01T00:00:00Z", 0, 0, null, 1, false)
            }
            ApiResult.Success(GistPage(items, false, null))
        }
    }

    fun creation(model: AccountViewModel) = creations.single { it.model === model }
    inline fun <reified T : AccountViewModel> model(): T = creations.last { it.model is T }.model as T

    private val factories: Map<Class<*>, (SavedStateHandle) -> AccountViewModel> = mapOf(
        com.gitmob.app.ui.library.AccountLibraryViewModel::class.java to { com.gitmob.app.ui.library.AccountLibraryViewModel(libraryRepositoryStub(), errors, session) },
        com.gitmob.app.ui.library.LibraryViewModel::class.java to { com.gitmob.app.ui.library.LibraryViewModel(libraryRepositoryStub(), errors, session) },
        RepoFileDetailViewModel::class.java to {
            RepoFileDetailViewModel(repoGit, CommonMarkRenderer(), errors, mockk(), repoEvents, session, mockk(relaxUnitFun = true))
        },
        HomeViewModel::class.java to { HomeViewModel(users, errors, repoEvents, session) },
        RepoDetailViewModel::class.java to {
            RepoDetailViewModel(repoDetails, repos, stars, mockk(), repoEvents, errors, mockk(),
                RepoTransferPendingStore(), session, libraryRepositoryStub(), mockk(), savedStateHandle = it)
        },
        RepoIssueListViewModel::class.java to { RepoIssueListViewModel(issues, errors, repoEvents, session, it) },
        RepoIssueEditorViewModel::class.java to { RepoIssueEditorViewModel(issues, errors, repoEvents, CommonMarkRenderer(), session, it) },
        ReposViewModel::class.java to { ReposViewModel(repos, repoEvents, errors, it, session) },
        StarsViewModel::class.java to { StarsViewModel(stars, repoEvents, errors, session) },
        GistViewModel::class.java to { GistViewModel(gists, errors, it, gistEvents, session) },
        SettingsViewModel::class.java to { SettingsViewModel(preferences, auth, errors, session) },
        com.gitmob.app.ui.trending.TrendingViewModel::class.java to {
            com.gitmob.app.ui.trending.TrendingViewModel(trending, shareLinks, errors, session)
        },
        NetworkAccelerationViewModel::class.java to {
            // 显式桩：relaxed mock 的 ApiResult 不是 Success/Failure，会让错误横幅拿到非法分支
            NetworkAccelerationViewModel(networkAcceleration, errors, session)
        },
        LoginViewModel::class.java to { LoginViewModel(auth, errors, session) },
        TranslationViewModel::class.java to {
            TranslationViewModel(translations, session)
        },
        GistDetailViewModel::class.java to {
            GistDetailViewModel(gists, mockk(), mockk(), errors, mockk(), mockk(), gistEvents, session, libraryRepositoryStub())
        },
        GistCreateViewModel::class.java to { GistCreateViewModel(gists, errors, gistEvents, session) },
    )

    // Hilt 2.60.1 的 ActivityCreatorEntryPoint 为包私有接口，Proxy 只用于提供该测试组件。
    val activityComponent: Any = Class.forName("dagger.hilt.android.internal.lifecycle.HiltViewModelFactory\$ActivityCreatorEntryPoint").let { entryPoint ->
        Proxy.newProxyInstance(entryPoint.classLoader, arrayOf(entryPoint, GeneratedComponent::class.java)) { _, method, _ ->
            when (method.name) {
                "getViewModelKeys" -> factories.keys.associateWith { true }
                "getViewModelComponentBuilder" -> ComponentBuilder()
                else -> error("Unexpected Hilt entry point: ${method.name}")
            }
        }
    }

    private inner class ComponentBuilder : ViewModelComponentBuilder {
        private lateinit var handle: SavedStateHandle
        override fun savedStateHandle(handle: SavedStateHandle): ViewModelComponentBuilder = apply { this.handle = handle }
        override fun viewModelLifecycle(lifecycle: ViewModelLifecycle): ViewModelComponentBuilder = this
        override fun build(): ViewModelComponent = object : ViewModelComponent, GeneratedComponent, HiltViewModelFactory.ViewModelFactoriesEntryPoint {
            override fun getHiltViewModelAssistedMap(): Map<Class<*>, Any> = emptyMap()
            override fun getHiltViewModelMap(): Map<Class<*>, Provider<ViewModel>> = factories.mapValues { (_, create) ->
                Provider {
                    create(handle).also { model ->
                        val creation = Creation(model, handle)
                        creations += creation
                        model.addCloseable { creation.cleared = true }
                    }
                }
            }
        }
    }
}
