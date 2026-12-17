package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun CommentEditorDialog(viewModel: MainViewModel) {
    val editor = viewModel.commentEditor ?: return
    AlertDialog(
        onDismissRequest = viewModel::closeCommentEditor,
        title = { Text("编辑评论") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = editor.text,
                    onValueChange = viewModel::updateCommentEditor,
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::saveCommentEditor) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeCommentEditor) { Text("取消") }
        },
    )
}
