package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.spider.PageCacheReader
import com.hippo.ehviewer.desktop.platform.PageImages
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

internal interface ReaderPageStore : PageCacheReader {
    fun put(gid: Long, index: Int, originImage: Boolean, bytes: ByteArray)
    fun remove(gid: Long, index: Int, originImage: Boolean)
}

/**
 * 在线阅读页缓存：与正式下载目录分离，不创建下载记录。
 * 下载任务通过 PageCacheReader 优先复用同 gid / 页 / 档位的缓存。
 */
internal object ReadPageCache : ReaderPageStore {

    private const val MAX_BYTES = 1L * 1024 * 1024 * 1024

    // Serialize validation and eviction with publication of a replacement for the same page.
    private val locks = Array(64) { Any() }
    private fun lockFor(file: Path) = locks[Math.floorMod(file.hashCode(), locks.size)]

    private val cacheDir: Path
        get() = DesktopBootstrap.get().configDirectory.resolve("read_cache")

    private fun cacheFile(gid: Long, index: Int, origin: Boolean): Path {
        val mode = if (origin) "origin" else "normal"
        return cacheDir.resolve(gid.toString()).resolve("${index}_$mode.img")
    }

    override fun get(gid: Long, index: Int, originImage: Boolean): ByteArray? =
        readValidated(cacheFile(gid, index, originImage), forDownload = false)

    fun getForDownload(gid: Long, index: Int, originImage: Boolean): ByteArray? =
        readValidated(cacheFile(gid, index, originImage), forDownload = true)

    internal fun readValidated(file: Path, forDownload: Boolean): ByteArray? = synchronized(lockFor(file)) {
        if (!Files.isRegularFile(file)) {
            return null
        }
        try {
            val bytes = Files.readAllBytes(file)
            val valid = if (forDownload) PageImages.validDownload(bytes) else PageImages.complete(bytes)
            if (!valid) {
                Files.deleteIfExists(file)
                return null
            }
            Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()))
            bytes
        } catch (e: Exception) {
            null
        }
    }

    override fun put(gid: Long, index: Int, originImage: Boolean, bytes: ByteArray) {
        try {
            val file = cacheFile(gid, index, originImage)
            Files.createDirectories(file.parent)
            val temp = Files.createTempFile(file.parent, "page-", ".tmp")
            Files.write(temp, bytes)
            synchronized(lockFor(file)) {
                try {
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (e: Exception) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
                }
            }
            evictIfNeeded()
        } catch (e: Exception) {
            // cache failure must not break reading
        }
    }

    override fun remove(gid: Long, index: Int, originImage: Boolean) {
        runCatching { Files.deleteIfExists(cacheFile(gid, index, originImage)) }
    }

    fun sizeBytes(): Long {
        return try {
            if (!Files.isDirectory(cacheDir)) {
                0L
            } else {
                Files.walk(cacheDir).use { stream ->
                    stream.filter { Files.isRegularFile(it) }
                        .mapToLong { runCatching { Files.size(it) }.getOrDefault(0L) }
                        .sum()
                }
            }
        } catch (e: Exception) {
            0L
        }
    }

    fun clear() {
        try {
            if (Files.isDirectory(cacheDir)) {
                Files.walk(cacheDir).use { stream ->
                    stream.sorted(Comparator.reverseOrder())
                        .forEach { runCatching { Files.deleteIfExists(it) } }
                }
            }
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun evictIfNeeded() {
        if (sizeBytes() <= MAX_BYTES) {
            return
        }
        try {
            val files = Files.walk(cacheDir).use { stream ->
                stream.filter { Files.isRegularFile(it) }
                    .sorted(Comparator.comparingLong { runCatching { Files.getLastModifiedTime(it).toMillis() }.getOrDefault(0L) })
                    .toList()
            }
            var total = files.sumOf { runCatching { Files.size(it) }.getOrDefault(0L) }
            for (file in files) {
                if (total <= MAX_BYTES * 9 / 10) {
                    break
                }
                val size = runCatching { Files.size(file) }.getOrDefault(0L)
                if (runCatching { Files.deleteIfExists(file) }.getOrDefault(false)) {
                    total -= size
                }
            }
        } catch (e: Exception) {
            // ignore
        }
    }
}
