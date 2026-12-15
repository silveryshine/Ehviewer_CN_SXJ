package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.desktop.DesktopBootstrap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

@Composable
fun Thumbnail(url: String?, modifier: Modifier = Modifier) {
    if (url.isNullOrBlank()) {
        Box(modifier.background(Color(0xFF303030)))
        return
    }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, url) {
        value = ThumbnailLoader.load(url)
    }
    Box(modifier.background(Color(0xFF303030)), contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}

/**
 * 缩略图缓存：内存 → 磁盘（%APPDATA%\EhViewer\thumbnails）→ 网络。
 * 磁盘文件按 URL 的 SHA-256 命名，原始图片字节直接保存。
 */
object ThumbnailLoader {

    private val memory = ConcurrentHashMap<String, ImageBitmap>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()
    private val logger = LoggerFactory.getLogger("EhViewer.Thumbnail")

    private val cacheDir: Path
        get() = DesktopBootstrap.get().configDirectory.resolve("thumbnails")

    suspend fun load(url: String): ImageBitmap? {
        memory[url]?.let { return it }

        val pending = inFlight[url]
        if (pending != null) {
            return pending.await()
        }
        val deferred = CompletableDeferred<ImageBitmap?>()
        val raced = inFlight.putIfAbsent(url, deferred)
        if (raced != null) {
            return raced.await()
        }

        return try {
            val bitmap = withContext(Dispatchers.IO) {
                loadFromDisk(url) ?: downloadAndCache(url)
            }
            if (bitmap != null) {
                memory[url] = bitmap
            }
            deferred.complete(bitmap)
            bitmap
        } catch (e: Throwable) {
            deferred.complete(null)
            null
        } finally {
            inFlight.remove(url, deferred)
        }
    }

    fun cacheSizeBytes(): Long {
        return try {
            if (!Files.isDirectory(cacheDir)) {
                0L
            } else {
                Files.list(cacheDir).use { stream ->
                    stream.filter { Files.isRegularFile(it) }
                        .mapToLong { runCatching { Files.size(it) }.getOrDefault(0L) }
                        .sum()
                }
            }
        } catch (e: Exception) {
            0L
        }
    }

    suspend fun clear() {
        memory.clear()
        withContext(Dispatchers.IO) {
            try {
                if (Files.isDirectory(cacheDir)) {
                    Files.list(cacheDir).use { stream ->
                        stream.forEach { file -> runCatching { Files.deleteIfExists(file) } }
                    }
                }
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    private fun loadFromDisk(url: String): ImageBitmap? {
        val file = cacheFile(url)
        if (!Files.isRegularFile(file)) {
            return null
        }
        return try {
            val bitmap = decode(Files.readAllBytes(file))
            if (bitmap == null) {
                Files.deleteIfExists(file)
            } else {
                logger.debug("thumbnail disk hit: {}", file.fileName)
            }
            bitmap
        } catch (e: Exception) {
            runCatching { Files.deleteIfExists(file) }
            null
        }
    }

    private fun downloadAndCache(url: String): ImageBitmap? {
        val bytes = try {
            val request = Request.Builder()
                .url(url)
                .header("Referer", "https://e-hentai.org/")
                .build()
            DesktopBootstrap.get().http().imageClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    logger.warn("thumbnail HTTP {} for {}", response.code(), url)
                    return null
                }
                response.body()?.bytes() ?: return null
            }
        } catch (e: Exception) {
            logger.warn("thumbnail request failed: {}", url, e)
            return null
        }

        val bitmap = decode(bytes) ?: run {
            logger.warn("thumbnail decode failed: {}", url)
            return null
        }
        writeCache(url, bytes)
        return bitmap
    }

    private fun decode(bytes: ByteArray): ImageBitmap? {
        return try {
            org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        } catch (e: Exception) {
            null
        }
    }

    private fun writeCache(url: String, bytes: ByteArray) {
        try {
            Files.createDirectories(cacheDir)
            val target = cacheFile(url)
            val temp = Files.createTempFile(cacheDir, "thumb-", ".tmp")
            Files.write(temp, bytes)
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Exception) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            // 缓存失败不影响显示
        }
    }

    private fun cacheFile(url: String): Path {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return cacheDir.resolve(digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) } + ".img")
    }
}
