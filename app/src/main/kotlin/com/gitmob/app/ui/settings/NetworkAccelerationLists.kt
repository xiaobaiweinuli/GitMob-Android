package com.gitmob.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gitmob.app.R
import com.gitmob.app.core.preferences.RawAccelerationSettings
import com.gitmob.app.data.repository.AccelerationProbeResult
import com.gitmob.app.ui.common.ActionIconButton
import com.gitmob.app.ui.common.pressClickable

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
internal fun MirrorServiceList(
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
internal fun ProxySection(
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
