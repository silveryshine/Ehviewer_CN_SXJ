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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.dao.DownloadInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun DownloadsPane(viewModel: MainViewModel) {
    val state = viewModel.downloadsState
    val active = state.items.filter { it.state != DownloadInfo.STATE_FINISH }
    val finished = state.items.filter { it.state == DownloadInfo.STATE_FINISH }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("下载记录", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Button(onClick = viewModel::loadDownloads) { Text("刷新") }
        }
        Text(
            "下载引擎（Phase 2）已接入；关闭窗口会隐藏到托盘并继续下载。",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        when {
            state.loading && state.items.isEmpty() -> CenterBox {
                CircularProgressIndicator()
            }

            state.error != null && state.items.isEmpty() -> CenterBox {
                Text("加载失败：${state.error}")
            }

            state.items.isEmpty() -> CenterBox {
                Text("没有下载记录。可在详情页点“下载”，或在设置中导入 eh.export.db。")
            }

            else -> LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (active.isNotEmpty()) {
                    item { SectionHeader("下载中 · ${active.size}") }
                    items(active, key = { it.gid }) { info -> DownloadRow(info, viewModel) }
                }
                if (finished.isNotEmpty()) {
                    item { SectionHeader("已下载 · ${finished.size}") }
                    items(finished, key = { it.gid }) { info -> DownloadRow(info, viewModel) }
                }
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
private fun DownloadRow(info: DownloadInfo, viewModel: MainViewModel) {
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
                    "${stateText(info.state)} · ${info.label ?: "default"} · ${info.downloaded}/${info.total} 页",
                    style = MaterialTheme.typography.labelMedium,
                )
                if (info.time > 0) {
                    Text(formatTime(info.time), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.width(10.dp))
            when (info.state) {
                DownloadInfo.STATE_DOWNLOAD -> {
                    Button(onClick = { viewModel.pauseDownload(info.gid) }) { Text("暂停") }
                }

                DownloadInfo.STATE_WAIT -> {
                    Button(onClick = { viewModel.resumeDownload(info.gid) }) { Text("继续") }
                }

                DownloadInfo.STATE_FAILED -> {
                    Button(onClick = { viewModel.resumeDownload(info.gid) }) { Text("继续") }
                }
            }
            Spacer(Modifier.width(6.dp))
            Button(onClick = { viewModel.openDetail(info) }) { Text("详情") }
            Spacer(Modifier.width(6.dp))
            Button(onClick = { viewModel.deleteDownload(info.gid) }) { Text("删除") }
        }
    }
}

private fun stateText(state: Int): String = when (state) {
    DownloadInfo.STATE_INVALID -> "无效"
    DownloadInfo.STATE_NONE -> "未开始"
    DownloadInfo.STATE_WAIT -> "等待中"
    DownloadInfo.STATE_DOWNLOAD -> "下载中"
    DownloadInfo.STATE_FINISH -> "已完成"
    DownloadInfo.STATE_FAILED -> "失败"
    DownloadInfo.STATE_UPDATE -> "可更新"
    DownloadInfo.GOTO_NEW -> "新版本"
    else -> "未知($state)"
}

private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun formatTime(time: Long): String =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(TIME_FORMAT)

@Composable
private fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
