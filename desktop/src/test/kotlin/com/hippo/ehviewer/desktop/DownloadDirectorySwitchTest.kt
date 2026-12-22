package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.client.parser.GalleryPageParser
import com.hippo.ehviewer.core.repo.CoreRepositories
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import com.hippo.ehviewer.desktop.platform.NioStorageRef
import com.hippo.ehviewer.desktop.ui.LibraryLocalFiles
import com.hippo.ehviewer.spider.DownloadEngine
import com.hippo.ehviewer.spider.PageFetcher
import com.hippo.ehviewer.spider.SpiderDen
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

class DownloadDirectorySwitchTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.root.toPath() }
    private val config by lazy { root.resolve("config") }
    private val a by lazy { root.resolve("A") }
    private val b by lazy { root.resolve("B") }
    private val previous = CoreRepositories.get()
    private lateinit var platform: DesktopPlatform
    private lateinit var engine: DownloadEngine
    private val item = LibraryItem(42).apply {
        title = "gallery"
        token = "0123456789"
        pages = 1
        sourcePath = "gallery"
    }
    private fun png(width: Int) = ByteArrayOutputStream().apply {
        ImageIO.write(BufferedImage(width, 2, BufferedImage.TYPE_INT_RGB), "png", this)
    }.toByteArray()
    private val normal = png(2)
    private val original = png(4)
    private val release = CountDownLatch(1)
    private var beforeFetch: () -> Unit = {}
    private val fetcher = object : PageFetcher {
        override fun fetchPTokens(url: String, referer: String) = listOf("0123456789")
        override fun fetchPage(pageUrl: String, gid: Long, galleryToken: String) =
            GalleryPageParser.Result().apply {
                imageUrl = "normal"
                originImageUrl = "origin"
            }
        override fun fetchDetail(detailUrl: String) = error("unexpected detail")
        override fun fetchPageApi(gid: Long, index: Int, pToken: String, showKey: String, previousPToken: String?) =
            error("unexpected api")
        override fun fetchImage(imageUrl: String, referer: String): ByteArray {
            beforeFetch()
            return if (imageUrl == "origin") original else normal
        }
    }

    @Before fun prepare() {
        platform = DesktopPlatform(config, a)
        CoreRepositories.init(platform.repositories)
        platform.repositories.downloads().putDirname(42, "gallery")
        platform.repositories.library().upsert(item)
        engine = platform.downloads.get(fetcher, null)
    }

    @After fun close() {
        release.countDown()
        engine.close()
        assertTrue(engine.awaitTermination(5, TimeUnit.SECONDS))
        platform.close()
        CoreRepositories.init(previous)
    }

    private fun finished(): DownloadInfo {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < deadline) {
            val info = platform.repositories.downloads().get(42)!!
            check(info.state != DownloadInfo.STATE_FAILED)
            if (info.state == DownloadInfo.STATE_FINISH && engine.pauseAndAwait(42, 5, TimeUnit.SECONDS)) return info
            Thread.sleep(10)
        }
        error("download timed out")
    }

    @Test fun liveEngineAndReaderUseNewRootForRepairAndBothReplacements() {
        val old = Files.createDirectories(a.resolve("gallery"))
        Files.write(old.resolve("00000001.png"), original)
        Files.writeString(old.resolve(".ehviewer"), "keep")
        platform.updateDownloadDirectory(b)
        assertSame(engine, platform.downloads.get())
        engine.enqueue(item, null, false)
        finished()
        val dir = SpiderDen.getExistingGalleryDownloadDir(platform.storage(), item) as NioStorageRef
        assertEquals(b.resolve("gallery"), dir.path)
        val page = dir.path.resolve("00000001.png")
        assertArrayEquals(normal, Files.readAllBytes(page))
        assertTrue(Files.exists(dir.path.resolve(".ehviewer")))
        Files.delete(page)
        engine.enqueue(item, null, false)
        finished()
        assertEquals(setOf(0), LibraryLocalFiles.completePages(dir.children().toList()))
        engine.redownload(item, null, true)
        val done = finished()
        assertArrayEquals(original, Files.readAllBytes(page))
        engine.redownload(done, null, false)
        finished()
        assertArrayEquals(normal, Files.readAllBytes(page))
        assertArrayEquals(original, Files.readAllBytes(old.resolve("00000001.png")))
        assertEquals("keep", Files.readString(old.resolve(".ehviewer")))
        DesktopPlatform(config, a).use { assertEquals(b, it.currentDownloadDirectory()) }
    }

    @Test fun enqueueCannotObserveHalfSwitchedStorage() {
        val entered = CountDownLatch(1)
        val enqueuing = CountDownLatch(1)
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val next = com.hippo.ehviewer.desktop.platform.NioStorage(b)
            val switching = executor.submit {
                platform.downloads.switchStorage(next) {
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val queued = executor.submit {
                enqueuing.countDown()
                engine.redownload(item, null, false)
            }
            assertTrue(enqueuing.await(5, TimeUnit.SECONDS))
            assertThrows(java.util.concurrent.TimeoutException::class.java) { queued.get(100, TimeUnit.MILLISECONDS) }
            release.countDown()
            switching.get(5, TimeUnit.SECONDS)
            queued.get(5, TimeUnit.SECONDS)
            finished()
            assertArrayEquals(normal, Files.readAllBytes(b.resolve("gallery/00000001.png")))
            assertFalse(Files.exists(a.resolve("gallery/00000001.png")))
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun busyDrainingAndPausedTasksBlockSwitch() {
        val started = CountDownLatch(1)
        beforeFetch = {
            started.countDown()
            check(release.await(10, TimeUnit.SECONDS))
        }
        engine.enqueue(item, null, false)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertThrows(IllegalStateException::class.java) { platform.updateDownloadDirectory(b) }
        engine.pause(42)
        assertThrows(IllegalStateException::class.java) { platform.updateDownloadDirectory(b) }
        release.countDown()
        assertTrue(engine.pauseAndAwait(42, 5, TimeUnit.SECONDS))
        assertThrows(IllegalStateException::class.java) { platform.updateDownloadDirectory(b) }
        assertEquals(a, platform.currentDownloadDirectory())
        assertNull(readTargetDownloadDirectory(config))
        engine.resume(42)
        finished()
        assertTrue(Files.exists(a.resolve("gallery/00000001.png")))
        platform.updateDownloadDirectory(b)
        assertEquals(b, platform.currentDownloadDirectory())
    }
}
