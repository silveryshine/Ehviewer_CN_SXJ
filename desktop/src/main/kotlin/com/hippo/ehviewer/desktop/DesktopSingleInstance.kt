package com.hippo.ehviewer.desktop

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import javax.swing.JOptionPane
import javax.swing.UIManager

/**
 * A user-wide file lock shared by every extracted copy of the desktop app.
 * The lock is released by Windows when the process exits, even after a crash.
 */
internal object DesktopSingleInstance {
    private var channel: FileChannel? = null
    private var lock: FileLock? = null

    fun acquire(): Boolean {
        if (lock != null) return true
        for (path in lockCandidates()) {
            val opened = try {
                path.parent?.let { Files.createDirectories(it) }
                FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            } catch (_: IOException) {
                continue
            }
            val acquired = try {
                opened.tryLock()
            } catch (_: OverlappingFileLockException) {
                opened.close()
                return false
            } catch (_: IOException) {
                opened.close()
                continue
            }
            if (acquired == null) {
                opened.close()
                return false
            }
            channel = opened
            lock = acquired
            return true
        }
        // Do not make the application unusable if the system temp directory
        // itself is unavailable.
        return true
    }

    private fun lockCandidates(): List<Path> {
        val candidates = ArrayList<Path>()
        System.getenv("LOCALAPPDATA")?.trim()?.takeIf { it.isNotEmpty() }?.let { localAppData ->
            runCatching {
                candidates.add(
                    Paths.get(localAppData, "EhViewer", "desktop-instance.lock")
                        .toAbsolutePath()
                        .normalize()
                )
            }
        }
        runCatching {
            candidates.add(
                Paths.get(
                    System.getProperty("java.io.tmpdir"),
                    "EhViewer-desktop-instance.lock",
                ).toAbsolutePath().normalize()
            )
        }
        return candidates.distinct()
    }
}

internal fun showAlreadyRunningMessage() {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    JOptionPane.showMessageDialog(
        null,
        "EhViewer 已经在运行。\n\n请切换到已打开的窗口；此实例将退出。",
        "EhViewer 正在运行",
        JOptionPane.INFORMATION_MESSAGE,
    )
}
