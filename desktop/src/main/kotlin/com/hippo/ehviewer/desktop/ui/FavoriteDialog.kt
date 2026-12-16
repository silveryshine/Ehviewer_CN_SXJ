package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun FavoriteDialog(viewModel: MainViewModel) {
    val state = viewModel.favoriteDialog ?: return
    var expanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = viewModel::closeFavoriteDialog,
        title = { Text(if (state.favorited) "编辑收藏" else "加入收藏") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.loading) {
                    CircularProgressIndicator()
                }
                Text("收藏分类", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                Box {
                    Button(
                        onClick = { expanded = true },
                        enabled = !state.loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(state.categories.getOrElse(state.selectedSlot) { "收藏夹 ${state.selectedSlot + 1}" })
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        state.categories.forEachIndexed { index, name ->
                            DropdownMenuItem(
                                text = { Text("${index + 1}. $name") },
                                onClick = {
                                    viewModel.updateFavoriteSlot(index)
                                    expanded = false
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = state.note,
                    onValueChange = viewModel::updateFavoriteNote,
                    label = { Text("备注（最多 250 字）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.favorited) {
                    Button(
                        onClick = viewModel::removeFavorite,
                        modifier = Modifier.width(160.dp),
                    ) { Text("取消收藏") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = viewModel::saveFavorite,
                enabled = !state.loading,
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeFavoriteDialog) { Text("关闭") }
        },
    )
}
