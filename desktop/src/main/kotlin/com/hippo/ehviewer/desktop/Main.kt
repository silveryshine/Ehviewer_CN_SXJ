package com.hippo.ehviewer.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.hippo.ehviewer.desktop.ui.App
import java.awt.Color
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage

private fun trayImage(): BufferedImage {
    val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
    val g = image.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0x2E, 0x7D, 0x32)
        g.fillRect(0, 0, 32, 32)
        g.color = Color.WHITE
        val radius = 32f / 3f
        g.fillOval((16f - radius).toInt(), (16f - radius).toInt(), (radius * 2f).toInt(), (radius * 2f).toInt())
    } finally {
        g.dispose()
    }
    return image
}

private fun trayMenuFont(): Font {
    val sample = "显示主窗口退出"
    val available = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames
    val preferred = listOf(
        "Microsoft YaHei UI",
        "Microsoft YaHei",
        "Noto Sans SC",
        "SimSun",
        "Microsoft JhengHei UI",
    )
    for (name in preferred) {
        if (name in available) {
            val font = Font(name, Font.PLAIN, 12)
            if (font.canDisplayUpTo(sample) == -1) {
                return font
            }
        }
    }
    for (name in available) {
        val font = Font(name, Font.PLAIN, 12)
        if (font.canDisplayUpTo(sample) == -1) {
            return font
        }
    }
    return Font(Font.DIALOG, Font.PLAIN, 12)
}

@androidx.compose.runtime.Composable
private fun DesktopTray(onShow: () -> Unit, onExit: () -> Unit) {
    if (!SystemTray.isSupported()) return
    val show = rememberUpdatedState(onShow)
    val exit = rememberUpdatedState(onExit)
    DisposableEffect(Unit) {
        val font = trayMenuFont()
        val popup = PopupMenu().apply {
            this.font = font
            add(MenuItem("显示主窗口").apply {
                this.font = font
                addActionListener { show.value() }
            })
            add(MenuItem("退出").apply {
                this.font = font
                addActionListener { exit.value() }
            })
        }
        val icon = TrayIcon(trayImage(), "EhViewer Desktop", popup).apply {
            isImageAutoSize = true
            addActionListener { show.value() }
        }
        val added = runCatching { SystemTray.getSystemTray().add(icon) }.isSuccess
        onDispose {
            if (added) {
                SystemTray.getSystemTray().remove(icon)
            }
        }
    }
}

fun main(args: Array<String>) {
    val instance = DesktopSingleInstance.acquire()
    when (instance.status) {
        SingleInstanceStatus.ACQUIRED -> Unit
        SingleInstanceStatus.ALREADY_RUNNING -> {
            showAlreadyRunningMessage()
            return
        }
        SingleInstanceStatus.LOCK_UNAVAILABLE -> {
            if (!confirmContinueWithoutSingleInstance(instance)) {
                return
            }
        }
    }
    val platform = DesktopBootstrap.init(args)
    // Resolve interrupted file replacements before starting any reader or download worker.
    while (true) {
        try {
            com.hippo.ehviewer.desktop.archive.recoverArchiveInstall(
                platform.repositories,
                platform.currentDownloadDirectory(),
            )
            break
        } catch (e: Exception) {
            org.slf4j.LoggerFactory.getLogger("EhViewer.Bootstrap").error("Archive recovery failed", e)
            val choice = javax.swing.JOptionPane.showOptionDialog(
                null, "${e.message}\n请检查磁盘连接、文件占用和目录权限后重试。退出将保留恢复记录。",
                "归档恢复未完成", javax.swing.JOptionPane.DEFAULT_OPTION,
                javax.swing.JOptionPane.WARNING_MESSAGE, null, arrayOf("重试", "退出"), "重试",
            )
            if (choice != 0) {
                platform.close()
                return
            }
        }
    }
    if (instance.status == SingleInstanceStatus.LOCK_UNAVAILABLE) {
        org.slf4j.LoggerFactory.getLogger("EhViewer.Bootstrap").warn(
            "Continuing without single-instance lock: path={} reason={}",
            instance.lockPath,
            instance.reason,
        )
    }
    application {
        var visible by remember { mutableStateOf(true) }
        val windowState = rememberWindowState(size = DpSize(1200.dp, 820.dp))

        DesktopTray(
            onShow = { visible = true },
            onExit = {
                platform.downloads.close()
                exitApplication()
            },
        )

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
