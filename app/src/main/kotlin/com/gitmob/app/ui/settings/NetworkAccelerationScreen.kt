package com.gitmob.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gitmob.app.R
import com.gitmob.app.core.network.RawUrlPolicy
import com.gitmob.app.core.preferences.ProxyUrl
import com.gitmob.app.core.preferences.RawAccelerationSettings
import com.gitmob.app.ui.common.ActionIconButton
import com.gitmob.app.ui.library.LibraryLoading
import com.gitmob.app.ui.library.LibraryScaffold

/**
 * 网络加速页的全部动作。收敛成一个接口而不是 14 个 lambda 参数：
 * 新增功能时不必再改函数签名，测试里也只需实现关心的方法。
 */
internal interface AccelerationActions {
    fun retry()
    fun setMode(mode: String)
    /** 选中镜像服务。 */
    fun select(id: String)
    /** 批量测速镜像服务。 */
    fun test()
    /** 单条镜像服务测速。 */
    fun testOne(id: String)
    fun save(id: String?, name: String, address: String, done: () -> Unit)
    fun delete(id: String)

    fun selectProxy(id: String)
    /** 批量测速代理。 */
    fun testProxies()
    /** 单条代理测速。 */
    fun testProxyOne(id: String)
    fun saveProxy(id: String?, name: String, url: String, done: () -> Unit)
    fun deleteProxy(id: String)

    /** 空实现：测试里只覆写关心的方法。 */
    object Noop : AccelerationActions {
        override fun retry() = Unit
        override fun setMode(mode: String) = Unit
        override fun select(id: String) = Unit
        override fun test() = Unit
        override fun testOne(id: String) = Unit
        override fun save(id: String?, name: String, address: String, done: () -> Unit) = done()
        override fun delete(id: String) = Unit
        override fun selectProxy(id: String) = Unit
        override fun testProxies() = Unit
        override fun testProxyOne(id: String) = Unit
        override fun saveProxy(id: String?, name: String, url: String, done: () -> Unit) = done()
        override fun deleteProxy(id: String) = Unit
    }
}

/** 把 ViewModel 适配成 [AccelerationActions]。 */
internal fun NetworkAccelerationViewModel.asActions(): AccelerationActions = object : AccelerationActions {
    override fun retry() = initialize()
    override fun setMode(mode: String) = this@asActions.setMode(mode)
    override fun select(id: String) = this@asActions.select(id)
    override fun test() = this@asActions.test()
    override fun testOne(id: String) = this@asActions.testOne(id)
    override fun save(id: String?, name: String, address: String, done: () -> Unit) =
        this@asActions.save(id, name, address, done)
    override fun delete(id: String) = this@asActions.delete(id)
    override fun selectProxy(id: String) = this@asActions.selectProxy(id)
    override fun testProxies() = this@asActions.testProxies()
    override fun testProxyOne(id: String) = this@asActions.testProxyOne(id)
    override fun saveProxy(id: String?, name: String, url: String, done: () -> Unit) =
        this@asActions.saveProxy(id, name, url, done)
    override fun deleteProxy(id: String) = this@asActions.deleteProxy(id)
}

@Composable
fun NetworkAccelerationScreen(onBack: () -> Unit, viewModel: NetworkAccelerationViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = remember(viewModel) { viewModel.asActions() }
    NetworkAccelerationContent(state, onBack, actions)
}

@Composable
internal fun AdvancedNetworkAccelerationEntry(onClick: () -> Unit, viewModel: NetworkAccelerationViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings = state.settings
    // 摘要要跟着当前真正生效的模式走，不能只看镜像服务
    val fallback = stringResource(R.string.acceleration_disabled)
    val direct = stringResource(R.string.acceleration_mode_direct)
    val summary = accelerationEntrySummary(settings, fallback, direct)
    SettingsSection(stringResource(R.string.acceleration_network)) {
        SettingsNavigationRow(
            title = stringResource(R.string.acceleration_title),
            summary = summary,
            icon = Icons.Default.Language,
            onClick = onClick,
        )
    }
}

/**
 * 设置页入口的摘要文案：按当前真正生效的模式给出。
 *
 * 只看 enabled + selectedId 会漏掉代理模式 —— 选了代理却显示镜像服务名或「未启用」。
 */
internal fun accelerationEntrySummary(
    settings: RawAccelerationSettings?,
    fallback: String,
    direct: String,
): String = when (settings?.effectiveMode) {
    RawAccelerationSettings.MODE_MIRROR -> settings.selectedService?.name ?: fallback
    RawAccelerationSettings.MODE_PROXY -> settings.selectedProxy?.name ?: fallback
    else -> direct
}

@Composable
internal fun NetworkAccelerationContent(
    state: NetworkAccelerationState,
    back: () -> Unit,
    actions: AccelerationActions = AccelerationActions.Noop,
) {
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var proxyEditorOpen by rememberSaveable { mutableStateOf(false) }
    var proxyEditorId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingProxyId by rememberSaveable { mutableStateOf<String?>(null) }
    val settings = state.settings
    fun add() { editingId = null; editorOpen = true }
    // 批量测速按钮跟着当前模式走：镜像测服务，代理测代理
    val proxyMode = settings?.isProxyMode == true
    val testing = if (proxyMode) state.testingProxies else state.testing
    // settings 为 null 表示还在加载，此时不能测速；也不能直接访问 settings.allProxies
    val canTest = when {
        settings == null -> false
        proxyMode -> settings.allProxies.isNotEmpty()
        else -> settings.services.isNotEmpty()
    }
    LibraryScaffold(stringResource(R.string.acceleration_title), back, actions = {
        ActionIconButton(
            onClick = { if (proxyMode) actions.testProxies() else actions.test() },
            enabled = canTest && !state.saving,
            modifier = Modifier.testTag("acceleration/test"),
        ) {
            Icon(
                imageVector = Icons.Outlined.Bolt,
                contentDescription = stringResource(
                    if (testing) R.string.acceleration_stop else R.string.acceleration_test,
                ),
                tint = if (testing) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).selectableGroup(), contentPadding = PaddingValues(16.dp)) {
            if (settings == null) item {
                LibraryLoading(false, state.failed, actions::retry) {}
            } else {
                item {
                    Text(
                        text = stringResource(R.string.acceleration_mode_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                    ModeCards(
                        settings = settings,
                        saving = state.saving,
                        onMode = actions::setMode,
                        proxyContent = {
                            ProxySection(
                                settings = settings,
                                state = state,
                                onSelect = actions::selectProxy,
                                onEdit = { id -> proxyEditorId = id; proxyEditorOpen = true },
                                onAdd = { proxyEditorId = null; proxyEditorOpen = true },
                                onDelete = { id -> deletingProxyId = id },
                                onTestOne = actions::testProxyOne,
                            )
                        },
                        mirrorContent = {
                            MirrorServiceList(
                                settings = settings,
                                state = state,
                                onSelect = actions::select,
                                onEdit = { id -> editingId = id; editorOpen = true },
                                onDelete = { id -> deletingId = id },
                                onTestOne = actions::testOne,
                                onAdd = ::add,
                            )
                        },
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
    if (editorOpen && settings != null) {
        val editing = settings.services.find { it.id == editingId }
        val others = settings.services.filter { it.id != editingId }
        val policy = RawUrlPolicy()
        NameUrlEditor(
            initial = editing?.let { it.name to it.prefix },
            addressLabel = R.string.acceleration_address,
            addressPlaceholder = "https://proxy.example/",
            validateAddress = { raw ->
                when {
                    policy.normalizePrefix(raw) == null -> R.string.acceleration_invalid_address
                    // 同一前缀只允许一条
                    others.any { policy.normalizePrefix(raw) == it.prefix } -> R.string.acceleration_duplicate
                    else -> null
                }
            },
            saving = state.saving,
            dismiss = { editorOpen = false },
            notice = if (settings.enabled && settings.selectedId == editingId) R.string.acceleration_edit_active else null,
            save = { name, address -> actions.save(editingId, name, address) { editorOpen = false } },
        )
    }
    if (proxyEditorOpen && settings != null) {
        val editing = settings.allProxies.find { it.id == proxyEditorId }
        val others = settings.allProxies.filter { it.id != proxyEditorId }
        NameUrlEditor(
            initial = editing?.let { it.name to it.url },
            addressLabel = R.string.acceleration_proxy_url,
            addressPlaceholder = "socks5h://user:pass@1.2.3.4:1080",
            validateAddress = { raw ->
                val normalized = ProxyUrl.normalize(raw)
                when {
                    normalized == null -> R.string.acceleration_invalid_proxy
                    others.any { it.url == normalized } -> R.string.acceleration_duplicate
                    else -> null
                }
            },
            saving = state.saving,
            dismiss = { proxyEditorOpen = false },
            // 名称留空时用 host 兜底，代理不必强制填名
            requireName = false,
            save = { name, url -> actions.saveProxy(proxyEditorId, name, url) { proxyEditorOpen = false } },
        )
    }
    settings?.allProxies?.find { it.id == deletingProxyId }?.let { proxy ->
        AlertDialog(
            onDismissRequest = { deletingProxyId = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.acceleration_delete_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.acceleration_delete_message, proxy.name))
                    if (settings.isProxyMode && settings.selectedProxy?.id == proxy.id) {
                        Text(
                            stringResource(R.string.acceleration_delete_active),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { deletingProxyId = null }) {
                    Text(stringResource(R.string.library_cancel))
                }
            },
            confirmButton = {
                Button(
                    shapes = ButtonDefaults.shapes(),
                    onClick = { actions.deleteProxy(proxy.id); deletingProxyId = null },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.acceleration_delete)) }
            },
        )
    }
    settings?.services?.find { it.id == deletingId }?.let { service ->
        AlertDialog(onDismissRequest = { deletingId = null }, shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.acceleration_delete_title)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.acceleration_delete_message, service.name))
                if (settings.enabled && settings.selectedId == service.id) Text(stringResource(R.string.acceleration_delete_active),
                    color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { deletingId = null }) { Text(stringResource(R.string.library_cancel)) } },
            confirmButton = { Button(shapes = ButtonDefaults.shapes(), onClick = { actions.delete(service.id); deletingId = null },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.acceleration_delete))
            } })
    }
}
