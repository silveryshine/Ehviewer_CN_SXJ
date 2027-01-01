package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.core.CoreSettings
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.archive.ArchiveTask
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStatus
import com.hippo.ehviewer.desktop.archive.ArchiveRetry
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class SortMode(val label: String) {
    TIME("时间"),
    TITLE("标题"),
    PROGRESS("进度"),
}

private data class RedownloadTarget(val info: DownloadInfo, val origin: Boolean)

@Composable
fun DownloadsPane(viewModel: MainViewModel) {
    val state = viewModel.downloadsState
    var query by remember { mutableStateOf("") }
    var labelFilter by remember { mutableStateOf("全部") }
    var sortMode by remember { mutableStateOf(SortMode.TIME) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showLabelManager by remember { mutableStateOf(false) }
    var redownloadTarget by remember { mutableStateOf<RedownloadTarget?>(null) }

    val labelOptions = remember(state.items, viewModel.downloadLabels) {
        (listOf("全部", "默认") + viewModel.downloadLabels).distinct()
    }
    val filtered = remember(state.items, query, labelFilter, sortMode) {
        state.items
            .filter { info ->
                val title = info.title.orEmpty()
                val matchesQuery = query.isBlank() || title.contains(query, ignoreCase = true)
                val label = info.label ?: "默认"
                val matchesLabel = labelFilter == "全部" || label == labelFilter
                matchesQuery && matchesLabel
            }
            .sortedWith(
                when (sortMode) {
                    SortMode.TIME -> compareByDescending { it.time }
                    SortMode.TITLE -> compareBy { it.title.orEmpty() }
                    SortMode.PROGRESS -> compareByDescending {
                        if (it.total > 0) it.downloaded.toFloat() / it.total else 0f
                    }
                }
            )
    }
    val active = filtered.filter { it.state != DownloadInfo.STATE_FINISH }
    val recentFinished = filtered.filter {
        it.state == DownloadInfo.STATE_FINISH &&
            it.finishTime > 0 &&
            it.finishTime >= System.currentTimeMillis() - 24L * 60 * 60 * 1000
    }.sortedByDescending { it.finishTime }.take(50)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "下载任务 · ${active.size} 未完成 · ${recentFinished.size} 最近完成",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.weight(1f))
            Button(onClick = viewModel::loadLibrary) { Text("本地库") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                chooseArchive()?.let { file -> viewModel.openArchive(file.toPath()) }
            }) { Text("打开归档") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = viewModel::loadDownloads) { Text("刷新") }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text("筛选标题") },
                modifier = Modifier.weight(1f),
            )
            FilterDropdown("标签", labelOptions, labelFilter) { labelFilter = it }
            FilterDropdown("排序", SortMode.entries.map { it.label }, sortMode.label) { value ->
                sortMode = SortMode.entries.first { it.label == value }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = viewModel::pauseAllDownloads) { Text("全部暂停") }
            Button(onClick = viewModel::resumeAllDownloads) { Text("全部继续") }
            Button(onClick = { showLabelManager = true }) { Text("管理标签") }
        }

        Text(
            "关闭窗口会隐藏到托盘并继续下载；删除只删记录，不删文件。",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))

        viewModel.downloadActionError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
        }
        val issue = viewModel.archiveStorageIssue.collectAsState().value
        ArchiveStorageNotice(issue, viewModel::retryArchiveStorage, Modifier.padding(horizontal = 16.dp))
        viewModel.archiveTask.takeUnless { issue?.retry == ArchiveRetry.CLEANUP }
            ?.takeIf { it.status != ArchiveTaskStatus.DONE && it.status != ArchiveTaskStatus.CANCELLED }
            ?.let { ArchiveTaskCard(it, viewModel) }

        when {
            state.loading && state.items.isEmpty() -> CenterBox {
                CircularProgressIndicator()
            }

            state.error != null && state.items.isEmpty() -> CenterBox {
                Text("加载失败：${state.error}")
            }

            state.items.isEmpty() -> CenterBox {
                Text("没有进行中的下载任务。已完成的画廊在“本地库”。")
            }

            active.isEmpty() && recentFinished.isEmpty() -> CenterBox {
                Text("没有进行中的下载任务。已完成的画廊在“本地库”。")
            }

            else -> LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (active.isNotEmpty()) {
                    item(key = "active-downloads-header") {
                        SectionHeader("未完成下载")
                    }
                    items(active, key = { "active-${it.gid}" }) { info ->
                        DownloadRow(
                            info,
                            viewModel,
                            viewModel.downloadResolutions[info.gid],
                            viewModel.downloadQueueOrder.indexOf(info.gid).takeIf { it >= 0 },
                        ) { target, origin -> redownloadTarget = RedownloadTarget(target, origin) }
                    }
                }
                if (recentFinished.isNotEmpty()) {
                    item(key = "recent-finished-header") {
                        SectionHeader("近期完成（最近 24 小时）")
                    }
                    items(recentFinished, key = { "finished-${it.gid}" }) { info ->
                        DownloadRow(
                            info,
                            viewModel,
                            viewModel.downloadResolutions[info.gid],
                            null,
                        ) { target, origin -> redownloadTarget = RedownloadTarget(target, origin) }
                    }
                }
            }
        }

        if (showClearConfirm) {
            AlertDialog(
                onDismissRequest = { showClearConfirm = false },
                title = { Text("清除已完成记录") },
                text = { Text("只删除下载记录，不删除已下载的文件。") },
                confirmButton = {
                    TextButton(onClick = {
                        showClearConfirm = false
                        viewModel.clearFinishedDownloads()
                    }) { Text("清除") }
                },
                dismissButton = {
                    TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
                },
            )
        }

        redownloadTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { redownloadTarget = null },
                title = { Text(if (target.origin) "下载原图" else "下载1280px") },
                text = {
                    Text(
                        "将按" +
                            (if (target.origin) "原图" else " 1280px") +
                            "重新下载。全部页面校验通过后才替换旧页，保留阅读进度和其他文件。"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        redownloadTarget = null
                        viewModel.redownload(target.info, target.origin)
                    }) { Text("重新下载") }
                },
                dismissButton = {
                    TextButton(onClick = { redownloadTarget = null }) { Text("取消") }
                },
            )
        }

        if (showLabelManager) {
            DownloadLabelManagerDialog(viewModel) { showLabelManager = false }
        }
    }
}

@Composable
fun FilterDropdown(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Button(onClick = { expanded = true }) { Text("$label: $selected") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp),
    )
}

@Composable
private fun DownloadRow(
    info: DownloadInfo,
    viewModel: MainViewModel,
    resolution: String?,
    queuePosition: Int?,
    onRedownload: (DownloadInfo, Boolean) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumbnail(
                info.thumb,
                Modifier.width(84.dp).height(112.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    info.title ?: "(untitled)",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "${stateText(info.state)} · ${info.label ?: "默认"} · ${info.downloaded}/${info.total} 页",
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    "本地：${modeText(info.imageMode, resolution)} · 分辨率：${resolution ?: "—"}" +
                        if (info.state != DownloadInfo.STATE_FINISH && info.requestedImageMode != DownloadInfo.IMAGE_MODE_UNKNOWN) {
                            " · ${if (info.replacePages) "重下" else "请求"}：${modeText(info.requestedImageMode)}"
                        } else "",
                    style = MaterialTheme.typography.labelSmall,
                )
                val progress = if (info.total > 0) {
                    (info.downloaded.toFloat() / info.total).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                )
                if (info.state == DownloadInfo.STATE_DOWNLOAD && info.speed > 0) {
                    Text(
                        "约 ${info.speed} 页/秒 · 剩余 ${info.remaining} 页",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                if (info.state == DownloadInfo.STATE_FINISH && info.finishTime > 0) {
                    Text("完成于 ${formatTime(info.finishTime)}", style = MaterialTheme.typography.labelSmall)
                } else if (info.time > 0) {
                    Text(formatTime(info.time), style = MaterialTheme.typography.labelSmall)
                }
                if (info.ignoreDamagedPages) {
                    Text(
                        "已忽略损坏页",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                if (info.state == DownloadInfo.STATE_WAIT && queuePosition != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("队列 #${queuePosition + 1}", style = MaterialTheme.typography.labelSmall)
                        Button(onClick = { viewModel.moveDownloadTop(info.gid) }) { Text("置顶") }
                        Button(onClick = { viewModel.moveDownloadUp(info.gid) }) { Text("上移") }
                        Button(onClick = { viewModel.moveDownloadDown(info.gid) }) { Text("下移") }
                        Button(onClick = { viewModel.moveDownloadBottom(info.gid) }) { Text("置底") }
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            TextButton(onClick = { viewModel.requestTaskLabel(info) }) { Text("标签") }
            Button(onClick = { viewModel.openDownloadFolder(info) }) { Text("目录") }
            Spacer(Modifier.width(6.dp))
            when (info.state) {
                DownloadInfo.STATE_DOWNLOAD -> {
                    Button(onClick = { viewModel.pauseDownload(info.gid) }) { Text("暂停") }
                }

                DownloadInfo.STATE_WAIT,
                DownloadInfo.STATE_PAUSED -> {
                    Button(onClick = { viewModel.resumeDownload(info.gid) }) { Text("继续") }
                }

                DownloadInfo.STATE_FAILED -> {
                    Button(onClick = { viewModel.resumeDownload(info.gid) }) { Text("继续") }
                    if (info.pages > 0 && info.downloaded > 0 && info.downloaded < info.pages) {
                        Spacer(Modifier.width(6.dp))
                        Button(onClick = { viewModel.ignoreDamagedPages(info) }) {
                            Text("忽略损坏页")
                        }
                    }
                }

                DownloadInfo.STATE_FINISH -> {
                    val currentOrigin = isCurrentOrigin(info.imageMode, resolution)
                    Button(onClick = { viewModel.openReader(info) }) { Text("阅读") }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = { onRedownload(info, !currentOrigin) }) {
                        Text(if (currentOrigin) "下载1280px" else "下载原图")
                    }
                }

                else -> {
                    // Imported records can have STATE_NONE or an update/new
                    // marker but no active task. Keep them actionable instead
                    // of rendering a row with no download button.
                    Button(onClick = { viewModel.resumeDownload(info.gid) }) {
                        Text("下载")
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Button(onClick = { viewModel.openDetail(info) }) { Text("详情") }
            Spacer(Modifier.width(6.dp))
            Button(onClick = { viewModel.deleteDownload(info.gid) }) { Text("删除") }
        }
    }
}

internal fun modeText(mode: Int, resolution: String? = null): String = when (mode) {
    DownloadInfo.IMAGE_MODE_MIXED -> "混合或未确认"
    DownloadInfo.IMAGE_MODE_ORIGIN -> "原图"
    DownloadInfo.IMAGE_MODE_NORMAL -> "1280px"
    else -> when {
        resolution == null -> "未知"
        isCurrentOrigin(mode, resolution) -> "原图（推断）"
        else -> "1280px（推断）"
    }
}

// A single sample cannot establish a mixed gallery's mode. Offer to unify it as original.
internal fun isCurrentOrigin(mode: Int, resolution: String? = null): Boolean =
    mode == DownloadInfo.IMAGE_MODE_ORIGIN ||
        (mode == DownloadInfo.IMAGE_MODE_UNKNOWN && (resolution?.substringBefore('×')?.toIntOrNull() ?: 0) > 1280)

@Composable
private fun ArchiveTaskCard(task: ArchiveTask, viewModel: MainViewModel) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("归档下载", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.width(8.dp))
                Text(archiveStatusLabel(task), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                if (task.status == ArchiveTaskStatus.DOWNLOADING) {
                    Button(onClick = viewModel::pauseArchiveDownload) { Text("暂停") }
                }
                if (task.status == ArchiveTaskStatus.PAUSED || task.status == ArchiveTaskStatus.FAILED) {
                    Button(onClick = viewModel::resumeArchiveDownload) { Text("继续") }
                }
                Spacer(Modifier.width(6.dp))
                Button(onClick = viewModel::cancelArchiveDownload) { Text("取消") }
            }
            Text(task.title ?: "(无标题)", maxLines = 1, overflow = TextOverflow.Ellipsis)
            val progress = task.progress
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            task.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            task.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun archiveStatusLabel(task: ArchiveTask): String = when (task.status) {
    ArchiveTaskStatus.DOWNLOADING -> "下载中"
    ArchiveTaskStatus.PAUSED -> "已暂停"
    ArchiveTaskStatus.EXTRACTING -> "解压中"
    ArchiveTaskStatus.FAILED -> "失败"
    ArchiveTaskStatus.DONE -> "完成"
    ArchiveTaskStatus.CANCELLED -> "已取消"
}

private fun chooseArchive(): File? {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.FILES_ONLY
        dialogTitle = "打开归档（ZIP / 7z）"
        fileFilter = FileNameExtensionFilter("ZIP / 7z archive (*.zip, *.7z)", "zip", "7z")
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

private fun stateText(state: Int): String = when (state) {    DownloadInfo.STATE_INVALID -> "无效"
    DownloadInfo.STATE_NONE -> "未开始"
    DownloadInfo.STATE_WAIT -> "等待中"
    DownloadInfo.STATE_DOWNLOAD -> "下载中"
    DownloadInfo.STATE_FINISH -> "已完成"
    DownloadInfo.STATE_FAILED -> "失败"
    DownloadInfo.STATE_UPDATE -> "可更新"
    DownloadInfo.GOTO_NEW -> "新版本"
    DownloadInfo.STATE_PAUSED -> "已暂停"
    else -> "未知($state)"
}

private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun formatTime(time: Long): String =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(TIME_FORMAT)

@Composable
fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
