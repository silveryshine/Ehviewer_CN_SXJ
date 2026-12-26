package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.core.repo.CoreRepositories
import com.hippo.ehviewer.core.util.SparseArray
import com.hippo.ehviewer.spider.SpiderDen
import com.hippo.ehviewer.spider.SpiderInfo
import com.sun.nio.file.ExtendedOpenOption
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.TimeUnit

class SpiderMetadataTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.root.toPath() }
    private val storage by lazy { NioStorage(root) }
    private val gallery = GalleryInfo().apply {
        gid = 123456
        token = "abcdef1234"
        title = "test"
        pages = 3
    }
    private val den by lazy { SpiderDen(storage, gallery) }
    private val file by lazy { den.downloadDir.child(SpiderInfo.SPIDER_INFO_FILENAME) as NioStorageRef }

    private fun snapshot() = SpiderInfo().apply {
        gid = gallery.gid
        token = gallery.token
        pages = gallery.pages
        pTokenMap = SparseArray<String>().apply { put(0, "1111111111") }
    }

    @Test fun invalidHeaderAndInterruptedBodyKeepPreviousBytes() {
        snapshot().writeNewSpiderInfoToLocal(den)
        val bytes = Files.readAllBytes(file.path)
        val invalid = listOf(
            snapshot().apply { token = null },
            snapshot().apply { token = "bad\nheader" },
            snapshot().apply { pages = 0 },
            snapshot().apply { pTokenMap.put(1, "bad\nline") },
        )
        invalid.forEach { info ->
            assertThrows(IOException::class.java) { info.writeNewSpiderInfoToLocal(den) }
            assertArrayEquals(bytes, Files.readAllBytes(file.path))
        }
        assertThrows(IOException::class.java) {
            file.writeMetadataAtomically {
                it.write("VERSION2\n".toByteArray())
                throw IOException("disk full")
            }
        }
        assertArrayEquals(bytes, Files.readAllBytes(file.path))
        assertEquals(1L, Files.list(file.path.parent).use { it.count() })
    }

    @Test fun lateDownloadAndReaderPreserveEachOthersChanges() {
        snapshot().writeNewSpiderInfoToLocal(den)
        val earlier = SpiderInfo.read(file)
        val later = SpiderInfo.read(file)
        later.pTokenMap.put(1, "2222222222")
        later.writeNewSpiderInfoToLocal(den)
        SpiderInfo.saveProgress(file, gallery, 2)
        earlier.pTokenMap.put(2, "3333333333")
        earlier.writeNewSpiderInfoToLocal(den)
        val result = SpiderInfo.read(file)
        assertEquals(2, result.startPage)
        assertEquals(3, result.pTokenMap.size())
        assertEquals("2222222222", result.pTokenMap.get(1))
        assertEquals(0, SpiderInfo.readHeader(file).pTokenMap.size())
        SpiderInfo.saveProgress(file, gallery, 0)
        assertEquals(0, SpiderInfo.read(file).startPage)
        assertEquals(3, SpiderInfo.read(file).pTokenMap.size())
    }

    @Test fun unsupportedOrUnrelatedMetadataIsNeverReplaced() {
        snapshot().writeNewSpiderInfoToLocal(den)
        val other = snapshot().apply { gid = 789 }
        assertThrows(IOException::class.java) { other.writeNewSpiderInfoToLocal(den) }
        assertEquals(gallery.gid, SpiderInfo.read(file).gid)
        Files.writeString(file.path, "unsupported")
        assertThrows(IOException::class.java) { snapshot().writeNewSpiderInfoToLocal(den) }
        assertThrows(IOException::class.java) { SpiderInfo.saveProgress(file, gallery, 1) }
        assertEquals("unsupported", Files.readString(file.path))
    }

    @Test fun windowsSharingViolationLeavesOldProgressAndTokens() {
        Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        snapshot().writeNewSpiderInfoToLocal(den)
        Files.newByteChannel(file.path, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE).use {
            assertThrows(IOException::class.java) { SpiderInfo.saveProgress(file, gallery, 1) }
        }
        assertEquals(0, SpiderInfo.read(file).startPage)
        assertEquals("1111111111", SpiderInfo.read(file).pTokenMap.get(0))
        assertEquals(1L, Files.list(file.path.parent).use { it.count() })
    }

    @Test fun processDeathDuringWritePreservesLastCompleteMetadata() {
        snapshot().writeNewSpiderInfoToLocal(den)
        val loader = javaClass.classLoader
        val classpath = if (loader is URLClassLoader) {
            loader.urLs.joinToString(File.pathSeparator) { File(it.toURI()).path }
        } else System.getProperty("java.class.path")
        val log = tmp.newFile()
        val child = ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", classpath, InterruptedMetadataWrite::class.java.name, file.path.toString(),
        ).redirectErrorStream(true).redirectOutput(log).start()
        try {
            assertTrue(child.waitFor(20, TimeUnit.SECONDS))
            assertEquals(log.readText(), 42, child.exitValue())
        } finally {
            if (child.isAlive) child.destroyForcibly().waitFor()
        }
        assertEquals("1111111111", SpiderInfo.read(file).pTokenMap.get(0))
        SpiderInfo.saveProgress(file, gallery, 2)
        assertEquals(2, SpiderInfo.read(file).startPage)
    }

    @Test fun longTitleFitsStagingAndExistingMappingStillWins() {
        val previous = CoreRepositories.get()
        SqliteRepositories(root.resolve("test.db")).use { repos ->
            CoreRepositories.init(repos)
            try {
                gallery.title = "中文\u0001🚀".repeat(200) + "... "
                assertTrue(den.prepareDownloadStorage())
                val dir = (den.downloadDir as NioStorageRef).path
                assertTrue(dir.fileName.toString().startsWith("123456-中文_🚀"))
                val staged = Files.createDirectories(dir.resolve(".eh-redownload-${java.util.UUID.randomUUID()}/new"))
                val page = Files.createTempFile(staged, ".00000001.webp-", ".part")
                assertTrue(Files.isRegularFile(page))
                // Seed a separate gallery. Ordinary writes must not remap the newly created one.
                val legacyGallery = GalleryInfo().apply { gid = 123457; title = "new title" }
                val legacy = Files.createDirectory(root.resolve("123457-old gallery"))
                repos.downloads().putDirname(legacyGallery.gid, legacy.fileName.toString())
                assertEquals(legacy, (SpiderDen.getGalleryDownloadDir(storage, legacyGallery) as NioStorageRef).path)
                assertEquals(legacy, (SpiderDen.getExistingGalleryDownloadDir(storage, legacyGallery) as NioStorageRef).path)
                org.junit.Assert.assertThrows(IllegalStateException::class.java) {
                    repos.downloads().putDirname(legacyGallery.gid, "123457-old\u0001title... ")
                }
                assertEquals(legacy.fileName.toString(), repos.downloads().getDirname(legacyGallery.gid))
            } finally {
                CoreRepositories.init(previous)
            }
        }
    }
}

private object InterruptedMetadataWrite {
    @JvmStatic fun main(args: Array<String>) {
        NioStorageRef(Path.of(args.single())).writeMetadataAtomically {
            it.write("VERSION2\npartial".toByteArray())
            it.flush()
            Runtime.getRuntime().halt(42)
        }
    }
}
