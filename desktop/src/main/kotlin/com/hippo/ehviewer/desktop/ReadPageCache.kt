package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.desktop.platform.PageImages
import com.hippo.ehviewer.spider.PageCacheReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

internal interface ReaderPageStore : PageCacheReader {
    val generation: Long get() = 0L
    fun putIfAbsent(gid: Long, index: Int, originImage: Boolean, bytes: ByteArray, expectedGeneration: Long = generation)
    fun discardFailedPage(
        gid: Long, index: Int, originImage: Boolean, failed: ByteArray, expectedGeneration: Long = generation,
    ): ByteArray?
}

internal object ReadPageCache : PageDiskCache(
    directory = { DesktopBootstrap.get().configDirectory.resolve("read_cache") },
)

internal open class PageDiskCache(
    directory: () -> Path,
    private val limit: Long = 1024L * 1024 * 1024,
    private val executor: Executor = Dispatchers.IO.asExecutor(),
    private val clock: () -> Long = System::nanoTime,
) : ReaderPageStore {
    private val root by lazy(directory)
    private val log = LoggerFactory.getLogger("ReadPageCache")
    private val locks = Array(64) { Any() }
    private val gate = ReentrantReadWriteLock(true)
    private val total = AtomicLong()
    private val entries = ConcurrentHashMap<Path, Entry>()
    private val interval = TimeUnit.MINUTES.toNanos(30)
    private val temporaryPage = Regex("""page-[0-9]+\.tmp""")
    private val galleryDirectory = Regex("""[0-9]+""")
    @Volatile private var lastScan: Long? = null
    @Volatile final override var generation = 0L
        private set

    private data class Entry(val size: Long, val modified: FileTime, val key: Any?)

    private fun attributes(file: Path): Entry? = try {
        val attrs = Files.readAttributes(file, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (attrs.isRegularFile) Entry(attrs.size(), attrs.lastModifiedTime(), attrs.fileKey()) else null
    } catch (_: NoSuchFileException) {
        null
    }

    private fun cacheFile(gid: Long, index: Int, origin: Boolean): Path {
        val mode = if (origin) "origin" else "normal"
        return root.resolve(gid.toString()).resolve("${index}_$mode.img")
    }

    // Always acquire the shared gate before a stripe. Clear and reconciliation take the exclusive gate.
    private fun <T> locked(file: Path, block: () -> T): T = gate.read {
        synchronized(locks[Math.floorMod(file.hashCode(), locks.size)], block)
    }

    private fun record(file: Path, entry: Entry?) {
        val old = if (entry == null) entries.remove(file) else entries.put(file, entry)
        total.addAndGet((entry?.size ?: 0L) - (old?.size ?: 0L))
    }

    private fun delete(file: Path) {
        Files.deleteIfExists(file)
        record(file, null)
    }

    // Called under the exclusive gate, so no putIfAbsent can have a live temporary file.
    private fun reconcile(clearAll: Boolean = false): Boolean {
        val snapshot = HashMap<Path, Entry>()
        val toDelete = mutableListOf<Path>()
        val galleries = mutableSetOf<Path>()
        val retained = mutableSetOf<Path>()
        val cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24)
        if (!Files.notExists(root)) {
            Files.walk(root).use { paths ->
                paths.forEach { file ->
                    val name = file.fileName.toString()
                    when {
                        name.endsWith(".img") -> attributes(file)?.let {
                            snapshot[file] = it
                            if (!clearAll) retained.add(file.parent)
                        }
                        file.parent == root && galleryDirectory.matches(name) &&
                            Files.isDirectory(file, NOFOLLOW_LINKS) -> galleries.add(file)
                        file.parent in galleries && temporaryPage.matches(name) -> {
                            val entry = attributes(file) ?: return@forEach
                            if (clearAll || entry.modified.toMillis() < cutoff) toDelete.add(file)
                            else retained.add(file.parent)
                        }
                        file.parent in galleries -> retained.add(file.parent)
                    }
                }
            }
        }
        entries.clear()
        entries.putAll(snapshot)
        total.set(snapshot.values.sumOf { it.size })
        lastScan = clock()

        // Close the directory stream before deleting anything, especially on Windows.
        var success = true
        if (clearAll) toDelete.addAll(snapshot.keys)
        for (file in toDelete) {
            try {
                delete(file)
            } catch (e: IOException) {
                success = false
                log.warn("Cannot delete cached page $file", e)
            }
        }
        for (dir in galleries) {
            if (dir in retained) continue
            try {
                Files.deleteIfExists(dir)
            } catch (_: DirectoryNotEmptyException) {
                // Keep directories containing live pages or unrelated files.
            } catch (e: IOException) {
                success = false
                log.warn("Cannot remove empty cache directory $dir", e)
            }
        }
        return success
    }

    private fun initialize() {
        if (lastScan == null) gate.write {
            if (lastScan == null) {
                try {
                    reconcile()
                } catch (e: Exception) {
                    log.warn("Cannot index reading cache", e)
                    lastScan = clock()
                }
            }
        }
    }

    private fun <T> access(file: Path, fallback: T, action: () -> T): T {
        initialize()
        return try {
            locked(file, action)
        } catch (e: Exception) {
            log.debug("Cannot access cached page $file", e)
            fallback
        } finally {
            scheduleMaintenance()
        }
    }

    override fun get(gid: Long, index: Int, originImage: Boolean): ByteArray? =
        readValidated(cacheFile(gid, index, originImage), forDownload = false)

    fun getForDownload(gid: Long, index: Int, originImage: Boolean): ByteArray? =
        readValidated(cacheFile(gid, index, originImage), forDownload = true)

    internal fun readValidated(file: Path, forDownload: Boolean): ByteArray? = access(file, null) {
        val entry = attributes(file)
        record(file, entry)
        if (entry == null) return@access null
        val bytes = Files.readAllBytes(file)
        val valid = if (forDownload) PageImages.validDownload(bytes) else PageImages.complete(bytes)
        if (!valid) {
            delete(file)
            return@access null
        }
        val now = FileTime.fromMillis(System.currentTimeMillis())
        try {
            Files.setLastModifiedTime(file, now)
            record(file, entry.copy(modified = now))
        } catch (_: IOException) {
            // A timestamp update is optional for an otherwise readable page.
        }
        bytes
    }

    override fun putIfAbsent(gid: Long, index: Int, originImage: Boolean, bytes: ByteArray, expectedGeneration: Long) {
        val file = cacheFile(gid, index, originImage)
        access(file, Unit) {
            if (generation != expectedGeneration) return@access
            val existing = attributes(file)
            record(file, existing)
            if (existing != null) {
                // Rare collision: preserve a valid concurrent winner. A read exception aborts the write.
                if (PageImages.validDownload(Files.readAllBytes(file))) return@access
            } else if (!Files.notExists(file, NOFOLLOW_LINKS)) return@access
            Files.createDirectories(file.parent)
            val temp = Files.createTempFile(file.parent, "page-", ".tmp")
            try {
                Files.write(temp, bytes)
                val entry = checkNotNull(attributes(temp))
                try {
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
                }
                record(file, entry)
            } finally {
                Files.deleteIfExists(temp)
            }
        }
    }

    override fun discardFailedPage(
        gid: Long, index: Int, originImage: Boolean, failed: ByteArray, expectedGeneration: Long,
    ): ByteArray? = discardFailedPage(cacheFile(gid, index, originImage), failed, expectedGeneration)

    internal fun discardFailedPage(file: Path, failed: ByteArray, expectedGeneration: Long = generation): ByteArray? = access(file, null) {
        if (generation != expectedGeneration) return@access null
        val entry = attributes(file)
        record(file, entry)
        if (entry == null) return@access null
        val current = Files.readAllBytes(file)
        if (current.contentEquals(failed)) {
            delete(file)
            null
        } else current
    }

    fun sizeBytes(): Long {
        initialize()
        scheduleMaintenance()
        return gate.read { total.get() }
    }

    fun clear(): Boolean = gate.write {
        generation++
        try {
            reconcile(clearAll = true)
        } catch (e: Exception) {
            log.warn("Cannot clear reading cache", e)
            false
        }
    }

    private val maintenance = Any()
    private var running = false
    private var requested = false

    private fun due() = lastScan?.let { clock() - it >= interval } == true

    private fun scheduleMaintenance() {
        if (!due() && total.get() <= limit) return
        synchronized(maintenance) {
            if (running) {
                requested = true
                return
            }
            running = true
        }
        try {
            executor.execute(::maintain)
        } catch (failure: RuntimeException) {
            // No worker accepted this request. The next access rechecks both triggers.
            synchronized(maintenance) {
                running = false
                requested = false
            }
            log.warn("Cannot schedule reading cache maintenance", failure)
        }
    }

    private fun maintain() {
        do {
            try {
                if (due()) gate.write { if (due()) reconcile() }
                if (total.get() > limit) evict()
            } catch (e: Exception) {
                log.warn("Cannot maintain reading cache", e)
            }
            val again = synchronized(maintenance) {
                running = requested
                requested = false
                running
            }
        } while (again)
    }

    private fun evict() {
        val target = limit * 9 / 10
        val candidates = gate.read {
            if (total.get() <= limit) return
            entries.entries.map { it.key to it.value }
        }.sortedBy { it.second.modified }
        for ((file, snapshot) in candidates) {
            if (total.get() <= target) break
            locked(file) {
                // Identity also detects hits in the same filesystem timestamp tick.
                if (entries[file] !== snapshot) return@locked
                try {
                    val actual = attributes(file)
                    if (actual != snapshot) record(file, actual) else delete(file)
                } catch (e: IOException) {
                    log.debug("Cannot evict cached page $file", e)
                }
            }
        }
    }
}
