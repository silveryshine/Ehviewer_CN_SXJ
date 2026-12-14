package com.hippo.ehviewer.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

fun main() {
    DesktopBootstrap.init()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "EhViewer Desktop (Phase 1)",
        ) {
            MaterialTheme {
                Surface {
                    Column(Modifier.padding(24.dp)) {
                        Text("EhViewer Desktop")
                        Text("Phase 1：平台底座已装配（Settings / Cookie / Storage / HTTP）")
                    }
                }
            }
        }
    }
}
