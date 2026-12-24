package com.hippo.ehviewer.desktop.archive

import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.UserDefinedFileAttributeView
import java.util.UUID

/** One intent per replacement. Only the task store calls this, under its publication lock. */
internal class ArchiveZipCleanup(private val root: Path) {
    private val marker = Regex("""archive-cleanup-([0-9a-f-]{36})\.(pending|ready)""")
    private val attribute = "ehviewer.archive.cleanup"

    // Bind the intent to this particular file, including on Windows where fileKey can be null.
    // NTFS stores the nonce in a separate stream, leaving the resumable ZIP bytes unchanged.
    private fun attributes(zip: Path) =
        requireNotNull(Files.getFileAttributeView(zip, UserDefinedFileAttributeView::class.java, NOFOLLOW_LINKS))

    private fun stamp(zip: Path): String {
        val info = Files.readAttributes(zip, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        require(info.isRegularFile)
        return "${info.fileKey()}|${info.creationTime()}|${info.lastModifiedTime()}|${info.size()}"
    }

    fun prepare(zip: Path, old: ArchiveTask, next: ArchiveTask): Path {
        val nonce = UUID.randomUUID().toString()
        val bytes = nonce.toByteArray()
        check(attributes(zip).write(attribute, ByteBuffer.wrap(bytes)) == bytes.size)
        val intent = root.resolve("archive-cleanup-$nonce.pending")
        val temp = Files.createTempFile(root, "archive-cleanup-", ".tmp")
        try {
            Files.writeString(temp, listOf(old.gid, old.id, next.gid, next.id, stamp(zip)).joinToString("\n"))
            move(temp, intent)
        } finally {
            Files.deleteIfExists(temp)
        }
        return intent
    }

    private fun move(source: Path, target: Path) {
        try {
            Files.move(source, target, ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target)
        }
    }

    fun candidates(): List<Path> = Files.newDirectoryStream(root, "archive-cleanup-*").use { stream ->
        stream.filter { marker.matches(it.fileName.toString()) }
    }

    // Keep proof of publication even if the new download finishes before cleanup can run.
    fun confirm(intent: Path): Path {
        val name = intent.fileName.toString().removeSuffix(".pending")
        return intent.resolveSibling("$name.ready").also { move(intent, it) }
    }

    fun retry(intent: Path, current: ArchiveTask?, resolve: (ArchiveTask) -> Path?) {
        val match = marker.matchEntire(intent.fileName.toString()) ?: return
        if (!Files.isRegularFile(intent, NOFOLLOW_LINKS) || Files.size(intent) > 1024) return
        val fields = Files.readAllLines(intent)
        if (fields.size != 5) return
        val (gid, id, nextGid, nextId) = fields.take(4).map { it.toLong() }
        if (minOf(gid, id, nextGid, nextId) <= 0 || id == nextId) return
        val path = root.resolve("archive-tmp").resolve("$gid-$id.zip")
        val zip = resolve(ArchiveTask(gid = gid, id = id, tempPath = path.toString())) ?: return
        val active = current?.let { resolve(it) ?: return }
        if (current?.id == id || active == zip) {
            // Publication never happened, or the old task has been restored.
            Files.deleteIfExists(intent)
            return
        }
        val ready = if (match.groupValues[2] == "pending") {
            if (current?.id != nextId || current.gid != nextGid || active?.fileName.toString() != "$nextGid-$nextId.zip") return
            confirm(intent)
        } else intent
        if (!Files.notExists(zip, NOFOLLOW_LINKS)) {
            if (stamp(zip) != fields.last()) return
            val nonce = match.groupValues[1].toByteArray()
            val buffer = ByteBuffer.allocate(nonce.size)
            if (attributes(zip).read(attribute, buffer) != nonce.size || !nonce.contentEquals(buffer.array())) return
            Files.deleteIfExists(zip)
        }
        Files.deleteIfExists(ready)
    }
}
