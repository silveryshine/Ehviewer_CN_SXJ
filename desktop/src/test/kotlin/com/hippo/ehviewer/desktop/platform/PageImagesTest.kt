package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.desktop.ui.LibraryLocalFiles
import com.hippo.ehviewer.spider.SpiderDen
import com.hippo.ehviewer.spider.SpiderQueen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.Base64
import javax.imageio.ImageIO

class PageImagesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun image(format: String) = ByteArrayOutputStream().apply {
        check(ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), format, this))
    }.toByteArray()

    @Test fun detectsTruncatedPagesAcrossFormats() {
        val file = tmp.newFile().toPath()
        val webp = Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA")
        for (bytes in listOf(image("jpg"), image("png"), image("gif"), webp)) {
            Files.write(file, bytes)
            assertTrue(PageImages.complete(file))
            assertTrue(PageImages.validDownload(bytes))
            val partial = bytes.copyOf(bytes.size - 1)
            Files.write(file, partial)
            assertFalse(PageImages.complete(file))
            assertFalse(PageImages.validDownload(partial))
        }
    }

    @Test fun interruptionBeforeRenameLeavesOldPageAndCleansTemp() {
        val dir = tmp.newFolder().toPath()
        val file = Files.writeString(dir.resolve("00000001.png"), "old")
        assertThrows(IOException::class.java) {
            NioStorageRef(file).writeImageAtomically(image("png")) {
                assertEquals("old", Files.readString(file))
                assertTrue(Files.list(dir).use { files -> files.anyMatch { it.toString().endsWith(".part") } })
                true
            }
        }
        assertEquals("old", Files.readString(file))
        assertEquals(1L, Files.list(dir).use { it.count() })
    }

    @Test fun failedRenamePreservesTargetAndCleansTemp() {
        val dir = tmp.newFolder().toPath()
        val conflict = Files.createDirectory(dir.resolve("00000001.png"))
        val marker = Files.writeString(conflict.resolve("keep"), "untouched")
        assertThrows(IOException::class.java) {
            NioStorageRef(conflict).writeImageAtomically(image("png")) { false }
        }
        assertEquals("untouched", Files.readString(marker))
        assertEquals(1L, Files.list(dir).use { it.count() })
    }

    @Test fun invalidResponseNeverCreatesFinalPage() {
        val dir = tmp.newFolder().toPath()
        val file = NioStorageRef(dir.resolve("00000001.png"))
        for (invalid in listOf(byteArrayOf(), image("png").copyOf(40), "<html>error</html>".toByteArray())) {
            assertThrows(IOException::class.java) { file.writeImageAtomically(invalid) { false } }
            assertFalse(file.exists())
        }
    }

    @Test fun completionRepairsOnlyBrokenPagesAndSkipsThemOnNextRun() {
        val storage = NioStorage(tmp.newFolder().toPath())
        val info = GalleryInfo().apply { gid = 123L; title = "repair"; pages = 4 }
        val dir = SpiderDen.getGalleryDownloadDir(storage, info) as NioStorageRef
        Files.createDirectories(dir.path)
        val good = image("jpg")
        val png = image("png")
        val first = Files.write(dir.path.resolve("00000001.jpg"), good)
        Files.createFile(dir.path.resolve("00000002.png"))
        Files.write(dir.path.resolve("00000003.jpg"), good.copyOf(good.size - 2))
        Files.write(dir.path.resolve(".00000004.png-123.part"), png)
        fun missing() = LibraryLocalFiles.missingPages(4, LibraryLocalFiles.completePages(dir.children().asList()))
        assertEquals(setOf(1, 2, 3), missing())
        val requested = mutableListOf<Int>()
        repeat(2) {
            SpiderQueen(storage, info, null, 1, false, { _, index, _ ->
                requested.add(index)
                png
            }).use { queen ->
                queen.downloadAll(object : SpiderQueen.DownloadListener {
                    override fun onFinished(success: Int, failed: Int) {
                        assertEquals(4, success)
                        assertEquals(0, failed)
                    }
                })
            }
            assertTrue(missing().isEmpty())
            assertEquals(listOf(1, 2, 3), requested)
            assertArrayEquals(good, Files.readAllBytes(first))
            assertArrayEquals(png, Files.readAllBytes(dir.path.resolve("00000002.png")))
            assertEquals("00000003.png", SpiderDen.findImageFile(dir, 2).name())
        }
    }
}
