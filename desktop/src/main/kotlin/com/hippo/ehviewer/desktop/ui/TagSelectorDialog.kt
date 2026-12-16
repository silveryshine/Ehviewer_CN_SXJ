package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.client.data.Tag

@Composable
fun TagSelectorDialog(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val ready = viewModel.tagDatabaseReady
    val version = viewModel.tagDatabaseVersion
    val tags = remember(ready, version) { viewModel.allTags() }
    val namespaces = remember(tags) {
        val preferred = listOf(
            "artist", "character", "female", "male", "group", "parody",
            "language", "misc", "mixed", "other", "reclass", "cosplayer",
            "location", "rows",
        )
        val present = tags.map(::tagNamespace).toSet()
        (preferred + present).distinct().filter { it in present }
    }
    var namespace by remember { mutableStateOf("artist") }
    var filter by remember { mutableStateOf("") }
    val filtered = remember(tags, namespace, filter) {
        val query = filter.trim().lowercase()
        tags.asSequence()
            .filter { tagNamespace(it) == namespace }
            .filter {
                query.isEmpty() ||
                    it.english.lowercase().contains(query) ||
                    it.chinese.lowercase().contains(query)
            }
            .take(300)
            .toList()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("标签选择器") },
        text = {
            if (!ready || tags.isEmpty()) {
                Text("标签库尚未加载，请先在设置中更新标签翻译")
            } else {
                Row(
                    Modifier.height(390.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LazyColumn(Modifier.width(112.dp)) {
                        items(namespaces) { ns ->
                            TextButton(
                                onClick = { namespace = ns },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    namespaceLabel(ns),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = if (ns == namespace) {
                                        MaterialTheme.typography.labelLarge
                                    } else {
                                        MaterialTheme.typography.labelMedium
                                    },
                                )
                            }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            singleLine = true,
                            label = { Text("筛选标签") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LazyColumn(Modifier.weight(1f).padding(top = 4.dp)) {
                            items(filtered) { tag ->
                                TextButton(
                                    onClick = {
                                        onSelect(tag.english)
                                        onDismiss()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column {
                                        Text(
                                            tag.chinese,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            tag.english,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

private fun tagNamespace(tag: Tag): String =
    if (tag.english.contains(':')) tag.english.substringBefore(':') else "misc"

internal fun appendTagToken(query: String, token: String): String {
    val tokens = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.any { it.equals(token, ignoreCase = true) }) {
        return tokens.joinToString(" ")
    }
    return (tokens + token).joinToString(" ")
}

private fun namespaceLabel(namespace: String): String = when (namespace) {
    "artist" -> "作者"
    "character" -> "角色"
    "female" -> "女性"
    "male" -> "男性"
    "group" -> "社团"
    "parody" -> "原作"
    "language" -> "语言"
    "misc" -> "其他"
    "mixed" -> "混合"
    "other" -> "其他2"
    "reclass" -> "重新分类"
    "cosplayer" -> "Cosplay"
    "location" -> "地点"
    "rows" -> "行"
    else -> namespace
}
