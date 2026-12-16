package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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

@Composable
fun LibraryPane(viewModel: MainViewModel) {
    val state = viewModel.libraryState
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(LibrarySort.LAST_READ) }
    var selectionMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var redownloadTargets by remember { mutableStateOf<List<LibraryItem>?>(null) }

    val items = remember(state.items, query, sort) {
        state.items
            .filter { it.title?.contains(query, ignoreCase = true) == true || query.isBlank() }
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
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text("搜索标题") },
                modifier = Modifier.weight(1f),
            )
            FilterDropdown("排序", LibrarySort.entries.map { it.label }, sort.label) { value ->
                sort = LibrarySort.entries.first { it.label == value }
            }
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
        }
        state.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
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
                    onClick = { redownloadTargets = chosen },
                ) { Text("批量重下") }
                Button(
                    enabled = chosen.isNotEmpty(),
                    onClick = {
                        viewModel.removeLibraryItems(chosen)
                        selected = emptySet()
                        selectionMode = false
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
                        viewModel = viewModel,
                        selectionMode = selectionMode,
                        selected = item.gid in selected,
                        onSelect = { checked ->
                            selected = if (checked) selected + item.gid else selected - item.gid
                        },
                        onRedownload = { redownloadTargets = listOf(item) },
                    )
                }
            }
        }
    }

    redownloadTargets?.let { targets ->
        AlertDialog(
            onDismissRequest = { redownloadTargets = null },
            title = { Text("重下 ${targets.size} 项") },
            text = { Text("选择下载分辨率。归档条目会被跳过。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.redownloadLibraryItems(targets, false)
                    redownloadTargets = null
                }) { Text("1280") }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.redownloadLibraryItems(targets, true)
                    redownloadTargets = null
                }) { Text("原图") }
            },
        )
    }
}

@Composable
private fun LibraryCard(
    item: LibraryItem,
    viewModel: MainViewModel,
    selectionMode: Boolean,
    selected: Boolean,
    onSelect: (Boolean) -> Unit,
    onRedownload: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.Top) {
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
                Text(
                    "上次阅读 ${formatTime(item.lastReadTime)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { viewModel.openLibraryItem(item) }) { Text("阅读") }
                    if (item.sourceType == LibraryItem.SOURCE_DOWNLOAD) {
                        Button(onClick = onRedownload) { Text("重下") }
                    }
                    Button(onClick = { viewModel.removeLibraryItem(item) }) { Text("移出库") }
                }
            }
        }
    }
}

private fun sourceLabel(item: LibraryItem): String = when (item.sourceType) {
    LibraryItem.SOURCE_ZIP -> "ZIP 归档"
    LibraryItem.SOURCE_SEVEN_ZIP -> "7z 归档"
    else -> "下载目录"
}

private fun formatTime(time: Long): String {
    if (time <= 0) return "从未"
    return DateTimeFormatter.ofPattern("MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(time))
}
