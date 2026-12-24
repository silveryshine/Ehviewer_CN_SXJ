package com.hippo.ehviewer.desktop

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

class ReadPageCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private val cache = PageDiskCache({ tmp.root.toPath() })

    private val png = ByteArrayOutputStream().apply {
        ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", this)
    }.toByteArray()

    @Test fun downloadEvictsUndecodablePageWithIntactSignatureAndEndMarker() {
        val file = tmp.newFile("4_normal.img").toPath()
        val damaged = png.clone().apply { fill(0, 16, size - 12) }
        Files.write(file, damaged)
        assertArrayEquals(damaged, cache.readValidated(file, forDownload = false))
        assertNull(cache.readValidated(file, forDownload = true))
        assertFalse(Files.exists(file))
        assertNull(cache.readValidated(file, forDownload = true))
    }

    @Test fun failedDecodePreservesReplacementWithSameSizeAndTimestamp() {
        val file = tmp.newFile("4_normal.img").toPath()
        val damaged = png.clone().apply { fill(0, 16, size - 12) }
        Files.write(file, damaged)
        val snapshot = cache.readValidated(file, forDownload = false)!!
        val timestamp = Files.getLastModifiedTime(file)
        Files.write(file, png)
        Files.setLastModifiedTime(file, timestamp)
        assertArrayEquals(png, cache.discardFailedPage(file, snapshot))
        assertArrayEquals(png, Files.readAllBytes(file))
    }

    @Test fun failedDecodeDeletesIdenticalBytesOnly() {
        val damaged = png.clone().apply { fill(0, 16, size - 12) }
        val file = Files.write(tmp.newFile("4_normal.img").toPath(), damaged)
        assertNull(cache.discardFailedPage(file, damaged.clone()))
        assertFalse(Files.exists(file))
    }

    @Test fun onlyManagedImagesCountAndReconciliationIsDeferred() {
        val tasks = ArrayDeque<Runnable>()
        var time = 0L
        val disk = PageDiskCache({ tmp.root.toPath() }, executor = { tasks.add(it) }, clock = { time })
        val partial = Files.write(tmp.newFile("page-writing.tmp").toPath(), png)
        val other = Files.write(tmp.newFile("note.txt").toPath(), png)
        assertEquals(0L, disk.sizeBytes())
        Files.write(tmp.newFile("external.img").toPath(), png)
        disk.putIfAbsent(1, 1, false, png)
        assertEquals(png.size.toLong(), disk.sizeBytes())
        assertTrue(tasks.isEmpty())
        time += TimeUnit.MINUTES.toNanos(30)
        disk.sizeBytes()
        disk.sizeBytes()
        tasks.single().run()
        assertEquals(2L * png.size, disk.sizeBytes())
        assertTrue(disk.clear())
        assertEquals(0L, disk.sizeBytes())
        assertTrue(Files.exists(partial))
        assertTrue(Files.exists(other))
    }

    @Test fun clearRemovesFreshPageTempsAndOnlyEmptyGalleryDirectories() {
        val gallery = tmp.newFolder("123").toPath()
        val fresh = Files.createTempFile(gallery, "page-", ".tmp")
        val other = tmp.newFolder("456").toPath()
        val note = Files.writeString(other.resolve("page-writing.tmp"), "keep")
        val unrelated = tmp.newFolder("notes").toPath()
        val outside = Files.createTempFile(unrelated, "page-", ".tmp")
        val rootTemp = Files.createTempFile(tmp.root.toPath(), "page-", ".tmp")
        cache.putIfAbsent(123, 1, false, png)
        assertTrue(Files.exists(fresh))
        assertTrue(cache.clear())
        assertFalse(Files.exists(gallery))
        assertEquals("keep", Files.readString(note))
        assertTrue(Files.exists(outside))
        assertTrue(Files.exists(rootTemp))
        assertEquals(0L, cache.sizeBytes())
        cache.putIfAbsent(123, 1, false, png)
        assertArrayEquals(png, cache.get(123, 1, false))
    }

    @Test fun initialAndPeriodicScansOnlyRemoveExpiredPageTemps() {
        val tasks = ArrayDeque<Runnable>()
        var time = 0L
        val disk = PageDiskCache({ tmp.root.toPath() }, executor = { tasks.add(it) }, clock = { time })
        val gallery = tmp.newFolder("321").toPath()
        val old = FileTime.fromMillis(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(25))
        val stale = Files.setLastModifiedTime(Files.createTempFile(gallery, "page-", ".tmp"), old)
        val recent = Files.createTempFile(gallery, "page-", ".tmp")
        assertEquals(0L, disk.sizeBytes())
        assertFalse(Files.exists(stale))
        assertTrue(Files.exists(recent))
        Files.setLastModifiedTime(recent, old)
        time += TimeUnit.MINUTES.toNanos(30)
        disk.sizeBytes()
        tasks.single().run()
        assertFalse(Files.exists(gallery))
        assertEquals(0L, disk.sizeBytes())
    }

    @Test fun corruptCollisionIsReplacedButValidWinnerIsKept() {
        val dir = tmp.newFolder("11").toPath()
        val file = Files.write(dir.resolve("4_normal.img"), byteArrayOf(1))
        assertEquals(1L, cache.sizeBytes())
        cache.putIfAbsent(11, 4, false, png)
        assertArrayEquals(png, Files.readAllBytes(file))
        assertEquals(png.size.toLong(), cache.sizeBytes())
        val damaged = png.clone().apply { fill(0, 16, size - 12) }
        cache.putIfAbsent(11, 4, false, damaged)
        assertArrayEquals(png, Files.readAllBytes(file))
        Files.write(file, damaged)
        cache.putIfAbsent(11, 4, false, png)
        assertArrayEquals(png, Files.readAllBytes(file))
        assertNull(cache.discardFailedPage(11, 4, false, png))
        assertEquals(0L, cache.sizeBytes())
    }

    @Test fun rejectedMaintenanceRetriesReconciliationAndEvictionOnNextAccess() {
        var time = 0L
        var submissions = 0
        val disk = PageDiskCache({ tmp.root.toPath() }, limit = png.size * 2L, executor = {
            if (++submissions == 1) throw java.util.concurrent.RejectedExecutionException()
            it.run()
        }, clock = { time })
        assertEquals(0L, disk.sizeBytes())
        repeat(3) { Files.write(tmp.newFile("$it.img").toPath(), png) }
        time += TimeUnit.MINUTES.toNanos(30)
        assertEquals(0L, disk.sizeBytes())
        assertEquals(png.size.toLong(), disk.sizeBytes())
        assertEquals(2, submissions)
        assertEquals(1, tmp.root.listFiles()!!.size)
    }

    @Test fun singleEvictionRechecksChangedFilesAndStopsAtLowWatermark() {
        val tasks = ArrayDeque<Runnable>()
        val dir = tmp.newFolder("12").toPath()
        val files = (0..10).map { i ->
            Files.write(dir.resolve("${i}_normal.img"), png).also {
                Files.setLastModifiedTime(it, FileTime.fromMillis(10000L * (i + 1)))
            }
        }
        val disk = PageDiskCache({ tmp.root.toPath() }, limit = 10L * png.size, executor = { tasks.add(it) })
        assertEquals(11L * png.size, disk.sizeBytes())
        assertArrayEquals(png, disk.get(12, 0, false))
        // Change the oldest remaining file outside the cache, after it was indexed.
        Files.setLastModifiedTime(files[1], FileTime.fromMillis(System.currentTimeMillis()))
        tasks.single().run()
        assertEquals(9L * png.size, disk.sizeBytes())
        assertTrue(Files.exists(files[0]))
        assertTrue(Files.exists(files[1]))
        assertFalse(Files.exists(files[2]))
        assertFalse(Files.exists(files[3]))
    }

    @Test fun clearInvalidatesLateWritesAndPendingEviction() {
        val tasks = ArrayDeque<Runnable>()
        val disk = PageDiskCache({ tmp.root.toPath() }, limit = png.size.toLong(), executor = { tasks.add(it) })
        val before = disk.generation
        disk.putIfAbsent(1, 1, false, png)
        disk.putIfAbsent(1, 2, false, png)
        assertTrue(disk.clear())
        disk.putIfAbsent(1, 1, false, png, before)
        disk.putIfAbsent(1, 2, false, png)
        tasks.single().run()
        assertNull(disk.get(1, 1, false))
        assertArrayEquals(png, disk.get(1, 2, false))
        assertEquals(png.size.toLong(), disk.sizeBytes())
    }

    @Test fun staleDecoderCannotDeleteIdenticalBytesPublishedAfterClear() {
        cache.putIfAbsent(1, 4, false, png)
        val before = cache.generation
        val failed = cache.get(1, 4, false)!!
        assertTrue(cache.clear())
        cache.putIfAbsent(1, 4, false, png)
        assertNull(cache.discardFailedPage(1, 4, false, failed, before))
        assertArrayEquals(png, cache.get(1, 4, false))
        assertEquals(png.size.toLong(), cache.sizeBytes())
    }

    @Test fun concurrentWritesAndClearKeepAccountingConsistent() {
        val pool = Executors.newFixedThreadPool(6)
        try {
            val jobs = (0 until 100).map { n ->
                pool.submit {
                    if (n % 17 == 0) cache.clear()
                    else cache.putIfAbsent(1, n % 8, false, png)
                }
            }
            jobs.forEach { it.get(10, TimeUnit.SECONDS) }
            val files = Files.walk(tmp.root.toPath()).use { paths -> paths.filter { Files.isRegularFile(it) }.toList() }
            assertTrue(files.all { it.toString().endsWith(".img") })
            assertEquals(files.sumOf { Files.size(it) }, cache.sizeBytes())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun downloadKeepsValidPage() {
        val file = Files.write(tmp.newFile("4_origin.img").toPath(), png)
        assertArrayEquals(png, cache.readValidated(file, forDownload = true))
        assertArrayEquals(png, Files.readAllBytes(file))
    }
}
