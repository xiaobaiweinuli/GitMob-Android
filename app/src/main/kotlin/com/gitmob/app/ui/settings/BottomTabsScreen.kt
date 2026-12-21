package com.gitmob.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gitmob.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gitmob.app.core.preferences.BottomTabPreference
import com.gitmob.app.core.preferences.BottomTabPreferenceStore
import com.gitmob.app.navigation.BottomTab
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.gitmob.app.ui.common.ActionIconButton

/** 设置 → 底部导航栏：调整顺序与显隐，设置 Tab 固定显示在最后。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomTabsScreen(
    onBack: () -> Unit,
    viewModel: BottomTabsViewModel = hiltViewModel(),
) {
    val preference by viewModel.preference.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.bottom_tabs_title)) },
                navigationIcon = {
                    ActionIconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .wrapContentWidth()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.bottom_tabs_hint, BottomTab.MIN_VISIBLE),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            item {
                SettingsSection(title = stringResource(R.string.bottom_tabs_section_tabs)) {
                    val order = preference.order
                    order.forEachIndexed { index, tab ->
                        BottomTabRow(
                            tab = tab,
                            visible = tab.id !in preference.hidden,
                            canMoveUp = index > 0,
                            canMoveDown = index < order.lastIndex,
                            onVisibleChange = { visible -> viewModel.setVisible(tab, visible) },
                            onMoveUp = { viewModel.move(tab, -1) },
                            onMoveDown = { viewModel.move(tab, 1) },
                        )
                        if (index < order.lastIndex) {
                            HorizontalDivider(modifier = Modifier.padding(start = 72.dp))
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 72.dp))
                    BottomTabRow(
                        tab = BottomTab.SETTINGS,
                        visible = true,
                        canMoveUp = false,
                        canMoveDown = false,
                        onVisibleChange = {},
                        onMoveUp = {},
                        onMoveDown = {},
                        fixed = true,
                    )
                }
            }
            item {
                TextButton(onClick = viewModel::reset, modifier = Modifier.padding(horizontal = 4.dp)) {
                    Text(stringResource(R.string.bottom_tabs_reset))
                }
            }
        }
    }
}

@Composable
private fun BottomTabRow(
    tab: BottomTab,
    visible: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    fixed: Boolean = false,
) {
    val label = stringResource(tab.labelRes)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (visible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (!fixed) {
            ActionIconButton(onClick = onMoveUp, enabled = canMoveUp) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.bottom_tabs_move_up, label),
                )
            }
            ActionIconButton(onClick = onMoveDown, enabled = canMoveDown) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.bottom_tabs_move_down, label),
                )
            }
        }
        Switch(
            checked = visible,
            onCheckedChange = onVisibleChange,
            enabled = !fixed,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@HiltViewModel
class BottomTabsViewModel @Inject constructor(
    private val store: BottomTabPreferenceStore,
) : ViewModel() {

    val preference: StateFlow<BottomTabPreference> = store.preference
        .stateIn(viewModelScope, SharingStarted.Eagerly, BottomTabPreference())

    fun setVisible(tab: BottomTab, visible: Boolean) {
        val current = preference.value
        if (!tab.customizable) return
        if (!visible && current.visible.count { it.customizable } <= BottomTab.MIN_VISIBLE) return
        val hidden = if (visible) current.hidden - tab.id else current.hidden + tab.id
        viewModelScope.launch { store.setHidden(hidden) }
    }

    fun move(tab: BottomTab, delta: Int) {
        val order = preference.value.order.toMutableList()
        val from = order.indexOf(tab)
        val to = from + delta
        if (from < 0 || to !in order.indices) return
        order.add(to, order.removeAt(from))
        viewModelScope.launch { store.setOrder(order) }
    }

    fun reset() {
        viewModelScope.launch { store.reset() }
    }
}
