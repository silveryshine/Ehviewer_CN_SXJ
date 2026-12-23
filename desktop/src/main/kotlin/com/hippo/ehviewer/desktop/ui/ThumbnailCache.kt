package com.hippo.ehviewer.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import org.slf4j.LoggerFactory
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat

/** Decoded pixels are owned jointly with visible cells. Eviction only drops the cache reference. */
internal class ThumbnailMemory(private val limit: Long) {
    private val images = LinkedHashMap<String, ImageBitmap>(32, 0.75f, true)
    var bytes = 0L
        private set

    private fun size(image: ImageBitmap) = image.asSkiaBitmap().rowBytes.toLong() * image.height

    operator fun get(url: String) = images[url]

    fun put(url: String, image: ImageBitmap) {
        val weight = size(image)
        images.remove(url)?.let { bytes -= size(it) }
        if (weight <= 0 || weight > limit) return
        val oldest = images.values.iterator()
        while (bytes > limit - weight) {
            bytes -= size(oldest.next())
            oldest.remove()
        }
        images[url] = image
        bytes += weight
    }

    fun clear() {
        images.clear()
        bytes = 0
    }
}

internal class ThumbnailCache(
    private val directory: Path,
    memoryLimit: Long = 64L * 1024 * 1024,
    private val write: (Path, ByteArray) -> Unit = { file, bytes -> Files.write(file, bytes) },
    diskLimit: Long = ThumbnailDiskIndex.DEFAULT_LIMIT,
    clock: () -> Long = System::currentTimeMillis,
    private val fetch: suspend (String) -> ByteArray?,
) {
    private val log = LoggerFactory.getLogger("EhViewer.Thumbnail")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(6)
    private val memory = ThumbnailMemory(memoryLimit)
    private val flights = mutableMapOf<String, Flight>()
    private val disk = Mutex()
    private val index = ThumbnailDiskIndex(directory, disk, scope, diskLimit, clock)

    private inner class Flight(url: String) {
        var waiters = 0
        val task = scope.async(start = CoroutineStart.LAZY) {
            try {
                slots.withPermit { readOrFetch(url, this@Flight) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                log.debug("Thumbnail load failed", failure)
                null
            }
        }
    }

    suspend fun load(url: String): ImageBitmap? {
        currentCoroutineContext().ensureActive()
        val flight = synchronized(flights) {
            memory[url]?.let { bitmap ->
                // Never wait on file IO on the UI thread. A hit only updates in-memory recency.
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    disk.withLock { index.memoryHit(cacheFile(url)) }
                }
                return bitmap
            }
            val current = flights[url]?.takeUnless { it.task.isCompleted }
                ?: Flight(url).also { flights[url] = it }
            current.waiters++
            current
        }
        return try {
            flight.task.await()
        } finally {
            val last = synchronized(flights) {
                flight.waiters--
                if (flight.waiters == 0) flights.remove(url, flight)
                flight.waiters == 0
            }
            if (last) flight.task.cancel()
        }
    }

    private fun current(url: String, flight: Flight) = synchronized(flights) { flights[url] === flight }

    private suspend fun readOrFetch(url: String, flight: Flight): ImageBitmap? {
        val file = cacheFile(url)
        val cached = disk.withLock {
            index.schedule()
            if (current(url, flight) && Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                try {
                    Files.readAllBytes(file).also { index.accessed(file) }
                } catch (_: java.io.IOException) {
                    null
                }
            } else null
        }
        val fromDisk = cached?.let(::decode)
        if (cached != null && fromDisk == null) {
            disk.withLock {
                if (current(url, flight)) runCatching {
                    Files.deleteIfExists(file)
                    index.removed(file)
                }
            }
        }
        currentCoroutineContext().ensureActive()
        val bitmap = fromDisk ?: run {
            val bytes = fetch(url) ?: return null
            currentCoroutineContext().ensureActive()
            val image = decode(bytes) ?: return null
            disk.withLock {
                if (current(url, flight)) writeCache(file, bytes)
            }
            image
        }
        synchronized(flights) {
            if (flights[url] === flight) memory.put(url, bitmap)
        }
        return bitmap
    }

    private fun decode(bytes: ByteArray): ImageBitmap? = try {
        Image.makeFromEncoded(bytes).use { it.toComposeImageBitmap() }
    } catch (_: Exception) {
        null
    }

    private fun writeCache(file: Path, bytes: ByteArray) {
        if (bytes.size > index.limit) return
        try {
            Files.createDirectories(directory)
            val temp = Files.createTempFile(directory, "thumb-", ".tmp")
            try {
                write(temp, bytes)
                try {
                    Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp, file, REPLACE_EXISTING)
                }
                index.accessed(file, written = true)
            } finally {
                Files.deleteIfExists(temp)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            log.debug("Cannot save thumbnail {}", file.fileName, error)
        }
    }

    internal fun cacheFile(url: String): Path {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return directory.resolve(HexFormat.of().formatHex(digest) + ".img")
    }

    suspend fun diskSizeBytes(): Long = withContext(Dispatchers.IO) {
        disk.withLock { index.schedule() }?.join()
        try {
            index.managedFiles().sumOf { file ->
                if (Files.isRegularFile(file, NOFOLLOW_LINKS)) runCatching { Files.size(file) }.getOrDefault(0L) else 0L
            }
        } catch (error: Exception) {
            log.debug("Cannot measure thumbnail cache", error)
            0L
        }
    }

    suspend fun clear(): Boolean = withContext(Dispatchers.IO) {
        disk.withLock {
            index.reset()
            // Outstanding callers can still display their results, but cannot publish to either cache.
            synchronized(flights) {
                flights.clear()
                memory.clear()
            }
            var success = true
            try {
                for (file in index.managedFiles()) {
                    if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) continue
                    try {
                        Files.deleteIfExists(file)
                    } catch (error: Exception) {
                        success = false
                        log.warn("Cannot clear thumbnail {}", file.fileName, error)
                    }
                }
            } catch (error: Exception) {
                log.warn("Cannot clear thumbnail directory", error)
                success = false
            }
            success
        }
    }
}
