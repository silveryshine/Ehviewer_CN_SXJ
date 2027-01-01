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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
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

@Composable
fun LibraryDetailPane(viewModel: MainViewModel, gid: Long) {
    val item = viewModel.libraryDetailItem
    var showRemove by remember { mutableStateOf(false) }

    if (item == null || item.gid != gid) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("未找到本地库条目")
        }
        return
    }

    val tags = viewModel.libraryState.tags[gid].orEmpty()
    val downloadSource = item.sourceType == LibraryItem.SOURCE_DOWNLOAD
    val missingLocalImages = gid in viewModel.libraryState.missingLocalIds

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = viewModel::backFromLibraryDetail) { Text("← 返回") }
            Spacer(Modifier.weight(1f))
        }

        viewModel.libraryDetailError?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        Text(
            item.title ?: "(无标题)",
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "${sourceLabel(item)} · ${item.pages} 页 · ${item.uploader ?: "unknown"}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(
            modifier = Modifier.fillMaxWidth().height(300.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            if (!item.thumb.isNullOrBlank()) {
                Thumbnail(
                    item.thumb,
                    Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("无封面", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { viewModel.openLibraryItem(item) }) { Text("阅读") }
            if (downloadSource) {
                if (missingLocalImages) {
                    Button(onClick = { viewModel.completeLibraryItem(item) }) {
                        Text("补全下载")
                    }
                } else {
                    Button(onClick = { viewModel.redownloadLibraryItem(item) }) {
                        Text(if (viewModel.isLibraryOrigin(item)) "下载1280px" else "下载原图")
                    }
                }
                if (item.ignoreDamagedPages) {
                    TextButton(onClick = { viewModel.setIgnoreDamagedPages(item.gid, false) }) {
                        Text("取消忽略损坏页")
                    }
                } else if (missingLocalImages) {
                    TextButton(onClick = { viewModel.setIgnoreDamagedPages(item.gid, true) }) {
                        Text("忽略损坏页")
                    }
                }
            }
            TextButton(onClick = { viewModel.requestLibraryLabel(listOf(item)) }) { Text("修改标签") }
            TextButton(onClick = { showRemove = true }) { Text("移出库") }
        }
        if (downloadSource) {
            Text(
                if (item.ignoreDamagedPages) {
                    "已忽略损坏页：补全下载和批量补全会跳过此画本；现有图片仍可阅读。"
                } else if (missingLocalImages) {
                    "此条目存在缺页或页数未知；补全下载会按设置中的默认下载分辨率只补缺失页面，不覆盖已有图片。"
                } else {
                    "新页全部下载并校验通过后才替换旧页，保留阅读进度和其他文件。混合档重下时统一下载原图。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!item.token.isNullOrBlank()) {
            TextButton(onClick = { viewModel.openOnlineDetailFromLibrary(item) }) {
                Text("查看在线详情")
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("本地信息", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text("来源：${sourceLabel(item)}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "阅读进度：${item.lastPage + 1} / ${item.pages}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "上次阅读：${formatLibraryTime(item.lastReadTime)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "下载标签：${item.label ?: "默认"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!item.sourcePath.isNullOrBlank()) {
                    Text(
                        "路径：${item.sourcePath}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("画廊标签", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                if (tags.isEmpty()) {
                    Text("无标签缓存（可在本地库点“补全标签”）", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        tags.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }

    if (showRemove) {
        var deleteFiles by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showRemove = false },
            title = { Text("移出本地库") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将处理 1 项条目")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteFiles, onCheckedChange = { deleteFiles = it })
                        Text("同时删除磁盘文件")
                    }
                    Text(
                        if (deleteFiles) "文件会被永久删除，不可恢复。" else "只移除库记录，保留磁盘文件。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeLibraryItems(listOf(item), deleteFiles)
                    showRemove = false
                    viewModel.backFromLibraryDetail()
                }) { Text(if (deleteFiles) "删除" else "移出") }
            },
            dismissButton = {
                TextButton(onClick = { showRemove = false }) { Text("取消") }
            },
        )
    }
}

private fun formatLibraryTime(time: Long): String {
    if (time <= 0) return "从未"
    return DateTimeFormatter.ofPattern("MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(time))
}
