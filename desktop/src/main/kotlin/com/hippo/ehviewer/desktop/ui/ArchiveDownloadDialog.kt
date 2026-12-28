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
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStatus
import com.hippo.ehviewer.desktop.archive.ArchiveRetry
import com.hippo.ehviewer.desktop.archive.ArchiveStorageIssue

@Composable
internal fun ArchiveStorageNotice(issue: ArchiveStorageIssue?, retry: () -> Unit, modifier: Modifier = Modifier) {
    if (issue == null) return
    Column(modifier) {
        Text(issue.message, color = MaterialTheme.colorScheme.error)
        val label = when (issue.retry) {
            ArchiveRetry.RESTORE -> "重新读取归档任务"
            ArchiveRetry.SAVE -> "重试保存"
            ArchiveRetry.CLEANUP -> "重试清理"
            null -> null
        }
        if (label != null) TextButton(onClick = retry) { Text(label) }
    }
}

@Composable
fun ArchiveDownloadDialog(viewModel: MainViewModel) {
    val dialog = viewModel.archiveDialog
    val state = dialog.state ?: return
    val issue = viewModel.archiveStorageIssue.collectAsState().value
    val globalTask = viewModel.archiveTask.takeUnless { issue?.retry == ArchiveRetry.CLEANUP }
    val task = globalTask?.takeIf(state.request::matches)
    val dismiss = { dialog.close(state.request) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("归档下载") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ArchiveStorageNotice(issue, viewModel::retryArchiveStorage)
                if (globalTask != null && task == null && !viewModel.canStartArchiveDownload) {
                    Text("其他画廊的归档任务尚未结束，请在下载页管理。")
                }
                if (state.loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("获取归档信息…")
                    }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.data?.let { data ->
                    if (viewModel.canStartArchiveDownload) {
                        if (globalTask?.status == ArchiveTaskStatus.FAILED) {
                            Text("新下载将清除失败任务的临时文件。要续传原任务，请在下载页继续。")
                        }
                        Text("原档：费用 ${data.originalCost ?: "?"} · ${data.originalSize ?: "?"}")
                        Button(
                            onClick = { dialog.start(state, true) },
                            enabled = !data.originalUrl.isNullOrEmpty(),
                        ) { Text("下载原档") }
                        Text("重采样：费用 ${data.resampleCost ?: "?"} · ${data.resampleSize ?: "?"}")
                        Button(
                            onClick = { dialog.start(state, false) },
                            enabled = !data.resampleUrl.isNullOrEmpty(),
                        ) { Text("下载重采样") }
                    }
                }
                if (task != null && task.status != ArchiveTaskStatus.DONE &&
                    task.status != ArchiveTaskStatus.CANCELLED
                ) {
                    Text(archiveTaskStatusText(task.status))
                    val progress = task.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    task.message?.let { Text(it) }
                    task.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Row {
                        if (task.status == ArchiveTaskStatus.DOWNLOADING) {
                            Button(onClick = viewModel::pauseArchiveDownload) { Text("暂停") }
                        }
                        if (task.status == ArchiveTaskStatus.PAUSED || task.status == ArchiveTaskStatus.FAILED) {
                            Button(onClick = viewModel::resumeArchiveDownload) { Text("继续") }
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = viewModel::cancelArchiveDownload) { Text("取消") }
                    }
                } else if (!viewModel.canStartArchiveDownload && issue == null && globalTask == null) {
                    Text("正在结束上一个归档任务，请稍候…")
                } else if (task?.status == ArchiveTaskStatus.CANCELLED) {
                    Text("已取消")
                } else if (task?.status == ArchiveTaskStatus.DONE) {
                    Text(task.message ?: "归档下载完成")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = dismiss) { Text("关闭") }
        },
    )
}

private fun archiveTaskStatusText(status: ArchiveTaskStatus): String = when (status) {
    ArchiveTaskStatus.DOWNLOADING -> "下载中"
    ArchiveTaskStatus.PAUSED -> "已暂停"
    ArchiveTaskStatus.EXTRACTING -> "解压中"
    ArchiveTaskStatus.FAILED -> "下载失败"
    ArchiveTaskStatus.DONE -> "完成"
    ArchiveTaskStatus.CANCELLED -> "已取消"
}
