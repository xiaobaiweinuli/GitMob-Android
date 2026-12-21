package com.gitmob.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gitmob.app.R

/**
 * 名称 + 地址的通用编辑弹窗。镜像服务与代理共用：
 * 两者的表单结构一致，只有校验规则、占位符和提示文案不同。
 *
 * @param initial 编辑时传入原值，新增时传 null
 * @param validateAddress 返回错误文案资源 id，null 表示合法
 * @param notice 可选的额外提示（如「此服务正在使用」）
 */
@Composable
internal fun NameUrlEditor(
    initial: Pair<String, String>?,
    addressLabel: Int,
    addressPlaceholder: String,
    validateAddress: (String) -> Int?,
    saving: Boolean,
    dismiss: () -> Unit,
    save: (String, String) -> Unit,
    notice: Int? = null,
    requireName: Boolean = true,
) {
    var name by rememberSaveable(initial) { mutableStateOf(initial?.first.orEmpty()) }
    var address by rememberSaveable(initial) { mutableStateOf(initial?.second.orEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val addressError = remember(address) { validateAddress(address) }
    val nameError = (requireName && name.trim().isEmpty()) || name.length > 40

    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(if (initial == null) R.string.acceleration_add else R.string.acceleration_edit)) },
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
                    placeholder = { Text(stringResource(R.string.acceleration_name_placeholder)) },
                    isError = submitted && nameError,
                    supportingText = if (submitted && nameError) {
                        { Text(stringResource(R.string.acceleration_invalid_name)) }
                    } else null,
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    label = { Text(stringResource(addressLabel)) },
                    placeholder = { Text(addressPlaceholder) },
                    isError = submitted && addressError != null,
                    supportingText = if (submitted && addressError != null) {
                        { Text(stringResource(addressError)) }
                    } else null,
                )
                notice?.let {
                    Text(
                        stringResource(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
                onClick = {
                    submitted = true
                    if (!nameError && addressError == null) save(name.trim(), address)
                },
                enabled = !saving,
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.library_save))
            }
        },
    )
}

