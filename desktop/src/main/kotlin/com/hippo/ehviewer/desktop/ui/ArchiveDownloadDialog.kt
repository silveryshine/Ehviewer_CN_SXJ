package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ArchiveDownloadDialog(viewModel: MainViewModel) {
    val state = viewModel.archiveUi ?: return
    AlertDialog(
        onDismissRequest = viewModel::closeArchiveDialog,
        title = { Text("归档下载") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("获取归档信息…")
                    }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.data?.let { data ->
                    if (!state.active) {
                        Text("原档：费用 ${data.originalCost ?: "?"} · ${data.originalSize ?: "?"}")
                        Button(
                            onClick = { viewModel.startArchiveDownload(true) },
                            enabled = !data.originalUrl.isNullOrEmpty(),
                        ) { Text("下载原档") }
                        Text("重采样：费用 ${data.resampleCost ?: "?"} · ${data.resampleSize ?: "?"}")
                        Button(
                            onClick = { viewModel.startArchiveDownload(false) },
                            enabled = !data.resampleUrl.isNullOrEmpty(),
                        ) { Text("下载重采样") }
                    }
                }
                if (state.active || state.progress != null) {
                    val progress = state.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    state.message?.let { Text(it) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = viewModel::closeArchiveDialog,
                enabled = !state.active,
            ) { Text("关闭") }
        },
    )
}
