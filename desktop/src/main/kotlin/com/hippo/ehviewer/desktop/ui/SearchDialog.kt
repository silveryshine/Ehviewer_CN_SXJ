package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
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

private val SEARCH_CATEGORIES = listOf(
    "Misc" to 0x1,
    "Doujinshi" to 0x2,
    "Manga" to 0x4,
    "Artist CG" to 0x8,
    "Game CG" to 0x10,
    "Image Set" to 0x20,
    "Cosplay" to 0x40,
    "Asian Porn" to 0x80,
    "Non-H" to 0x100,
    "Western" to 0x200,
)

@Composable
fun SearchDialog(viewModel: MainViewModel) {
    if (!viewModel.searchDialogOpen) return
    var keyword by remember { mutableStateOf("") }
    var uploaderMode by remember { mutableStateOf(false) }
    var categories by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var minRating by remember { mutableStateOf(0) }
    var pageFrom by remember { mutableStateOf("") }
    var pageTo by remember { mutableStateOf("") }
    var searchTitle by remember { mutableStateOf(true) }
    var searchTags by remember { mutableStateOf(true) }
    var searchDesc by remember { mutableStateOf(false) }
    var quickName by remember { mutableStateOf("") }
    var selectorOpen by remember { mutableStateOf(false) }

    fun params() = AdvancedSearchParams(
        keyword = keyword,
        uploaderMode = uploaderMode,
        categories = categories,
        minRating = minRating,
        pageFrom = pageFrom.toIntOrNull(),
        pageTo = pageTo.toIntOrNull(),
        searchTitle = searchTitle,
        searchTags = searchTags,
        searchDesc = searchDesc,
    )

    AlertDialog(
        onDismissRequest = viewModel::closeSearchDialog,
        title = { Text("高级搜索") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TagSearchField(
                    viewModel = viewModel,
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = "关键词 / 标签 / 上传者",
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { selectorOpen = true }) { Text("标签选择器") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = uploaderMode, onCheckedChange = { uploaderMode = it })
                    Text("按上传者搜索")
                }
                Text("分类（不选表示全部）", style = MaterialTheme.typography.bodySmall)
                for (row in SEARCH_CATEGORIES.chunked(5)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((label, value) in row) {
                            FilterChip(
                                selected = value in categories,
                                onClick = {
                                    categories = if (value in categories) categories - value else categories + value
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
                Text("搜索字段", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = searchTitle, onCheckedChange = { searchTitle = it })
                    Text("标题")
                    Checkbox(checked = searchTags, onCheckedChange = { searchTags = it })
                    Text("标签")
                    Checkbox(checked = searchDesc, onCheckedChange = { searchDesc = it })
                    Text("描述")
                }
                Text("最低评分", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (star in 0..5) {
                        FilterChip(
                            selected = minRating == star,
                            onClick = { minRating = star },
                            label = { Text(if (star == 0) "不限" else "$star★") },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pageFrom,
                        onValueChange = { pageFrom = it.filter(Char::isDigit).take(6) },
                        singleLine = true,
                        label = { Text("页数从") },
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = pageTo,
                        onValueChange = { pageTo = it.filter(Char::isDigit).take(6) },
                        singleLine = true,
                        label = { Text("页数到") },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (viewModel.quickSearches.isNotEmpty()) {
                    Text("快捷搜索", style = MaterialTheme.typography.bodySmall)
                    for (q in viewModel.quickSearches) {
                        TextButton(onClick = { viewModel.applyQuickSearch(q) }) {
                            Text(q.name ?: "(未命名)")
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = quickName,
                        onValueChange = { quickName = it },
                        singleLine = true,
                        label = { Text("保存为快捷搜索") },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = { viewModel.saveQuickSearch(quickName, params()) }) { Text("保存") }
                }
                viewModel.quickSearchMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { viewModel.advancedSearch(params()) }) { Text("搜索") }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeSearchDialog) { Text("关闭") }
        },
    )
    if (selectorOpen) {
        TagSelectorDialog(
            viewModel = viewModel,
            onDismiss = { selectorOpen = false },
            onSelect = { keyword = appendTagToken(keyword, it) },
        )
    }
}
