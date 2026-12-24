package com.hippo.ehviewer.desktop.archive

import org.slf4j.LoggerFactory
import java.nio.charset.CharacterCodingException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

/** Recovery and the live download share one task file. Never use a path from JSON unchecked. */
internal class ArchiveTaskStore(
    config: Path,
    private val hasPendingInstall: () -> Boolean = { false },
    private val atomicReplace: (Path, Path) -> Unit = { temp, file ->
        Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
    },
) {
    private companion object {
        val lock = Any()
        val changingDirectories = mutableSetOf<Path>()
        val log = LoggerFactory.getLogger(ArchiveTaskStore::class.java)
        val zipName = Regex("""[0-9]+-[0-9]+\.zip""")
    }

    private val root = config.toAbsolutePath().normalize()
    private val file = root.resolve("archive_task.json")
    private val tempDir = root.resolve("archive-tmp")
    private val cleanup = ArchiveZipCleanup(root)

    fun zipPath(task: ArchiveTask): Path? {
        val zip = try {
            Path.of(task.tempPath).toAbsolutePath().normalize()
        } catch (_: InvalidPathException) {
            return null
        }
        if (zip.parent != tempDir || !zipName.matches(zip.fileName.toString())) return null
        if (task.gid > 0 && !zip.fileName.toString().startsWith("${task.gid}-")) return null
        if (Files.isSymbolicLink(tempDir) || Files.isSymbolicLink(zip) || Files.isDirectory(zip, NOFOLLOW_LINKS)) return null
        // Windows junctions can redirect the entire temp directory without being symbolic links.
        if (Files.exists(tempDir) && tempDir.toRealPath() != root.toRealPath().resolve("archive-tmp")) return null
        return zip
    }

    // Keep filesystem failures visible to recovery. Only malformed contents are quarantined.
    private fun read(onQuarantined: (Path) -> Unit = {}): ArchiveTask? {
        if (Files.notExists(file, NOFOLLOW_LINKS)) return null
        if (Files.isSymbolicLink(file)) return quarantine(IllegalArgumentException("归档任务文件不能是符号链接"), onQuarantined)
        val text = try {
            Files.readString(file)
        } catch (e: CharacterCodingException) {
            return quarantine(e, onQuarantined)
        }
        return try {
            ArchiveTaskCodec.fromJson(text).also { require(it.id > 0) { "缺少归档任务 ID" } }
        } catch (e: Exception) {
            quarantine(e, onQuarantined)
        }
    }

    private fun quarantine(error: Exception, onQuarantined: (Path) -> Unit = {}): Nothing? {
        val retained = file.resolveSibling("archive_task.json.invalid-${UUID.randomUUID()}")
        Files.move(file, retained)
        log.warn("归档任务文件损坏，已隔离到 $retained", error)
        onQuarantined(retained)
        return null
    }

    fun load(onQuarantined: (Path) -> Unit = {}): ArchiveTask? = synchronized(lock) {
        val task = read(onQuarantined) ?: return null
        if (zipPath(task) == null) return quarantine(IllegalArgumentException("归档临时路径无效"), onQuarantined)
        task
    }

    // Starting or resuming a download publishes its task file before opening the ZIP.
    fun <T> withoutTask(block: () -> T): T {
        synchronized(lock) {
            check(Files.notExists(file, NOFOLLOW_LINKS)) {
                "有未清理的归档任务，请先完成或取消任务再切换目录"
            }
            check(changingDirectories.add(root)) { "正在切换目录，请稍后重试" }
        }
        // A database backup can take minutes. Do not block the UI's save() on disk I/O.
        try {
            return block()
        } finally {
            synchronized(lock) { changingDirectories.remove(root) }
        }
    }

    private fun prepareCleanup(old: ArchiveTask, next: ArchiveTask): Path? {
        if (old.status != ArchiveTaskStatus.FAILED || old.id == next.id) return null
        val previous = zipPath(old) ?: return null
        if (previous.fileName.toString() != "${old.gid}-${old.id}.zip" || !Files.isRegularFile(previous, NOFOLLOW_LINKS)) return null
        if (zipPath(next)?.fileName.toString() != "${next.gid}-${next.id}.zip") return null
        val saved = currentForCleanup() ?: return null
        if (saved.status != ArchiveTaskStatus.FAILED || saved.id != old.id || saved.gid != old.gid || zipPath(saved) != previous) return null
        return cleanup.prepare(previous, old, next)
    }

    // Never quarantine a record here. Unknown ownership must not look like an empty slot.
    private fun currentForCleanup(): ArchiveTask? {
        if (Files.notExists(file, NOFOLLOW_LINKS)) return null
        check(Files.isRegularFile(file, NOFOLLOW_LINKS))
        return ArchiveTaskCodec.fromJson(Files.readString(file)).also {
            check(it.id > 0 && it.gid > 0 && zipPath(it)?.fileName.toString() == "${it.gid}-${it.id}.zip")
        }
    }

    private fun retryCleanup(intent: Path) = synchronized(lock) {
        try {
            if (root in changingDirectories || hasPendingInstall()) return
            Files.newDirectoryStream(root, "archive_task.json.invalid-*").use { if (it.iterator().hasNext()) return }
            cleanup.retry(intent, currentForCleanup(), ::zipPath)
        } catch (e: Exception) {
            log.warn("旧归档清理暂缓 $intent", e)
        }
    }

    fun retryObsoleteZips() {
        try {
            cleanup.candidates().forEach(::retryCleanup)
        } catch (e: Exception) {
            log.warn("无法读取旧归档清理清单", e)
        }
    }

    fun save(task: ArchiveTask, replacing: ArchiveTask? = null): Result<Unit> = synchronized(lock) {
        var intent: Path? = null
        try {
            check(root !in changingDirectories) { "正在切换目录，请稍后再下载归档" }
            Files.createDirectories(root)
            val temp = Files.createTempFile(root, "archive_task-", ".tmp")
            try {
                Files.writeString(temp, ArchiveTaskCodec.toJson(task))
                if (replacing != null) {
                    try {
                        intent = prepareCleanup(replacing, task)
                    } catch (e: Exception) {
                        log.warn("无法确认旧归档文件身份，保留旧文件", e)
                    }
                }
                try {
                    atomicReplace(temp, file)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp, file, REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(temp)
            }
        } catch (e: Exception) {
            log.warn("无法保存归档任务 ${task.id}", e)
            return Result.failure(e)
        }
        // The previous ZIP stays resumable until the new record is safely published.
        if (intent != null) {
            try {
                retryCleanup(cleanup.confirm(intent))
            } catch (e: Exception) {
                log.warn("新任务已保存，旧归档清理记录将在重启后核对", e)
            }
        }
        Result.success(Unit)
    }

    /** Called after commit. An unrelated task belongs to a different download. */
    fun clearCommitted(id: Long): Unit = synchronized(lock) {
        val task = read() ?: return
        if (task.id != id) return
        val zip = zipPath(task)
        if (zip == null) {
            quarantine(IllegalArgumentException("已提交归档的临时路径无效"))
            return
        }
        Files.deleteIfExists(zip)
        Files.deleteIfExists(file)
    }

    fun discard(task: ArchiveTask): Result<Unit> = synchronized(lock) {
        try {
            val saved = read()
            check(saved == null || saved.id == task.id) { "归档任务已变更，请重新读取" }
            zipPath(task)?.let { Files.deleteIfExists(it) }
            if (saved != null) Files.deleteIfExists(file)
            Result.success(Unit)
        } catch (e: Exception) {
            log.warn("无法清理归档任务 ${task.id}", e)
            Result.failure(e)
        }
    }
}
