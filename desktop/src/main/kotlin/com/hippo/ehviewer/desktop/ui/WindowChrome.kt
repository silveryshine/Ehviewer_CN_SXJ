package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowState

@Composable
fun AppTitleBar(
    darkTheme: Boolean,
    windowScope: WindowScope,
    windowState: WindowState,
    onCloseRequest: () -> Unit,
) {
    val background = if (darkTheme) MaterialTheme.colorScheme.surfaceVariant else EhTealDark
    val foreground = if (darkTheme) MaterialTheme.colorScheme.onSurface else Color.White
    val maximized = windowState.placement == WindowPlacement.Maximized

    Surface(
        modifier = Modifier.fillMaxWidth().height(36.dp),
        color = background,
        contentColor = foreground,
    ) {
        Row(
            Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            windowScope.WindowDraggableArea(
                Modifier.weight(1f).fillMaxHeight(),
            ) {
                Row(
                    Modifier.fillMaxSize().padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "EhViewer Desktop",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            TitleBarButton("—", onClick = { windowState.isMinimized = true })
            TitleBarButton(
                if (maximized) "❐" else "□",
                onClick = {
                    windowState.placement = if (maximized) {
                        WindowPlacement.Floating
                    } else {
                        WindowPlacement.Maximized
                    }
                },
            )
            TitleBarButton("✕", onClick = onCloseRequest)
        }
    }
}

@Composable
private fun TitleBarButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .width(46.dp)
            .fillMaxHeight()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}
