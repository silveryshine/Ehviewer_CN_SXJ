package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.sql.DriverManager
import java.util.Properties

/**
 * Saves a new application data directory for the next launch.
 *
 * - If the target already contains a desktop `ehviewer.db`, use it as-is.
 * - Otherwise copy the current database, cookies, settings and tag translations
 *   into the target, so no re-import or re-login is needed.
 * - Keep the current actual download directory in the target settings unless
 *   the caller explicitly passes a different one.
 */
internal fun switchDesktopDataDirectory(current: DesktopPlatform, targetDir: Path): String {
    return switchDesktopDataDirectory(current, targetDir, current.currentDownloadDirectory())
}

internal fun switchDesktopDataDirectory(
    current: DesktopPlatform,
    targetDir: Path,
    downloadDirectory: Path,
): String {
    val target = targetDir.toAbsolutePath().normalize()
    if (!isStrictWritableDirectory(target)) {
        throw IOException("目录没有读写和删除权限，请换一个普通文件夹：$target")
    }
    val resolvedDownload = downloadDirectory.toAbsolutePath().normalize()
    if (!isWritableDirectory(resolvedDownload)) {
        throw IOException("下载目录不可写：$resolvedDownload")
    }

    val currentDir = current.configDirectory.toAbsolutePath().normalize()
    check(current.repositories.pendingInstall() == null) { "请等待归档替换或恢复完成后再切换数据目录" }
    val targetDb = target.resolve("ehviewer.db")
    if (Files.exists(targetDb)) {
        validateDesktopDatabase(targetDb)
        writeDownloadLocation(target.resolve("settings.properties"), resolvedDownload)
        saveConfiguredDesktopDataDirectory(target)
        return if (target == currentDir) {
            "已保存当前数据目录设置，下载目录保持为：$resolvedDownload。请从托盘退出并重新启动 EhViewer。"
        } else {
            "目标目录已有可用的 ehviewer.db，将直接读取该目录的数据（不会覆盖数据库）；" +
                "下载目录保持为：$resolvedDownload。请从托盘退出并重新启动 EhViewer。"
        }
    }

    current.repositories.backupTo(targetDb)
    current.backupCookiesTo(target.resolve("cookies.db"))
    copyFileIfExists(
        currentDir.resolve("settings.properties"),
        target.resolve("settings.properties"),
    )
    copyDirectoryIfExists(
        currentDir.resolve("tag-translations"),
        target.resolve("tag-translations"),
    )
    writeDownloadLocation(target.resolve("settings.properties"), resolvedDownload)
    saveConfiguredDesktopDataDirectory(target)
    return "已把当前数据库、Cookie 和设置复制到新目录，下载目录保持为：$resolvedDownload。" +
        "请从托盘退出并重新启动 EhViewer。"
}

/** Reads the download directory already configured by a target data directory, for the confirmation UI. */
internal fun readTargetDownloadDirectory(targetDir: Path): Path? {
    val settings = targetDir.toAbsolutePath().normalize().resolve("settings.properties")
    if (!Files.isRegularFile(settings)) return null
    return runCatching {
        val properties = Properties()
        Files.newInputStream(settings).use { properties.load(it) }
        properties.getProperty(DesktopPlatform.KEY_DOWNLOAD_DIR)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { Paths.get(it).toAbsolutePath().normalize() }
    }.getOrNull()
}

private fun writeDownloadLocation(settings: Path, downloadDirectory: Path) {
    val properties = Properties()
    if (Files.isRegularFile(settings)) {
        Files.newInputStream(settings).use { properties.load(it) }
    }
    properties.setProperty(
        DesktopPlatform.KEY_DOWNLOAD_DIR,
        downloadDirectory.toAbsolutePath().normalize().toString(),
    )
    settings.parent?.let { Files.createDirectories(it) }
    Files.newOutputStream(settings).use { properties.store(it, "EhViewer settings") }
}

private fun validateDesktopDatabase(database: Path) {
    try {
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${database.toAbsolutePath()}").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(
                    "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'downloads' LIMIT 1"
                ).use { result ->
                    if (!result.next()) {
                        throw IOException("目标目录里的 ehviewer.db 不是桌面端数据库：$database")
                    }
                }
            }
        }
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException("无法读取目标目录里的 ehviewer.db：${e.message}", e)
    }
}

private fun copyFileIfExists(source: Path, target: Path) {
    if (!Files.isRegularFile(source)) return
    target.parent?.let { Files.createDirectories(it) }
    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING)
}

private fun copyDirectoryIfExists(source: Path, target: Path) {
    if (!Files.isDirectory(source)) return
    Files.walk(source).use { paths ->
        for (path in paths) {
            val destination = target.resolve(source.relativize(path).toString())
            if (Files.isDirectory(path)) {
                Files.createDirectories(destination)
            } else {
                destination.parent?.let { Files.createDirectories(it) }
                Files.copy(path, destination, StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
