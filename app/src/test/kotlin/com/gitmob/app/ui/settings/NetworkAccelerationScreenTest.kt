package com.gitmob.app.ui.settings

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.gitmob.app.R
import com.gitmob.app.core.preferences.*
import com.gitmob.app.data.repository.AccelerationProbeResult
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h800dp")
class NetworkAccelerationScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val first = RawAccelerationService("a", "First", "https://one.example/")
    private val second = RawAccelerationService("b", "Second", "https://two.example/path/")
    private fun text(id: Int) = context.getString(id)

    /** 受控的页面：把回调产生的状态变化真的喂回去，否则点了没反应。 */
    private fun content(
        // settings 为 null 时页面显示加载中，所以默认给一个空配置
        initial: NetworkAccelerationState = NetworkAccelerationState(RawAccelerationSettings()),
        onSetMode: (String) -> Unit = {},
        onSelect: (String) -> Unit = {},
        onTest: () -> Unit = {},
        onSave: (String?, String, String, () -> Unit) -> Unit = { _, _, _, _ -> },
        onDelete: (String) -> Unit = {},
        onSaveProxy: (String?, String, String, () -> Unit) -> Unit = { _, _, _, _ -> },
    ): () -> NetworkAccelerationState {
        val state = mutableStateOf(initial)
        compose.setContent {
            MaterialTheme {
                NetworkAccelerationContent(
                    state = state.value,
                    back = {},
                    retry = {},
                    setMode = { mode ->
                        onSetMode(mode)
                        state.value = state.value.copy(settings = state.value.settings?.copy(mode = mode))
                    },
                    select = { id ->
                        onSelect(id)
                        state.value = state.value.copy(settings = state.value.settings?.copy(selectedId = id))
                    },
                    test = onTest,
                    save = onSave,
                    delete = onDelete,
                    saveProxy = onSaveProxy,
                )
            }
        }
        return { state.value }
    }

    @Test fun emptyStateShowsThreeModesAndOnlyLightningInToolbar() {
        content()
        // 右上角只剩测速，不再有添加按钮
        compose.onNodeWithTag("acceleration/test").assertIsNotEnabled()
        compose.onNodeWithTag("acceleration/add").assertDoesNotExist()
        // 三张模式卡片
        compose.onNodeWithText(text(R.string.acceleration_mode_direct)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.acceleration_mode_mirror)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.acceleration_mode_proxy)).performScrollTo().assertIsDisplayed()
        // 默认直连，两个配置区都没展开
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }

    @Test fun selectingProxyModeRevealsTheProxyList() {
        content()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        compose.onNodeWithText(text(R.string.acceleration_mode_proxy)).performScrollTo().performClick()
        // 空列表提示 + 添加按钮；输入框只在编辑弹窗里
        compose.onNodeWithText(text(R.string.acceleration_proxy_empty)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.acceleration_add)).assertIsDisplayed()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }

    @Test fun loadingStateDoesNotCrashTheToolbar() {
        // settings 为 null 表示还在加载；工具栏不能直接访问 settings.allProxies
        compose.setContent { MaterialTheme {
            NetworkAccelerationContent(
                state = NetworkAccelerationState(settings = null),
                back = {}, retry = {}, setMode = {},
                select = {}, test = {}, save = { _, _, _, _ -> }, delete = {},
                saveProxy = { _, _, _, _ -> }, selectProxy = {}, deleteProxy = {}, testProxies = {},
            )
        } }
        compose.onNodeWithTag("acceleration/test").assertIsNotEnabled()
    }

    @Test fun switchingToMirrorWithoutServicesStillOpensTheConfigArea() {
        // 关键回归：以前缺配置会拒绝切换，卡片点不动、展开区打不开
        val state = mutableStateOf(
            NetworkAccelerationState(RawAccelerationSettings(mode = RawAccelerationSettings.MODE_DIRECT)),
        )
        compose.setContent { MaterialTheme {
            NetworkAccelerationContent(
                state = state.value,
                back = {}, retry = {},
                setMode = { mode ->
                    state.value = state.value.copy(settings = state.value.settings?.copy(mode = mode))
                },
                select = {}, test = {}, save = { _, _, _, _ -> }, delete = {}, saveProxy = { _, _, _, _ -> },
            )
        } }
        compose.onNodeWithText(text(R.string.acceleration_mode_mirror)).performScrollTo().performClick()
        assertEquals(RawAccelerationSettings.MODE_MIRROR, state.value.settings?.mode)
        // 展开区出现「添加」入口，用户能就地补配置
        compose.onNodeWithText(text(R.string.acceleration_add)).assertIsDisplayed()
    }

    @Test fun switchingToProxyWithoutAddressStillOpensTheFields() {
        val state = mutableStateOf(
            NetworkAccelerationState(RawAccelerationSettings(mode = RawAccelerationSettings.MODE_DIRECT)),
        )
        compose.setContent { MaterialTheme {
            NetworkAccelerationContent(
                state = state.value,
                back = {}, retry = {},
                setMode = { mode ->
                    state.value = state.value.copy(settings = state.value.settings?.copy(mode = mode))
                },
                select = {}, test = {}, save = { _, _, _, _ -> }, delete = {}, saveProxy = { _, _, _, _ -> },
            )
        } }
        compose.onNodeWithText(text(R.string.acceleration_mode_proxy)).performScrollTo().performClick()
        assertEquals(RawAccelerationSettings.MODE_PROXY, state.value.settings?.mode)
        // 展开出代理列表区（空列表提示 + 添加入口）
        compose.onNodeWithText(text(R.string.acceleration_proxy_empty)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.acceleration_add)).assertIsDisplayed()
    }

    @Test fun selectingMirrorModeListsEveryServiceInlineAndSwitches() {
        val initial = NetworkAccelerationState(
            RawAccelerationSettings(
                services = listOf(first, second),
                selectedId = "a",
                enabled = true,
                mode = RawAccelerationSettings.MODE_MIRROR,
            ),
        )
        var selected: String? = null
        content(initial, onSelect = { selected = it })
        // 展开区里两个服务都在，不需要滚到页面下方
        compose.onNodeWithText("First").assertExists()
        compose.onNodeWithText("Second").assertExists()
        compose.onNodeWithText("Second").performClick()
        assertEquals("b", selected)
    }

    @Test fun emptyMirrorAreaStillOffersAdding() {
        content(
            NetworkAccelerationState(
                RawAccelerationSettings(mode = RawAccelerationSettings.MODE_MIRROR),
            ),
        )
        compose.onNodeWithText(text(R.string.acceleration_empty)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.acceleration_add)).assertIsDisplayed()
    }

    @Test fun mirrorRowShowsLatencyAndEditOpensEditor() {
        val initial = NetworkAccelerationState(
            RawAccelerationSettings(
                services = listOf(first),
                selectedId = "a",
                enabled = true,
                mode = RawAccelerationSettings.MODE_MIRROR,
            ),
            results = mapOf("a" to AccelerationProbeResult.Success(35)),
        )
        content(initial)
        compose.onNodeWithText(context.getString(R.string.acceleration_millis, 35), useUnmergedTree = true).assertExists()
        // 编辑按钮在行尾
        compose.onNodeWithContentDescription(text(R.string.acceleration_edit)).performClick()
        compose.onNodeWithText(text(R.string.library_save)).assertExists()
    }

    @Test fun editorValidatesNameAndAddressBeforeSaving() {
        var saved: Pair<String, String>? = null
        val initial = NetworkAccelerationState(
            RawAccelerationSettings(
                services = listOf(first),
                selectedId = "a",
                enabled = true,
                mode = RawAccelerationSettings.MODE_MIRROR,
            ),
        )
        content(initial, onSave = { _, name, address, done -> saved = name to address; done() })
        compose.onNodeWithContentDescription(text(R.string.acceleration_edit)).performClick()
        // 清空名称后保存应报错
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("")
        compose.onNodeWithText(text(R.string.library_save)).performClick()
        compose.onNodeWithText(text(R.string.acceleration_invalid_name)).assertExists()
        assertNull(saved)
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Renamed")
        compose.onNodeWithText(text(R.string.library_save)).performClick()
        assertEquals("Renamed" to first.prefix, saved)
    }

    @Test fun editorOffersDeleteWhichAsksForConfirmation() {
        var deleted: String? = null
        val initial = NetworkAccelerationState(
            RawAccelerationSettings(
                services = listOf(first),
                selectedId = "a",
                enabled = true,
                mode = RawAccelerationSettings.MODE_MIRROR,
            ),
        )
        content(initial, onDelete = { deleted = it })
        compose.onNodeWithContentDescription(text(R.string.acceleration_edit)).performClick()
        // 编辑弹窗标题行右侧的删除图标
        compose.onAllNodesWithContentDescription(text(R.string.acceleration_delete)).onFirst().performClick()
        // 先弹确认，不能直接删
        assertNull(deleted)
        compose.onNodeWithText(text(R.string.acceleration_delete_title)).assertExists()
        compose.onAllNodesWithText(text(R.string.acceleration_delete)).onLast().performClick()
        assertEquals("a", deleted)
    }

    @Test fun proxyListSwitchesEditsAndShowsLatency() {
        val a = RawProxy("p1", "A", "socks5h://Default:tok3n@43.138.173.223:2260")
        val b = RawProxy("p2", "B", "http://127.0.0.1:7890")
        val state = mutableStateOf(
            NetworkAccelerationState(
                RawAccelerationSettings(
                    proxies = listOf(a, b),
                    selectedProxyId = "p1",
                    mode = RawAccelerationSettings.MODE_PROXY,
                ),
                proxyResults = mapOf("p1" to AccelerationProbeResult.Success(120)),
            ),
        )
        var selected: String? = null
        var edited: String? = null
        compose.setContent { MaterialTheme {
            NetworkAccelerationContent(
                state = state.value,
                back = {}, retry = {}, setMode = {},
                select = {}, test = {}, save = { _, _, _, _ -> }, delete = {},
                saveProxy = { _, _, _, _ -> },
                selectProxy = { selected = it },
                deleteProxy = {},
                testProxies = {},
            )
        } }
        // 两条代理都在，密码已打码
        compose.onNodeWithText("A").assertExists()
        compose.onNodeWithText("B").assertExists()
        compose.onNodeWithText("socks5h://Default:***@43.138.173.223:2260").assertExists()
        // 延迟显示
        compose.onNodeWithText(context.getString(R.string.acceleration_millis, 120), useUnmergedTree = true).assertExists()
        // 点 B 切换
        compose.onNodeWithText("B").performClick()
        assertEquals("p2", selected)
        // 编辑按钮存在
        compose.onAllNodesWithContentDescription(text(R.string.acceleration_edit)).onFirst().performClick()
    }

    @Test fun proxyEditorAcceptsSocks5hUrlWithCredentials() {
        var saved: Pair<String, String>? = null
        compose.setContent { MaterialTheme {
            NetworkAccelerationContent(
                state = NetworkAccelerationState(
                    RawAccelerationSettings(mode = RawAccelerationSettings.MODE_PROXY),
                ),
                back = {}, retry = {}, setMode = {},
                select = {}, test = {}, save = { _, _, _, _ -> }, delete = {},
                saveProxy = { _, name, url, done -> saved = name to url; done() },
                selectProxy = {}, deleteProxy = {}, testProxies = {},
            )
        } }
        compose.onNodeWithText(text(R.string.acceleration_add)).performClick()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Office")
        compose.onAllNodes(hasSetTextAction())[1]
            .performTextInput("socks5h://Default:tok3n@43.138.173.223:2260")
        compose.onNodeWithText(text(R.string.library_save)).performClick()
        assertEquals("Office" to "socks5h://Default:tok3n@43.138.173.223:2260", saved)
    }

    @Test fun testingShowsSpinnerAndLightningStopsIt() {
        var clicked = false
        content(
            NetworkAccelerationState(
                RawAccelerationSettings(
                    services = listOf(first),
                    selectedId = "a",
                    enabled = true,
                    mode = RawAccelerationSettings.MODE_MIRROR,
                ),
                pending = setOf("a"),
                testing = true,
            ),
            onTest = { clicked = true },
        )
        // 测速中不显示「测试中」文字，图标变成停止
        compose.onNodeWithContentDescription(text(R.string.acceleration_stop)).performClick()
        assertTrue(clicked)
    }
}
