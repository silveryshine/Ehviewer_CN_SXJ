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

internal enum class SingleInstanceStatus {
    ACQUIRED,
    ALREADY_RUNNING,
    LOCK_UNAVAILABLE,
}

internal data class SingleInstanceResult(
    val status: SingleInstanceStatus,
    val lockPath: Path? = null,
    val reason: String? = null,
)

/**
 * A user-wide file lock shared by every extracted copy of the desktop app.
 * The lock is released by Windows when the process exits, even after a crash.
 */
internal object DesktopSingleInstance {
    private var channel: FileChannel? = null
    private var lock: FileLock? = null

    fun acquire(): SingleInstanceResult {
        if (lock != null) return SingleInstanceResult(SingleInstanceStatus.ACQUIRED)
        val candidates = lockCandidates()
        val failures = ArrayList<String>()
        for (path in candidates) {
            val opened = try {
                path.parent?.let { Files.createDirectories(it) }
                FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            } catch (e: IOException) {
                failures.add("$path（${e.message ?: e.javaClass.simpleName}）")
                continue
            } catch (e: SecurityException) {
                failures.add("$path（${e.message ?: e.javaClass.simpleName}）")
                continue
            }
            val acquired = try {
                opened.tryLock()
            } catch (_: OverlappingFileLockException) {
                opened.close()
                return SingleInstanceResult(SingleInstanceStatus.ALREADY_RUNNING, path)
            } catch (e: IOException) {
                opened.close()
                failures.add("$path（${e.message ?: e.javaClass.simpleName}）")
                continue
            }
            if (acquired == null) {
                opened.close()
                return SingleInstanceResult(SingleInstanceStatus.ALREADY_RUNNING, path)
            }
            channel = opened
            lock = acquired
            return SingleInstanceResult(SingleInstanceStatus.ACQUIRED, path)
        }
        return SingleInstanceResult(
            status = SingleInstanceStatus.LOCK_UNAVAILABLE,
            lockPath = candidates.firstOrNull(),
            reason = failures.joinToString("；").ifBlank { "没有可用的单实例锁路径" },
        )
    }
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
            ).toAbsolutePath().normalize(),
        )
    }
    return candidates.distinct()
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

/** Returns true only when the user explicitly chooses to continue without the lock. */
internal fun confirmContinueWithoutSingleInstance(result: SingleInstanceResult): Boolean {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val exit = "退出"
    val continueAnyway = "仍然继续运行"
    val choices = arrayOf(exit, continueAnyway)
    val message = buildString {
        append("无法建立单实例锁。\n\n")
        append("如果继续运行，可能同时打开多个 EhViewer 实例，\n")
        append("并同时读写数据库或下载文件。\n\n")
        result.reason?.let { append("原因：$it\n") }
        result.lockPath?.let { append("锁路径：$it") }
    }
    val selected = JOptionPane.showOptionDialog(
        null,
        message,
        "无法建立单实例锁",
        JOptionPane.DEFAULT_OPTION,
        JOptionPane.WARNING_MESSAGE,
        null,
        choices,
        exit,
    )
    return selected == 1
}
