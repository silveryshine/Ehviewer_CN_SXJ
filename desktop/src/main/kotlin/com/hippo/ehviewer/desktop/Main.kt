package com.hippo.ehviewer.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.hippo.ehviewer.desktop.ui.App

fun main() {
    DesktopBootstrap.init()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "EhViewer Desktop",
            state = rememberWindowState(size = DpSize(1200.dp, 820.dp)),
        ) {
            App()
        }
    }
}
