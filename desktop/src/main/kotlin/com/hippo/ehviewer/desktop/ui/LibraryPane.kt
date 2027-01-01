package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.dao.LibraryItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class LibrarySort(val label: String) {
    LAST_READ("最近阅读"),
    ADDED("加入时间"),
    TITLE("标题"),
}

private data class RemoveLibraryRequest(
    val items: List<LibraryItem>,
    val defaultDeleteFiles: Boolean,
)

@Composable
fun LibraryPane(viewModel: MainViewModel) {
    val state = viewModel.libraryState
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(LibrarySort.ADDED) }
    var labelFilter by remember { mutableStateOf("全部") }
    var fileFilter by remember { mutableStateOf("全部") }
    var selectionMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var removeRequest by remember { mutableStateOf<RemoveLibraryRequest?>(null) }
    val labelOptions = remember(viewModel.downloadLabels) {
        (listOf("全部", "默认") + viewModel.downloadLabels).distinct()
    }

    val items = remember(
        state.items,
        state.tags,
        state.missingLocalIds,
        query,
        sort,
        labelFilter,
        fileFilter,
        viewModel.downloadLabels,
    ) {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        state.items
            .filter { item ->
                val label = item.label ?: "默认"
                val labelMatches = labelFilter == "全部" || label == labelFilter
                val fileMatches = when (fileFilter) {
                    "需补全下载" -> item.gid in state.missingLocalIds
                    "本地已有" -> item.gid !in state.missingLocalIds
                    else -> true
                }
                val textMatches = if (tokens.isEmpty()) {
                    true
                } else {
                    val tags = state.tags[item.gid].orEmpty()
                    tokens.all { token ->
                        item.title?.lowercase()?.contains(token) == true ||
                            tags.any { it.lowercase().contains(token) }
                    }
                }
                labelMatches && textMatches && fileMatches
            }
            .sortedWith(
                when (sort) {
                    LibrarySort.LAST_READ -> compareByDescending { it.lastReadTime }
                    LibrarySort.ADDED -> compareByDescending { it.addedTime }
                    LibrarySort.TITLE -> compareBy { it.title.orEmpty() }
                }
            )
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("本地库 · ${state.items.size}", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Button(onClick = viewModel::refreshLibraryTags) { Text("补全标签") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                selectionMode = !selectionMode
                if (!selectionMode) selected = emptySet()
            }) { Text(if (selectionMode) "取消批量" else "批量") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = viewModel::loadDownloads) { Text("下载任务") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = viewModel::loadLibrary) { Text("刷新") }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TagSearchField(
                viewModel = viewModel,
                value = query,
                onValueChange = { query = it },
                label = "搜索标题 / 标签（空格 AND）",
                modifier = Modifier.weight(1f),
            )
            FilterDropdown("排序", LibrarySort.entries.map { it.label }, sort.label) { value ->
                sort = LibrarySort.entries.first { it.label == value }
            }
            FilterDropdown("下载标签", labelOptions, labelFilter) { labelFilter = it }
            FilterDropdown(
                "文件状态",
                listOf("全部", "需补全下载", "本地已有"),
                fileFilter,
            ) { fileFilter = it }
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
        }
        state.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
        }
        state.tagProgress?.let { progress ->
            if (progress.total > 0) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(
                        "标签补全进度：${progress.done} / ${progress.total}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { progress.done.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        }
        state.fileScanProgress?.let { progress ->
            if (progress.total > 0) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(
                        "正在检查本地文件：${progress.done} / ${progress.total}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { progress.done.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        }
        if (selectionMode) {
            val chosen = state.items.filter { it.gid in selected }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已选 ${selected.size} 项", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { selected = items.map { it.gid }.toSet() }) { Text("全选") }
                Button(onClick = { selected = emptySet() }) { Text("清空") }
                Button(
                    enabled = chosen.isNotEmpty(),
                    onClick = { viewModel.requestLibraryLabel(chosen) },
                ) { Text("批量设标签") }
                Button(
                    enabled = chosen.isNotEmpty(),
                    onClick = { viewModel.redownloadLibraryItemsReverse(chosen) },
                ) { Text("批量反向重下") }
                Button(
                    enabled = chosen.isNotEmpty(),
                    onClick = { viewModel.completeLibraryDownloads(chosen) },
                ) { Text("批量补全下载") }
                Button(
                    enabled = chosen.isNotEmpty(),
                    onClick = { removeRequest = RemoveLibraryRequest(chosen, defaultDeleteFiles = true) },
                ) { Text("批量删除文件") }
                Button(
                    enabled = chosen.isNotEmpty(),
                    onClick = {
                        removeRequest = RemoveLibraryRequest(chosen, defaultDeleteFiles = false)
                    },
                ) { Text("批量移出库") }
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            state.loading && state.items.isEmpty() -> CenterBox { CircularProgressIndicator() }
            state.items.isEmpty() -> CenterBox {
                Text("本地库为空。下载完成、打开 ZIP/7z 归档都会进入这里。")
            }
            items.isEmpty() -> CenterBox { Text("没有匹配的条目") }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(280.dp),
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items, key = { it.gid }) { item ->
                    LibraryCard(
                        item = item,
                        tags = state.tags[item.gid].orEmpty(),
                        viewModel = viewModel,
                        selectionMode = selectionMode,
                        selected = item.gid in selected,
                        onSelect = { checked ->
                            selected = if (checked) selected + item.gid else selected - item.gid
                        },
                        onLabel = { viewModel.requestLibraryLabel(listOf(item)) },
                        onRemove = { removeRequest = RemoveLibraryRequest(listOf(item), false) },
                        onOpenDetail = { viewModel.openLibraryDetail(item) },
                    )
                }
            }
        }
    }

    removeRequest?.let { request ->
        var deleteFiles by remember(request) { mutableStateOf(request.defaultDeleteFiles) }
        AlertDialog(
            onDismissRequest = { removeRequest = null },
            title = { Text(if (deleteFiles) "删除文件" else "移出本地库") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将处理 ${request.items.size} 项条目")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = deleteFiles,
                            onCheckedChange = { deleteFiles = it },
                        )
                        Text("同时删除磁盘文件")
                    }
                    Text(
                        if (deleteFiles) {
                            "文件会被永久删除，不可恢复。归档条目会删除原归档文件。"
                        } else {
                            "只移除本地库记录，保留磁盘文件。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeLibraryItems(request.items, deleteFiles)
                    removeRequest = null
                    selected = emptySet()
                    selectionMode = false
                }) { Text(if (deleteFiles) "删除" else "移出") }
            },
            dismissButton = {
                TextButton(onClick = { removeRequest = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun LibraryCard(
    item: LibraryItem,
    tags: List<String>,
    viewModel: MainViewModel,
    selectionMode: Boolean,
    selected: Boolean,
    onSelect: (Boolean) -> Unit,
    onLabel: () -> Unit,
    onRemove: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val missingLocalImages = item.gid in viewModel.libraryState.missingLocalIds
    Card(Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !selectionMode, onClick = onOpenDetail)
                    .padding(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = onSelect)
                    Spacer(Modifier.width(4.dp))
                }
                Thumbnail(
                    url = item.thumb,
                    modifier = Modifier.size(width = 82.dp, height = 112.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.title ?: "(无标题)",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${sourceLabel(item)} · ${item.pages} 页",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "进度 ${item.lastPage + 1} / ${item.pages}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (item.ignoreDamagedPages) {
                        Text(
                            "已忽略损坏页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    Text(
                        "上次阅读 ${formatTime(item.lastReadTime)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "下载标签：${item.label ?: "默认"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = onLabel),
                    )
                    if (tags.isNotEmpty()) {
                        Text(
                            tags.take(3).joinToString(" · ") +
                                if (tags.size > 3) " +${tags.size - 3}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            "无标签缓存",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { viewModel.openLibraryItem(item) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("阅读", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (item.sourceType == LibraryItem.SOURCE_DOWNLOAD) {
                    Button(
                        onClick = {
                            if (missingLocalImages) {
                                viewModel.completeLibraryItem(item)
                            } else {
                                viewModel.redownloadLibraryItem(item)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (missingLocalImages) {
                                "补全下载"
                            } else if (viewModel.isLibraryOrigin(item)) {
                                "下载1280px"
                            } else {
                                "下载原图"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TextButton(
                    onClick = onRemove,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Text("移出库", maxLines = 1)
                }
            }
        }
    }
}

internal fun sourceLabel(item: LibraryItem): String = when (item.sourceType) {
    LibraryItem.SOURCE_ZIP -> "ZIP 归档"
    LibraryItem.SOURCE_SEVEN_ZIP -> "7z 归档"
    else -> "下载目录 · ${modeText(item.imageMode)}"
}

private fun formatTime(time: Long): String {
    if (time <= 0) return "从未"
    return DateTimeFormatter.ofPattern("MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(time))
}
