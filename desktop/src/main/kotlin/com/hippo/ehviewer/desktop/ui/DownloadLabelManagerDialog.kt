package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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

@Composable
fun DownloadLabelManagerDialog(viewModel: MainViewModel, onDismiss: () -> Unit) {
    val items = viewModel.downloadsState.items
    val defaultCount = items.count { it.label == null }
    var newLabel by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("下载标签管理") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text("默认（$defaultCount）", style = MaterialTheme.typography.bodyMedium)
                for (label in viewModel.downloadLabels) {
                    val count = items.count { it.label == label }
                    if (renameTarget == label) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = renameText,
                                onValueChange = { renameText = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(6.dp))
                            Button(onClick = {
                                viewModel.renameDownloadLabel(label, renameText)
                                renameTarget = null
                            }) { Text("保存") }
                            TextButton(onClick = { renameTarget = null }) { Text("取消") }
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("$label（$count）", modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                renameTarget = label
                                renameText = label
                            }) { Text("改名") }
                            TextButton(onClick = { deleteTarget = label }) { Text("删除") }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        singleLine = true,
                        label = { Text("新建标签") },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = {
                        viewModel.createDownloadLabel(newLabel)
                        newLabel = ""
                    }) { Text("添加") }
                }
                viewModel.downloadLabelMessage?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )

    deleteTarget?.let { label ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除标签") },
            text = { Text("标签“$label”下的任务会回到“默认”，文件不会删除。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteDownloadLabel(label)
                    deleteTarget = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}
