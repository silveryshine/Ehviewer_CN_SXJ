package com.hippo.ehviewer.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.hippo.ehviewer.desktop.ui.App

private val TrayIcon = object : Painter() {
    override val intrinsicSize: Size
        get() = Size(32f, 32f)

    override fun DrawScope.onDraw() {
        drawRect(Color(0xFF2E7D32))
        drawCircle(Color.White, radius = size.minDimension / 3f)
    }
}

fun main(args: Array<String>) {
    if (!DesktopSingleInstance.acquire()) {
        showAlreadyRunningMessage()
        return
    }
    DesktopBootstrap.init(args)
    application {
        var visible by remember { mutableStateOf(true) }
        val windowState = rememberWindowState(size = DpSize(1200.dp, 820.dp))

        Tray(
            icon = TrayIcon,
            tooltip = "EhViewer Desktop",
            onAction = { visible = true },
        ) {
            Item("显示主窗口") { visible = true }
            Item("退出") {
                DesktopDownloads.close()
                exitApplication()
            }
        }

        Window(
            onCloseRequest = { visible = false },
            visible = visible,
            state = windowState,
            title = "EhViewer Desktop",
            undecorated = true,
        ) {
            CompositionLocalProvider(LocalWindowState provides windowState) {
                App(
                    windowScope = this,
                    windowState = windowState,
                    onCloseRequest = { visible = false },
                )
            }
        }
    }
}
