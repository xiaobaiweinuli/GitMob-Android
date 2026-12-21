package com.gitmob.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gitmob.app.R
import com.gitmob.app.core.preferences.RawAccelerationSettings

/** 三种模式各一张卡片；选中哪张就展开哪张的配置。 */
@Composable
internal fun ModeCards(
    settings: RawAccelerationSettings,
    saving: Boolean,
    onMode: (String) -> Unit,
    proxyContent: @Composable () -> Unit,
    mirrorContent: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AccelerationModeCard(
            title = stringResource(R.string.acceleration_mode_direct),
            summary = stringResource(R.string.acceleration_mode_direct_summary),
            icon = Icons.Default.Language,
            selected = settings.isDirectMode,
            enabled = !saving,
            onClick = { onMode(RawAccelerationSettings.MODE_DIRECT) },
        )
        AccelerationModeCard(
            title = stringResource(R.string.acceleration_mode_mirror),
            summary = stringResource(R.string.acceleration_mode_mirror_summary),
            icon = Icons.Default.Public,
            selected = settings.isMirrorMode,
            enabled = !saving,
            onClick = { onMode(RawAccelerationSettings.MODE_MIRROR) },
        )
        AnimatedVisibility(visible = settings.isMirrorMode) {
            Box(Modifier.padding(start = 12.dp)) { mirrorContent() }
        }
        AccelerationModeCard(
            title = stringResource(R.string.acceleration_mode_proxy),
            summary = stringResource(R.string.acceleration_mode_proxy_summary),
            icon = Icons.Default.Router,
            selected = settings.isProxyMode,
            enabled = !saving,
            onClick = { onMode(RawAccelerationSettings.MODE_PROXY) },
        )
        AnimatedVisibility(visible = settings.isProxyMode) {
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
