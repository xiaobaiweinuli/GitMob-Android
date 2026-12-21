package com.gitmob.app.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gitmob.app.R

/**
 * 首次进入时提示一次：GitHub 链接还没归给 GitMob。
 * 域名归属是 system-only 写入接口，应用只能把用户送到系统的「打开支持的链接」页。
 *
 * 状态由 StartupViewModel 提供（和主题、底部栏一致），这里不自己取 ViewModel。
 */
@Composable
internal fun LinkHandlingPrompt(
    enabled: Boolean,
    dismissedForever: Boolean,
    onDismissForever: () -> Unit,
) {
    val context = LocalContext.current
    // 系统状态在组合时读一次；用户在设置里拨完开关回来后由重组重新读取。
    var approved by rememberSaveable { mutableStateOf(context.allLinksApproved()) }
    var handled by rememberSaveable { mutableStateOf(false) }
    var neverAsk by rememberSaveable { mutableStateOf(false) }
    if (!enabled || approved || dismissedForever || handled) return

    AlertDialog(
        onDismissRequest = { handled = true },
        title = { Text(stringResource(R.string.link_prompt_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.link_prompt_message), style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = stringResource(R.string.link_prompt_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.clickable { neverAsk = !neverAsk },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = neverAsk, onCheckedChange = null)
                    Text(stringResource(R.string.link_prompt_never), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    handled = true
                    if (neverAsk) onDismissForever()
                    context.openSupportedLinkSettings()
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.link_prompt_open_settings)) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    handled = true
                    if (neverAsk) onDismissForever()
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.link_prompt_later)) }
        },
    )
}
