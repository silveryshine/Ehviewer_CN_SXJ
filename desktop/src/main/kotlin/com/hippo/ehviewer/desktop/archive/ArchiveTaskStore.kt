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
    private val atomicReplace: (Path, Path) -> Unit = { temp, file ->
        Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
    },
) {
    private companion object {
        val lock = Any()
        val log = LoggerFactory.getLogger(ArchiveTaskStore::class.java)
        val zipName = Regex("""[0-9]+-[0-9]+\.zip""")
    }

    private val root = config.toAbsolutePath().normalize()
    private val file = root.resolve("archive_task.json")
    private val tempDir = root.resolve("archive-tmp")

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
        if (Files.exists(tempDir) && tempDir.toRealPath().parent != root.toRealPath()) return null
        return zip
    }

    // Keep filesystem failures visible to recovery. Only malformed contents are quarantined.
    private fun read(): ArchiveTask? {
        if (Files.notExists(file, NOFOLLOW_LINKS)) return null
        if (Files.isSymbolicLink(file)) return quarantine(IllegalArgumentException("归档任务文件不能是符号链接"))
        val text = try {
            Files.readString(file)
        } catch (e: CharacterCodingException) {
            return quarantine(e)
        }
        return try {
            ArchiveTaskCodec.fromJson(text).also { require(it.id > 0) { "缺少归档任务 ID" } }
        } catch (e: Exception) {
            quarantine(e)
        }
    }

    private fun quarantine(error: Exception): Nothing? {
        val retained = file.resolveSibling("archive_task.json.invalid-${UUID.randomUUID()}")
        Files.move(file, retained)
        log.warn("归档任务文件损坏，已隔离到 $retained", error)
        return null
    }

    fun load(): ArchiveTask? = synchronized(lock) {
        val task = read() ?: return null
        if (zipPath(task) == null) return quarantine(IllegalArgumentException("归档临时路径无效"))
        task
    }

    fun save(task: ArchiveTask): Unit = synchronized(lock) {
        try {
            Files.createDirectories(root)
            val temp = Files.createTempFile(root, "archive_task-", ".tmp")
            try {
                Files.writeString(temp, ArchiveTaskCodec.toJson(task))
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
        }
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

    fun discard(task: ArchiveTask): Unit = synchronized(lock) {
        try {
            val saved = read()
            if (saved != null && saved.id != task.id) return
            zipPath(task)?.let { Files.deleteIfExists(it) }
            if (saved != null) Files.deleteIfExists(file)
        } catch (e: Exception) {
            log.warn("无法清理归档任务 ${task.id}", e)
        }
    }
}
