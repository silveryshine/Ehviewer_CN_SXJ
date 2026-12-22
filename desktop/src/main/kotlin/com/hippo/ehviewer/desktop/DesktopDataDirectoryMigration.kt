package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.desktop.archive.ArchiveTaskStore
import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import com.hippo.ehviewer.desktop.platform.PropertiesKeyValueStore
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths
import java.sql.DriverManager

private const val DB = "ehviewer.db"
private const val COOKIES = "cookies.db"
private const val SETTINGS = "settings.properties"
private const val TAGS = "tag-translations"
private const val READY = ".ehviewer-migration"
private const val OWNER = "source.txt"

internal fun switchDesktopDataDirectory(
    current: DesktopPlatform,
    targetDir: Path,
    downloadDirectory: Path = current.currentDownloadDirectory(),
    checkpoint: (String) -> Unit = {},
): String = synchronized(current) {
    val target = targetDir.toAbsolutePath().normalize()
    val download = downloadDirectory.toAbsolutePath().normalize()
    if (!isStrictWritableDirectory(target)) throw IOException("数据目录无法写入或删除文件：$target")
    if (!isStrictWritableDirectory(download)) throw IOException("下载目录无法写入或删除文件：$download")

    ArchiveTaskStore(current.configDirectory).withoutTask {
        check(current.repositories.pendingInstall() == null) { "请先完成画廊替换或恢复" }
        val source = current.configDirectory.toRealPath()
        val destination = target.toRealPath()
        val message = if (source == destination) {
            // The settings dialog applies this path on restart. Keep this session's storage unchanged.
            "已保存当前数据目录设置"
        } else {
            check(!destination.startsWith(source.resolve(TAGS))) { "不能迁移到标签目录内部" }
            check(Files.notExists(destination.resolve("archive_task.json"), NOFOLLOW_LINKS)) {
                "目标目录存在归档任务，请先在原配置中处理该任务"
            }
            val ready = destination.resolve(READY)
            val existing = !Files.notExists(destination.resolve(DB), NOFOLLOW_LINKS)
            val resuming = !Files.notExists(ready, NOFOLLOW_LINKS)
            if (!resuming && !existing) {
                stageMigration(current, source, destination, download, checkpoint)
            }
            if (resuming || !existing) {
                finishMigration(source, destination, ready, resuming, checkpoint)
            } else {
                validateDatabase(destination.resolve(DB), "downloads")
            }
            if (existing) "已选择目标目录中的已有数据库" else "已复制数据库、Cookie、设置和标签"
        }
        val settings = destination.resolve(SETTINGS)
        check(!Files.isSymbolicLink(settings)) { "设置文件不能是符号链接" }
        val store = if (source == destination) current.settings() else PropertiesKeyValueStore(settings)
        val key = DesktopPlatform.KEY_DOWNLOAD_DIR
        val previous = store.getString(key, null)
        val changed = previous != download.toString()
        if (changed) store.putString(key, download.toString())
        try {
            checkpoint("pointer")
            saveConfiguredDesktopDataDirectory(target)
        } catch (failure: Exception) {
            if (changed) runCatching { store.putString(key, previous) }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
        "$message，下载目录：$download。请从托盘退出并重新启动 EhViewer。"
    }
}

internal fun readTargetDownloadDirectory(targetDir: Path): Path? {
    val settings = targetDir.toAbsolutePath().normalize().resolve(SETTINGS)
    if (!Files.isRegularFile(settings)) return null
    return runCatching {
        PropertiesKeyValueStore(settings).getString(DesktopPlatform.KEY_DOWNLOAD_DIR, null)
            ?.trim()?.takeIf { it.isNotEmpty() }?.let { Paths.get(it).toAbsolutePath().normalize() }
    }.getOrNull()
}

// Only a fully verified snapshot is renamed to READY. Unmarked target files are never overwritten.
private fun stageMigration(
    current: DesktopPlatform, source: Path, target: Path, download: Path, checkpoint: (String) -> Unit,
) {
    for (name in listOf(DB, COOKIES, SETTINGS, TAGS, "$DB-wal", "$DB-shm", "$DB-journal",
        "$COOKIES-wal", "$COOKIES-shm", "$COOKIES-journal")) {
        check(Files.notExists(target.resolve(name), NOFOLLOW_LINKS)) { "目标已有 $name，请选择空目录以免覆盖原数据" }
    }
    val stage = Files.createTempDirectory(target, ".ehviewer-copy-")
    try {
        current.repositories.backupTo(stage.resolve(DB))
        validateDatabase(stage.resolve(DB), "downloads")
        checkpoint(DB)
        current.backupCookiesTo(stage.resolve(COOKIES))
        validateDatabase(stage.resolve(COOKIES), "cookies")
        checkpoint(COOKIES)
        val settings = stage.resolve(SETTINGS)
        val original = source.resolve(SETTINGS)
        if (!Files.notExists(original, NOFOLLOW_LINKS)) Files.copy(original, settings)
        PropertiesKeyValueStore(settings).putString(DesktopPlatform.KEY_DOWNLOAD_DIR, download.toString())
        check(readTargetDownloadDirectory(stage) == download) { "下载目录设置校验失败" }
        checkpoint(SETTINGS)
        copyTags(source.resolve(TAGS), stage.resolve(TAGS))
        checkpoint(TAGS)
        Files.writeString(stage.resolve(OWNER), source.toString())
        Files.move(stage, target.resolve(READY))
    } finally {
        // Only our own unpublished temp directory. Never recursively clean a path read from disk.
        if (Files.isDirectory(stage, NOFOLLOW_LINKS)) {
            Files.walk(stage).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }
}

private fun copyTags(source: Path, target: Path) {
    Files.createDirectory(target)
    if (Files.notExists(source, NOFOLLOW_LINKS)) return
    check(Files.isDirectory(source, NOFOLLOW_LINKS)) { "标签目录无效：$source" }
    Files.walk(source).use { paths ->
        for (path in paths) {
            if (path == source) continue
            val dest = target.resolve(source.relativize(path))
            if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                Files.createDirectory(dest)
            } else {
                check(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "无法复制标签文件：$path" }
                Files.copy(path, dest)
                check(Files.mismatch(path, dest) == -1L) { "标签文件校验失败：$path" }
            }
        }
    }
}

// DB is the last component published. On retry, every component must be in exactly one place.
private fun finishMigration(
    source: Path, target: Path, ready: Path, resuming: Boolean, checkpoint: (String) -> Unit,
) {
    check(Files.isDirectory(ready, NOFOLLOW_LINKS) && ready.toRealPath() == ready)
    val owner = ready.resolve(OWNER)
    if (Files.notExists(owner, NOFOLLOW_LINKS) && Files.isRegularFile(target.resolve(DB), NOFOLLOW_LINKS)
        && Files.list(ready).use { it.findAny().isEmpty }) {
        validateDatabase(target.resolve(DB), "downloads")
        return
    }
    check(Files.isRegularFile(owner, NOFOLLOW_LINKS) && Files.readString(owner) == source.toString()) {
        "目标目录中有其他来源的迁移记录，已保留原文件"
    }
    val remaining = mutableListOf<String>()
    for (name in listOf(COOKIES, SETTINGS, TAGS, DB)) {
        val staged = ready.resolve(name)
        val dest = target.resolve(name)
        val pending = !Files.notExists(staged, NOFOLLOW_LINKS)
        check(pending == Files.notExists(dest, NOFOLLOW_LINKS)) { "迁移文件冲突或缺失：$name" }
        if (pending) remaining.add(name)
        val file = if (pending) staged else dest
        check(!Files.isSymbolicLink(file))
        if (resuming) when (name) {
            DB -> validateDatabase(file, "downloads")
            COOKIES -> validateDatabase(file, "cookies")
            SETTINGS -> check(readTargetDownloadDirectory(file.parent) != null) { "迁移设置无效" }
            TAGS -> check(Files.isDirectory(file, NOFOLLOW_LINKS))
        }
    }
    for (name in remaining) {
        Files.move(ready.resolve(name), target.resolve(name))
        checkpoint("published:$name")
    }
    Files.delete(owner)
    Files.delete(ready)
}

private fun validateDatabase(database: Path, table: String) {
    if (!Files.isRegularFile(database, NOFOLLOW_LINKS)) throw IOException("数据库文件无效：$database")
    try {
        DriverManager.getConnection("jdbc:sqlite:${database.toUri()}?mode=ro").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("PRAGMA quick_check").use { rows ->
                    check(rows.next() && rows.getString(1) == "ok") { "数据库完整性校验失败" }
                }
                statement.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='$table'").use {
                    check(it.next()) { "缺少数据表 $table" }
                }
            }
        }
    } catch (e: Exception) {
        throw IOException("无法读取数据库 $database：${e.message}", e)
    }
}
