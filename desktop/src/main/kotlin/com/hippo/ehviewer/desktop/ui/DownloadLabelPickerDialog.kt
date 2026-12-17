package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val DEFAULT_LABEL_KEY = "\u0000default"
private const val MIXED_LABEL_KEY = "\u0000mixed"

@Composable
fun DownloadLabelPickerDialog(viewModel: MainViewModel) {
    val request = viewModel.labelPickerRequest ?: return
    var selectedKey by remember(request) {
        mutableStateOf(
            when {
                request.mixed -> MIXED_LABEL_KEY
                request.currentLabel == null -> DEFAULT_LABEL_KEY
                else -> request.currentLabel
            }
        )
    }
    var newLabel by remember(request) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = viewModel::closeLabelPicker,
        title = {
            Text(
                when (request.kind) {
                    LabelPickerKind.DOWNLOAD -> "选择下载标签"
                    LabelPickerKind.TASK -> "修改任务标签"
                    LabelPickerKind.LIBRARY -> "修改本地库标签"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (request.mixed) {
                    Text("当前：混合标签", style = MaterialTheme.typography.bodySmall)
                }
                LabelOption(
                    text = "默认",
                    selected = selectedKey == DEFAULT_LABEL_KEY,
                    onClick = { selectedKey = DEFAULT_LABEL_KEY },
                )
                for (label in viewModel.downloadLabels) {
                    LabelOption(
                        text = label,
                        selected = selectedKey == label,
                        onClick = { selectedKey = label },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        singleLine = true,
                        label = { Text("新建标签") },
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = {
                        val clean = newLabel.trim()
                        if (clean.isNotEmpty()) {
                            viewModel.createDownloadLabel(clean)
                            selectedKey = clean
                            newLabel = ""
                        }
                    }) { Text("创建") }
                }
                viewModel.downloadLabelMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val label = when (selectedKey) {
                        DEFAULT_LABEL_KEY -> null
                        MIXED_LABEL_KEY -> return@TextButton
                        else -> selectedKey
                    }
                    viewModel.confirmLabelPicker(label)
                },
                enabled = selectedKey != MIXED_LABEL_KEY,
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeLabelPicker) { Text("取消") }
        },
    )
}

@Composable
private fun LabelOption(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text)
    }
}
