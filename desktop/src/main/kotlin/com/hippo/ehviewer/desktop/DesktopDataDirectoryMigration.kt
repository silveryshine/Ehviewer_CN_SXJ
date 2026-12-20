package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.DriverManager

/**
 * Saves a new application data directory for the next launch.
 *
 * - If the target already contains a desktop `ehviewer.db`, use it as-is.
 * - Otherwise copy the current database, cookies, settings and tag translations
 *   into the target, so no re-import or re-login is needed.
 */
internal fun switchDesktopDataDirectory(current: DesktopPlatform, targetDir: Path): String {
    val target = targetDir.toAbsolutePath().normalize()
    if (!isStrictWritableDirectory(target)) {
        throw IOException("目录没有读写和删除权限，请换一个普通文件夹：$target")
    }

    val currentDir = current.configDirectory.toAbsolutePath().normalize()
    val targetDb = target.resolve("ehviewer.db")
    if (Files.exists(targetDb)) {
        validateDesktopDatabase(targetDb)
        saveConfiguredDesktopDataDirectory(target)
        return if (target == currentDir) {
            "已保存当前数据目录设置。请从托盘退出并重新启动 EhViewer。"
        } else {
            "目标目录已有可用的 ehviewer.db，将直接读取该目录的数据（不会覆盖）。请从托盘退出并重新启动 EhViewer。"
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
    saveConfiguredDesktopDataDirectory(target)
    return "已把当前数据库、Cookie 和设置复制到新目录。请从托盘退出并重新启动 EhViewer。"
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
