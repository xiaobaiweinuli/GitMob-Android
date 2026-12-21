package com.gitmob.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gitmob.app.R
import com.gitmob.app.core.network.RawUrlPolicy
import androidx.compose.material3.OutlinedTextField
import com.gitmob.app.core.preferences.ProxyUrl
import com.gitmob.app.core.preferences.RawProxy
import com.gitmob.app.core.preferences.RawAccelerationSettings
import com.gitmob.app.core.preferences.RawAccelerationService
import com.gitmob.app.data.repository.AccelerationProbeResult
import com.gitmob.app.ui.common.ActionIconButton
import com.gitmob.app.ui.common.pressClickable
import com.gitmob.app.ui.library.LibraryLoading
import com.gitmob.app.ui.library.LibraryScaffold

@Composable
fun NetworkAccelerationScreen(onBack: () -> Unit, viewModel: NetworkAccelerationViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NetworkAccelerationContent(state, onBack, viewModel::initialize, viewModel::setMode,
        viewModel::select, viewModel::test, viewModel::save, viewModel::delete,
        viewModel::saveProxy, viewModel::selectProxy, viewModel::deleteProxy, viewModel::testProxies,
        viewModel::testOne, viewModel::testProxyOne)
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
    retry: () -> Unit,
    setMode: (String) -> Unit,
    select: (String) -> Unit,
    test: () -> Unit,
    save: (String?, String, String, () -> Unit) -> Unit,
    delete: (String) -> Unit,
    saveProxy: (String?, String, String, () -> Unit) -> Unit = { _, _, _, _ -> },
    selectProxy: (String) -> Unit = {},
    deleteProxy: (String) -> Unit = {},
    testProxies: () -> Unit = {},
    testOne: (String) -> Unit = {},
    testProxyOne: (String) -> Unit = {},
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
    val proxyMode = settings?.effectiveMode == RawAccelerationSettings.MODE_PROXY
    val testing = if (proxyMode) state.testingProxies else state.testing
    // settings 为 null 表示还在加载，此时不能测速；也不能直接访问 settings.allProxies
    val canTest = when {
        settings == null -> false
        proxyMode -> settings.allProxies.isNotEmpty()
        else -> settings.services.isNotEmpty()
    }
    LibraryScaffold(stringResource(R.string.acceleration_title), back, actions = {
        ActionIconButton(
            onClick = { if (proxyMode) testProxies() else test() },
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
                LibraryLoading(false, state.failed, retry) {}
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
                        onMode = setMode,
                        proxyContent = {
                            ProxySection(
                                settings = settings,
                                state = state,
                                onSelect = selectProxy,
                                onEdit = { id -> proxyEditorId = id; proxyEditorOpen = true },
                                onAdd = { proxyEditorId = null; proxyEditorOpen = true },
                                onDelete = { id -> deletingProxyId = id },
                                onTestOne = testProxyOne,
                            )
                        },
                        mirrorContent = {
                            MirrorServiceList(
                                settings = settings,
                                state = state,
                                onSelect = select,
                                onEdit = { id -> editingId = id; editorOpen = true },
                                onDelete = { id -> deletingId = id },
                                onTestOne = testOne,
                                onAdd = ::add,
                            )
                        },
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
    if (editorOpen && settings != null) ServiceEditor(
        settings.services.find { it.id == editingId }, settings.services,
        settings.enabled && settings.selectedId == editingId && editingId != null,
        state.saving, { editorOpen = false },
    ) { name, address -> save(editingId, name, address) { editorOpen = false } }
    if (proxyEditorOpen && settings != null) ProxyEditor(
        proxy = settings.allProxies.find { it.id == proxyEditorId },
        saving = state.saving,
        dismiss = { proxyEditorOpen = false },
    ) { name, url -> saveProxy(proxyEditorId, name, url) { proxyEditorOpen = false } }
    settings?.allProxies?.find { it.id == deletingProxyId }?.let { proxy ->
        AlertDialog(
            onDismissRequest = { deletingProxyId = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.acceleration_delete_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.acceleration_delete_message, proxy.name))
                    if (settings.effectiveMode == RawAccelerationSettings.MODE_PROXY &&
                        settings.selectedProxy?.id == proxy.id
                    ) {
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
                    onClick = { deleteProxy(proxy.id); deletingProxyId = null },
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
            confirmButton = { Button(shapes = ButtonDefaults.shapes(), onClick = { delete(service.id); deletingId = null },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.acceleration_delete))
            } })
    }
}

@Composable
private fun ServiceEditor(
    service: RawAccelerationService?, services: List<RawAccelerationService>, active: Boolean,
    saving: Boolean, dismiss: () -> Unit,
    save: (String, String) -> Unit,
) {
    var name by rememberSaveable(service?.id) { mutableStateOf(service?.name.orEmpty()) }
    var address by rememberSaveable(service?.id) { mutableStateOf(service?.prefix.orEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val prefix = remember(address) { RawUrlPolicy().normalizePrefix(address) }
    val nameError = name.trim().isEmpty() || name.length > 40
    val addressError = when {
        prefix == null -> R.string.acceleration_invalid_address
        services.any { it.id != service?.id && it.prefix == prefix } -> R.string.acceleration_duplicate
        else -> null
    }
    AlertDialog(onDismissRequest = { if (!saving) dismiss() }, shape = RoundedCornerShape(28.dp),
        title = {
            Text(stringResource(if (service == null) R.string.acceleration_add else R.string.acceleration_edit))
        },
        text = { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(name, { if (it.length <= 40) name = it }, modifier = Modifier.fillMaxWidth(),
                enabled = !saving, singleLine = true, shape = RoundedCornerShape(12.dp),
                label = { Text(stringResource(R.string.acceleration_name)) },
                placeholder = { Text(stringResource(R.string.acceleration_name_placeholder)) },
                isError = submitted && nameError,
                supportingText = if (submitted && nameError) { { Text(stringResource(R.string.acceleration_invalid_name)) } } else null)
            OutlinedTextField(address, { address = it }, modifier = Modifier.fillMaxWidth(),
                enabled = !saving, singleLine = true, shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                label = { Text(stringResource(R.string.acceleration_address)) },
                placeholder = { Text("https://proxy.example/") },
                isError = submitted && addressError != null,
                supportingText = if (submitted && addressError != null) { { Text(stringResource(addressError)) } } else null)
            if (active) Text(stringResource(R.string.acceleration_edit_active), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } },
        dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = dismiss, enabled = !saving) { Text(stringResource(R.string.library_cancel)) } },
        confirmButton = { Button(shapes = ButtonDefaults.shapes(), onClick = { submitted = true; if (!nameError && addressError == null) save(name.trim(), address) }, enabled = !saving) {
            if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text(stringResource(R.string.library_save))
        } })
}

/** 三种模式各一张卡片；选中哪张就展开哪张的配置。 */
@Composable
private fun ModeCards(
    settings: RawAccelerationSettings,
    saving: Boolean,
    onMode: (String) -> Unit,
    proxyContent: @Composable () -> Unit,
    mirrorContent: @Composable () -> Unit,
) {
    val mode = settings.effectiveMode
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AccelerationModeCard(
            title = stringResource(R.string.acceleration_mode_direct),
            summary = stringResource(R.string.acceleration_mode_direct_summary),
            icon = Icons.Default.Language,
            selected = mode == RawAccelerationSettings.MODE_DIRECT,
            enabled = !saving,
            onClick = { onMode(RawAccelerationSettings.MODE_DIRECT) },
        )
        AccelerationModeCard(
            title = stringResource(R.string.acceleration_mode_mirror),
            summary = stringResource(R.string.acceleration_mode_mirror_summary),
            icon = Icons.Default.Public,
            selected = mode == RawAccelerationSettings.MODE_MIRROR,
            enabled = !saving,
            onClick = { onMode(RawAccelerationSettings.MODE_MIRROR) },
        )
        AnimatedVisibility(visible = mode == RawAccelerationSettings.MODE_MIRROR) {
            Box(Modifier.padding(start = 12.dp)) { mirrorContent() }
        }
        AccelerationModeCard(
            title = stringResource(R.string.acceleration_mode_proxy),
            summary = stringResource(R.string.acceleration_mode_proxy_summary),
            icon = Icons.Default.Router,
            selected = mode == RawAccelerationSettings.MODE_PROXY,
            enabled = !saving,
            onClick = { onMode(RawAccelerationSettings.MODE_PROXY) },
        )
        AnimatedVisibility(visible = mode == RawAccelerationSettings.MODE_PROXY) {
            Box(Modifier.padding(start = 12.dp)) { proxyContent() }
        }
    }
}

/** 互斥模式卡片：选中时用主色描边 + 打勾，和 MyGitHub 的视觉一致。 */
@Composable
private fun AccelerationModeCard(
    title: String,
    summary: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth()
            // selectable 会把整张卡片变成单选目标：整块可点，无障碍也报「已选中」
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(
                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                    else MaterialTheme.colorScheme.surface,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * 镜像模式下展开：完整的服务列表都收在这里。
 * 点一行切换，右侧按钮编辑/删除，底部添加，页面别处不再重复展示。
 */
/**
 * 两种列表共用的骨架：圆角卡片 + 空态 + 行 + 底部操作按钮。
 * 镜像服务和自定义代理结构一致，只差数据来源与按钮，抽出来避免两份重复实现。
 */
@Composable
private fun EntryListSection(
    emptyTitle: String,
    emptySummary: String,
    isEmpty: Boolean,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (isEmpty) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(emptyTitle, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        emptySummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                content()
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = actions,
            )
        }
    }
}

/** 单选行：圆点 + 标题/副标题 + 延迟 + 右侧操作。镜像服务与代理共用。 */
@Composable
private fun SelectableEntryRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    result: AccelerationProbeResult?,
    pending: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 只有「圆点 + 文字」区域负责切换，右侧图标各自独立，
        // 否则整行点击会被图标的点击区域截断
        Row(
            modifier = Modifier.weight(1f)
                .pressClickable(enabled = enabled, role = Role.RadioButton, onClick = onSelect)
                .semantics { this.selected = selected }
                .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            // 地址完整显示，不省略——用户需要核对 host/port/凭据
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (pending) {
                Text(
                    text = stringResource(R.string.acceleration_testing),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                result?.let {
                    Text(
                        text = it.label(),
                        style = MaterialTheme.typography.labelSmall,
                        color = when (it) {
                            is AccelerationProbeResult.Success -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
        }
        }
        // 三个纯图标操作，不带文本
        ActionIconButton(onClick = onTest, enabled = enabled) {
            Icon(
                imageVector = Icons.Outlined.Bolt,
                contentDescription = stringResource(R.string.acceleration_test),
                modifier = Modifier.size(18.dp),
            )
        }
        ActionIconButton(onClick = onEdit, enabled = enabled) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = stringResource(R.string.acceleration_edit),
                modifier = Modifier.size(18.dp),
            )
        }
        if (onDelete != null) {
            ActionIconButton(onClick = onDelete, enabled = enabled) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.acceleration_delete),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 测速结果的可读文案。 */
@Composable
private fun AccelerationProbeResult.label(): String = when (this) {
    is AccelerationProbeResult.Success -> stringResource(R.string.acceleration_millis, millis)
    AccelerationProbeResult.Timeout -> stringResource(R.string.acceleration_timeout)
    AccelerationProbeResult.Failed -> stringResource(R.string.acceleration_failed)
}

/** 列表底部的「添加」按钮。宽度由 EntryListSection 统一撑满。 */
@Composable
private fun AddEntryButton(onClick: () -> Unit, enabled: Boolean) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
        Text(stringResource(R.string.acceleration_add), Modifier.padding(start = 6.dp))
    }
}

/**
 * 镜像模式下展开：完整的服务列表都收在这里。
 * 点一行切换，右侧按钮编辑，底部添加，页面别处不再重复展示。
 */
@Composable
private fun MirrorServiceList(
    settings: RawAccelerationSettings,
    state: NetworkAccelerationState,
    onSelect: (String) -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
    onTestOne: (String) -> Unit,
    onAdd: () -> Unit,
) {
    EntryListSection(
        emptyTitle = stringResource(R.string.acceleration_empty),
        emptySummary = stringResource(R.string.acceleration_empty_summary),
        isEmpty = settings.services.isEmpty(),
        actions = {
            AddEntryButton(onClick = onAdd, enabled = !state.saving)
        },
    ) {
        state.orderedServices.forEach { service ->
            val selected = service.id == settings.selectedId
            SelectableEntryRow(
                title = service.name,
                subtitle = service.prefix,
                selected = selected,
                result = state.results[service.id],
                pending = service.id in state.pending,
                enabled = !state.saving,
                onSelect = { if (!selected) onSelect(service.id) },
                onTest = { onTestOne(service.id) },
                onEdit = { onEdit(service.id) },
                onDelete = { onDelete(service.id) },
            )
        }
    }
}

/**
 * 自定义代理列表。支持 http / https / socks5 / socks5h，地址里可以带 `user:pass@`。
 * 点一行切换，行尾编辑/删除，底部测速与添加。
 */
@Composable
private fun ProxySection(
    settings: RawAccelerationSettings,
    state: NetworkAccelerationState,
    onSelect: (String) -> Unit,
    onEdit: (String) -> Unit,
    onAdd: () -> Unit,
    onDelete: (String) -> Unit,
    onTestOne: (String) -> Unit,
) {
    val proxies = settings.allProxies
    val selectedId = settings.selectedProxy?.id
    EntryListSection(
        emptyTitle = stringResource(R.string.acceleration_proxy_empty),
        emptySummary = stringResource(R.string.acceleration_proxy_hint),
        isEmpty = proxies.isEmpty(),
        // 批量测速统一走右上角按钮，这里只留添加
        actions = {
            AddEntryButton(onClick = onAdd, enabled = !state.saving)
        },
    ) {
        proxies.forEach { proxy ->
            val selected = proxy.id == selectedId
            SelectableEntryRow(
                title = proxy.name,
                // 密码打码，避免截图泄露
                subtitle = proxy.displayUrl,
                selected = selected,
                result = state.proxyResults[proxy.id],
                pending = proxy.id in state.proxyPending,
                enabled = !state.saving,
                onSelect = { if (!selected) onSelect(proxy.id) },
                onTest = { onTestOne(proxy.id) },
                onEdit = { onEdit(proxy.id) },
                onDelete = { onDelete(proxy.id) },
            )
        }
    }
}

@Composable
private fun ProxyEditor(
    proxy: RawProxy?,
    saving: Boolean,
    dismiss: () -> Unit,
    save: (String, String) -> Unit,
) {
    var name by rememberSaveable(proxy?.id) { mutableStateOf(proxy?.name.orEmpty()) }
    var url by rememberSaveable(proxy?.id) { mutableStateOf(proxy?.url.orEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val normalized = remember(url) { ProxyUrl.normalize(url) }
    val nameError = name.trim().length > 40
    val urlError = normalized == null
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(if (proxy == null) R.string.acceleration_add else R.string.acceleration_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    label = { Text(stringResource(R.string.acceleration_name)) },
                    placeholder = { Text("Clash / 家里") },
                    isError = submitted && nameError,
                    supportingText = if (submitted && nameError) {
                        { Text(stringResource(R.string.acceleration_invalid_name)) }
                    } else null,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    label = { Text(stringResource(R.string.acceleration_proxy_url)) },
                    placeholder = { Text("socks5h://user:pass@1.2.3.4:1080") },
                    isError = submitted && urlError,
                    supportingText = if (submitted && urlError) {
                        { Text(stringResource(R.string.acceleration_invalid_proxy)) }
                    } else null,
                )
                Text(
                    text = stringResource(R.string.acceleration_proxy_formats),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = dismiss, enabled = !saving) {
                Text(stringResource(R.string.library_cancel))
            }
        },
        confirmButton = {
            Button(
                shapes = ButtonDefaults.shapes(),
                onClick = { submitted = true; if (!nameError && !urlError) save(name.trim(), url) },
                enabled = !saving,
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.library_save))
            }
        },
    )
}
