package com.hippo.ehviewer.desktop.ui

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sun.nio.file.ExtendedOpenOption
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.jetbrains.skia.Surface
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO

class ThumbnailCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dir get() = tmp.root.toPath()
    private fun png(width: Int = 3) = ByteArrayOutputStream().use {
        ImageIO.write(BufferedImage(width, 2, BufferedImage.TYPE_INT_ARGB), "png", it)
        it.toByteArray()
    }
    private fun bitmap(width: Int) = Surface.makeRasterN32Premul(width, 4).use { surface ->
        surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
    }

    @Test fun byteBudgetEvictsLeastRecentlyUsedAndSkipsOversizedImages() {
        val image = bitmap(4)
        val size = image.asSkiaBitmap().rowBytes.toLong() * image.height
        val memory = ThumbnailMemory(2 * size)
        memory.put("a", image)
        memory.put("b", bitmap(4))
        assertSame(image, memory["a"])
        memory.put("c", bitmap(4))
        assertNull(memory["b"])
        memory.put("oversized", bitmap(16))
        assertNull(memory["oversized"])
        assertSame(image, memory["a"])
        assertEquals(2 * size, memory.bytes)
        repeat(2000) {
            memory.put("url$it", bitmap(4))
            assertEquals(2 * size, memory.bytes)
        }
        assertNull(memory["a"])
        assertEquals(4, image.width)
        memory.clear()
        assertEquals(0L, memory.bytes)
        assertNull(memory["url1999"])
    }

    @Test fun cancellingFirstWaiterDoesNotCancelSharedDownload() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val cache = ThumbnailCache(dir) {
            calls.incrementAndGet()
            started.complete(Unit)
            release.await()
            png()
        }
        withTimeout(5000) {
            val first = async { cache.load("a") }
            started.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) { cache.load("a") }
            first.cancelAndJoin()
            release.complete(Unit)
            val image = second.await()
            assertNotNull(image)
            assertSame(image, cache.load("a"))
            assertEquals(1, calls.get())
        }
    }

    @Test fun httpIsCancelledOnlyAfterLastWaiterAndServerErrorsCanRetry() = runBlocking {
        val release = CountDownLatch(1)
        val active = CompletableDeferred<Call>()
        val calls = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val count = calls.incrementAndGet()
            if (count == 1) {
                active.complete(chain.call())
                release.await(5, TimeUnit.SECONDS)
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (count == 2) 503 else 200).message("test")
                .body(ResponseBody.create(null, png())).build()
        }.build()
        val url = "https://example.invalid/cover"
        val cache = ThumbnailCache(dir) { ThumbnailLoader.download(client, it) }
        try {
            withTimeout(5000) {
                val first = launch { cache.load(url) }
                val call = active.await()
                val other = launch(start = CoroutineStart.UNDISPATCHED) { cache.load(url) }
                first.cancelAndJoin()
                assertFalse(call.isCanceled())
                other.cancelAndJoin()
                assertTrue(call.isCanceled())
                release.countDown()
                assertNull(cache.load(url))
                assertNotNull(cache.load(url))
                assertEquals(3, calls.get())
            }
        } finally {
            release.countDown()
            client.dispatcher().executorService().shutdown()
        }
    }

    @Test fun scrollingLimitsConcurrentLoadsAndDropsCancelledQueue() = runBlocking {
        val count = AtomicInteger()
        val full = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val cache = ThumbnailCache(dir) {
            if (count.incrementAndGet() == 6) full.complete(Unit)
            release.await()
            null
        }
        withTimeout(5000) {
            val visible = List(6) { launch { cache.load("visible$it") } }
            full.await()
            val scrolledAway = List(100) {
                launch(start = CoroutineStart.UNDISPATCHED) { cache.load("removed$it") }
            }
            scrolledAway.forEach { it.cancelAndJoin() }
            release.complete(Unit)
            visible.joinAll()
            assertEquals(6, count.get())
        }
    }

    @Test fun lastWaiterLeavingCancelsWorkAndAllowsImmediateRetry() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val cache = ThumbnailCache(dir) {
            if (calls.incrementAndGet() == 1) {
                started.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            png()
        }
        withTimeout(5000) {
            val first = launch { cache.load("a") }
            started.await()
            first.cancelAndJoin()
            cancelled.await()
            assertNotNull(cache.load("a"))
            assertEquals(2, calls.get())
        }
    }

    @Test fun failedSharedRequestReleasesEveryWaiterAndCanRetry() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val cache = ThumbnailCache(dir) {
            if (calls.incrementAndGet() == 1) {
                release.await()
                throw IOException("offline")
            }
            png()
        }
        withTimeout(5000) {
            val pending = List(5) { async(start = CoroutineStart.UNDISPATCHED) { cache.load("a") } }
            release.complete(Unit)
            pending.forEach { assertNull(it.await()) }
            assertNotNull(cache.load("a"))
            assertEquals(2, calls.get())
        }
    }

    @Test fun clearPreventsOldResponseFromRepopulatingOrOverwritingNewCache() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val cache = ThumbnailCache(dir) {
            if (calls.incrementAndGet() == 1) {
                started.complete(Unit)
                release.await()
                png(1)
            } else png(2)
        }
        withTimeout(5000) {
            val old = async { cache.load("a") }
            started.await()
            assertTrue(cache.clear())
            val fresh = cache.load("a")
            assertEquals(2, fresh?.width)
            release.complete(Unit)
            assertEquals(1, old.await()?.width)
            assertSame(fresh, cache.load("a"))
            assertArrayEquals(png(2), Files.readAllBytes(cache.cacheFile("a")))
            assertEquals(2, calls.get())
        }
    }

    @Test fun clearDropsMemoryAndManagedFilesOnly() = runBlocking {
        val calls = AtomicInteger()
        val cache = ThumbnailCache(dir) { png(calls.incrementAndGet()) }
        val unrelated = Files.writeString(dir.resolve("notes.txt"), "keep")
        val stale = Files.createFile(dir.resolve("thumb-123.tmp"))
        assertEquals(1, cache.load("a")?.width)
        assertEquals(png(1).size.toLong(), cache.diskSizeBytes())
        assertTrue(cache.clear())
        assertEquals(0L, cache.diskSizeBytes())
        assertFalse(Files.exists(stale))
        assertEquals("keep", Files.readString(unrelated))
        assertEquals(2, cache.load("a")?.width)
    }

    @Test fun corruptDiskEntryAndInvalidResponseCanRecover() = runBlocking {
        val calls = AtomicInteger()
        val cache = ThumbnailCache(dir, memoryLimit = 0) {
            if (calls.incrementAndGet() == 1) byteArrayOf(1) else png()
        }
        Files.write(cache.cacheFile("url"), byteArrayOf(2))
        assertNull(cache.load("url"))
        assertFalse(Files.exists(cache.cacheFile("url")))
        assertNotNull(cache.load("url"))
        assertNotNull(cache.load("url"))
        assertEquals(2, calls.get())
    }

    @Test fun partialWriteAndFailedMoveNeverLeaveTemporaryFiles() = runBlocking {
        val cache = ThumbnailCache(dir, write = { file, _ ->
            Files.write(file, byteArrayOf(1))
            throw IOException("disk full")
        }) { png() }
        assertNotNull(cache.load("write"))
        assertFalse(Files.exists(cache.cacheFile("write")))
        val other = ThumbnailCache(dir) { png() }
        val target = Files.createDirectory(other.cacheFile("move"))
        val keep = Files.writeString(target.resolve("file"), "keep")
        assertNotNull(other.load("move"))
        assertEquals("keep", Files.readString(keep))
        assertTrue(Files.list(dir).use { files -> files.noneMatch { it.toString().endsWith(".tmp") } })
    }

    @Test fun diskLimitTrimsToNinetyPercentAndKeepsMemoryAndDiskHitsRecent() = runBlocking {
        val bytes = png()
        val size = bytes.size.toLong()
        val cache = ThumbnailCache(dir, diskLimit = 10 * size, clock = { 10000L }) { bytes }
        repeat(10) { assertNotNull(cache.load("pic$it")) }
        assertEquals(10 * size, cache.diskSizeBytes())
        cache.load("pic0")
        cache.load("pic10")
        assertEquals(9 * size, cache.diskSizeBytes())
        assertTrue(Files.exists(cache.cacheFile("pic0")))
        assertFalse(Files.exists(cache.cacheFile("pic1")))
        assertFalse(Files.exists(cache.cacheFile("pic2")))
        assertTrue(Files.exists(cache.cacheFile("pic10")))

        // Rebuild the index as after restart, then touch the oldest file via a disk hit.
        val oldest = cache.cacheFile("pic3")
        Files.setLastModifiedTime(oldest, FileTime.fromMillis(1000))
        val reopened = ThumbnailCache(dir, diskLimit = 10 * size) { key ->
            check(key != "pic3")
            bytes
        }
        assertEquals(9 * size, reopened.diskSizeBytes())
        assertNotNull(reopened.load("pic3"))
        reopened.load("pic11")
        reopened.load("pic12")
        assertEquals(9 * size, reopened.diskSizeBytes())
        assertTrue(Files.exists(oldest))
    }

    @Test fun initialAndHourlyMaintenanceRespectTemporaryFileAgeAndOwnership() = runBlocking {
        val day = TimeUnit.DAYS.toMillis(1)
        var now = 10 * day
        fun file(name: String, age: Long) = Files.write(dir.resolve(name), byteArrayOf(1)).also {
            Files.setLastModifiedTime(it, FileTime.fromMillis(now - age))
        }
        val expired = file("thumb-123.tmp", day + 1)
        val fresh = file("thumb-456.tmp", day)
        val unrelated = file("thumb-custom.tmp", 2 * day)
        val shared = file("1.img", 2 * day)
        val nested = Files.createDirectory(dir.resolve("thumb-789.tmp"))
        val cache = ThumbnailCache(dir, clock = { now }) { png() }
        assertEquals(1L, cache.diskSizeBytes())
        assertFalse(Files.exists(expired))
        assertTrue(Files.exists(fresh))
        now += 100
        val late = file("thumb-000.tmp", 2 * day)
        repeat(10) { cache.load("pic$it") }
        assertTrue(Files.exists(late))
        now += TimeUnit.HOURS.toMillis(1)
        cache.diskSizeBytes()
        assertFalse(Files.exists(fresh))
        assertFalse(Files.exists(late))
        assertTrue(Files.exists(unrelated))
        assertTrue(Files.exists(shared))
        assertTrue(Files.isDirectory(nested))
    }

    @Test fun lockedOldTempIsRetriedAfterWindowsReleasesIt() = runBlocking {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        var now = System.currentTimeMillis()
        val file = Files.write(dir.resolve("thumb-321.tmp"), byteArrayOf(3))
        Files.setLastModifiedTime(file, FileTime.fromMillis(now - TimeUnit.DAYS.toMillis(2)))
        val cache = ThumbnailCache(dir, clock = { now }) { png() }
        Files.newByteChannel(file, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE).use {
            assertEquals(1L, cache.diskSizeBytes())
            assertTrue(Files.exists(file))
        }
        now += TimeUnit.HOURS.toMillis(1)
        assertEquals(0L, cache.diskSizeBytes())
        assertFalse(Files.exists(file))
    }

    @Test fun oversizedImageIsDisplayedWithoutDisplacingOtherDiskEntries() = runBlocking {
        val bytes = png()
        val cache = ThumbnailCache(dir, diskLimit = bytes.size.toLong()) { if (it == "big") png(1000) else bytes }
        assertNotNull(cache.load("small"))
        assertEquals(1000, cache.load("big")?.width)
        assertEquals(bytes.size.toLong(), cache.diskSizeBytes())
        assertTrue(Files.exists(cache.cacheFile("small")))
        assertFalse(Files.exists(cache.cacheFile("big")))
    }
}
