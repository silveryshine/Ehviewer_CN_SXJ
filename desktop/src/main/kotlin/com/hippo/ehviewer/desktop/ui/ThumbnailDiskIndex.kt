package com.hippo.ehviewer.desktop.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.concurrent.TimeUnit

/** Mutations share the cache's disk mutex. Directory enumeration and sorting run outside it. */
internal class ThumbnailDiskIndex(
    private val directory: Path,
    private val gate: Mutex,
    private val scope: CoroutineScope,
    val limit: Long,
    private val clock: () -> Long,
) {
    companion object {
        const val DEFAULT_LIMIT = 512L * 1024 * 1024
        private val image = Regex("""[0-9a-f]{64}\.img""")
        private val temporary = Regex("""thumb-[0-9]+\.tmp""")
        private val scanInterval = TimeUnit.HOURS.toMillis(1)
        private val tempLifetime = TimeUnit.HOURS.toMillis(24)
    }

    private data class Stamp(val bytes: Long, val modified: FileTime, val key: Any?)
    private data class Entry(val stamp: Stamp, val used: Long, val order: Long)

    private val log = LoggerFactory.getLogger("EhViewer.Thumbnail")
    private val entries = HashMap<Path, Entry>()
    private var total = 0L
    private var serial = 0L
    private var nextScan = 0L
    private var worker: Job? = null
    private var changed = false

    private fun stamp(file: Path): Stamp? = try {
        val attrs = Files.readAttributes(file, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (attrs.isRegularFile) Stamp(attrs.size(), attrs.lastModifiedTime(), attrs.fileKey()) else null
    } catch (_: NoSuchFileException) {
        null
    }

    private fun record(file: Path, stamp: Stamp?, hit: Boolean = false) {
        val previous = entries[file]
        if (!hit && previous?.stamp == stamp) return
        total -= previous?.stamp?.bytes ?: 0L
        if (stamp == null) {
            entries.remove(file)
        } else {
            entries[file] = Entry(stamp, if (hit) clock() else stamp.modified.toMillis(), ++serial)
            total += stamp.bytes
        }
    }

    fun accessed(file: Path, written: Boolean = false) {
        try {
            if (!written) {
                // Keep disk hits recent across restarts, even on filesystems without access times.
                runCatching { Files.setAttribute(file, "lastModifiedTime", FileTime.fromMillis(clock()), NOFOLLOW_LINKS) }
            }
            val actual = stamp(file)
            if (written || entries[file]?.stamp?.bytes != actual?.bytes) changed = true
            record(file, actual, hit = true)
        } catch (error: IOException) {
            log.debug("Cannot index thumbnail {}", file.fileName, error)
        }
        schedule()
    }

    fun memoryHit(file: Path) {
        entries[file]?.let { entries[file] = it.copy(used = clock(), order = ++serial) }
        schedule()
    }

    fun removed(file: Path) = record(file, null)

    fun reset() {
        worker?.cancel()
        worker = null
        entries.clear()
        total = 0
        nextScan = 0
        changed = false
    }

    fun managedFiles(): List<Path> {
        if (Files.notExists(directory, NOFOLLOW_LINKS)) return emptyList()
        check(Files.isDirectory(directory, NOFOLLOW_LINKS))
        return Files.list(directory).use { files ->
            files.filter {
                val name = it.fileName.toString()
                image.matches(name) || temporary.matches(name)
            }.toList()
        }
    }

    // Called with gate held. Coalesce writes during a sweep without spinning on locked files.
    fun schedule(): Job? {
        val due = clock() >= nextScan
        if (worker == null && (due || (changed && total > limit))) {
            worker = scope.launch {
                val self = currentCoroutineContext()[Job]
                try {
                    if (due) reconcile()
                    evict()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    log.warn("Thumbnail cache maintenance failed", error)
                } finally {
                    gate.withLock {
                        if (worker === self) {
                            worker = null
                            if (due) nextScan = clock() + scanInterval
                            if (changed && total > limit) schedule()
                        }
                    }
                }
            }
        }
        return worker
    }

    private suspend fun reconcile() {
        val files = managedFiles()
        val missing = gate.withLock {
            currentCoroutineContext().ensureActive()
            entries.keys.toMutableSet()
        }
        for ((index, file) in files.withIndex()) {
            if (index % 64 == 0) yield()
            missing.remove(file)
            inspect(file)
        }
        // Recheck paths added or removed while the directory stream was open.
        for (file in missing) inspect(file)
    }

    private suspend fun inspect(file: Path) = gate.withLock {
        currentCoroutineContext().ensureActive()
        try {
            val actual = stamp(file)
            if (image.matches(file.fileName.toString())) {
                record(file, actual)
            } else if (actual != null && actual.modified.toMillis() < clock() - tempLifetime) {
                Files.deleteIfExists(file)
            }
        } catch (error: IOException) {
            log.debug("Cannot maintain thumbnail {}", file.fileName, error)
        }
    }

    private suspend fun evict() {
        val candidates = gate.withLock {
            currentCoroutineContext().ensureActive()
            changed = false
            if (total <= limit) return
            entries.map { it.key to it.value }
        }.sortedWith(compareBy({ it.second.used }, { it.second.order }))
        val target = limit * 9 / 10
        for ((index, candidate) in candidates.withIndex()) {
            if (index % 64 == 0) yield()
            val (file, snapshot) = candidate
            gate.withLock {
                currentCoroutineContext().ensureActive()
                if (total <= target) return
                // Identity protects even a same-millisecond touch or equal-size replacement.
                if (entries[file] !== snapshot) return@withLock
                try {
                    val actual = stamp(file)
                    if (actual != snapshot.stamp) {
                        record(file, actual)
                    } else {
                        Files.deleteIfExists(file)
                        removed(file)
                    }
                } catch (error: IOException) {
                    log.debug("Cannot evict thumbnail {}", file.fileName, error)
                }
            }
        }
    }
}
