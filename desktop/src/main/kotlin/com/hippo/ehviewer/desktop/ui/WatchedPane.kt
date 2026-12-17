package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun WatchedPane(viewModel: MainViewModel) {
    val state = viewModel.watchedState
    var newTag by remember { mutableStateOf("") }
    var addWatched by remember { mutableStateOf(true) }
    var addHidden by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("订阅 · Watched", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Button(onClick = viewModel::loadWatched) { Text("刷新") }
        }
        viewModel.watchedMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
        }
        if (state.tags.isEmpty() && state.galleries.isEmpty() && state.loading) {
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(190.dp),
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth()) {
                    Text("我的 Watched 标签", style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newTag,
                            onValueChange = { newTag = it },
                            singleLine = true,
                            label = { Text("标签，如 female:xxx") },
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(6.dp))
                        Checkbox(checked = addWatched, onCheckedChange = { addWatched = it })
                        Text("关注")
                        Checkbox(checked = addHidden, onCheckedChange = { addHidden = it })
                        Text("隐藏")
                        Button(onClick = {
                            viewModel.addWatchedTag(newTag, addWatched, addHidden)
                            newTag = ""
                        }) { Text("添加") }
                    }
                    if (state.tags.isEmpty()) {
                        Text(
                            "暂无 watched 标签",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                    for (tag in state.tags) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                tag.tagName ?: "(无标签名)",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Checkbox(
                                checked = tag.watched,
                                onCheckedChange = { viewModel.updateWatchedTag(tag, it, tag.hidden) },
                            )
                            Text("关注")
                            Checkbox(
                                checked = tag.hidden,
                                onCheckedChange = { viewModel.updateWatchedTag(tag, tag.watched, it) },
                            )
                            Text("隐藏")
                            Button(onClick = { viewModel.deleteWatchedTag(tag) }) { Text("删除") }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("订阅的画廊", style = MaterialTheme.typography.titleSmall)
                }
            }
            items(state.galleries) { info ->
                GalleryCard(info) { viewModel.openDetail(info) }
            }
            if (state.nextHref != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier.fillMaxWidth().padding(8.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Button(onClick = viewModel::loadMoreWatched) { Text("加载更多") }
                    }
                }
            }
        }
    }
}
