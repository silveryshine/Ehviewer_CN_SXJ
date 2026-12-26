package com.hippo.ehviewer.desktop.archive

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import com.hippo.ehviewer.desktop.platform.NioStorageRef
import com.hippo.ehviewer.dao.DownloadInfo
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO

class ArchiveInstallerTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun installArchive(zip: Path, target: Path, pages: Int, check: () -> Unit, commit: (Int) -> Unit) =
        SqliteRepositories(tmp.root.toPath().resolve("ehviewer.db")).use {
            installArchive(zip, target, pages, it, 1L, target.parent, 42L, check, commit)
        }
    private val target by lazy { tmp.newFolder("gallery").toPath() }
    private val old by lazy { Files.writeString(target.resolve("00000001.jpg"), "old") }
    private val png = ByteArrayOutputStream().apply {
        ImageIO.write(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", this)
    }.toByteArray()

    private fun archive(vararg images: ByteArray): Path {
        val file = tmp.newFile().toPath()
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            images.forEachIndexed { i, data ->
                zip.putNextEntry(ZipEntry("images/$i.png"))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return file
    }

    private fun assertRestored() {
        assertEquals("old", Files.readString(old))
        assertFalse(Files.exists(target.resolve("00000001.png")))
        assertFalse(Files.list(target).use { files -> files.anyMatch { it.fileName.toString().startsWith(".eh-") } })
    }

    @Test fun readerAndInstallerSkipHiddenEntriesWithEitherSeparator() {
        val file = tmp.newFile().toPath()
        val name = "dir\\01.PNG"
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            for (path in listOf("__MACOSX\\._01.jpg", "__MACOSX/02.jpg", "dir\\.hidden.jpg", "dir/.hidden.png", name)) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(png)
                zip.closeEntry()
            }
        }
        com.hippo.ehviewer.desktop.ZipArchiveHandle(file).use {
            assertEquals(listOf(name), it.entries())
            assertArrayEquals(png, it.read(name))
        }
        installArchive(file, target, 1, {}) {}
        assertArrayEquals(png, Files.readAllBytes(target.resolve("00000001.png")))
    }

    @Test fun replacesPagesOnly() {
        val original = old
        val progress = Files.writeString(target.resolve(".spider"), "progress")
        val extra = Files.writeString(target.resolve("cover.jpg"), "mine")
        var committed = 0
        installArchive(archive(png, png), target, 2, {}) { committed = it }
        assertEquals(2, committed)
        assertFalse(Files.exists(original))
        assertArrayEquals(png, Files.readAllBytes(target.resolve("00000002.png")))
        assertEquals("progress", Files.readString(progress))
        assertEquals("mine", Files.readString(extra))
        assertEquals(4L, Files.list(target).use { it.count() })
    }

    @Test fun boundedCopyRejectsUnknownAndExcessBytesBeforeWriting() {
        val out = ByteArrayOutputStream()
        val bytes = ByteArray(6) { it.toByte() }
        assertThrows(IllegalArgumentException::class.java) {
            copyArchivePage(bytes.inputStream(), out, ByteArray(5), -1) {}
        }
        assertEquals(0, out.size())
        assertThrows(IOException::class.java) {
            copyArchivePage(bytes.inputStream(), out, ByteArray(5), 5) {}
        }
        assertArrayEquals(bytes.copyOf(5), out.toByteArray())
    }

    @Test fun onlyPositiveEightDigitPageNamesAreBackedUp() {
        val extras = listOf("1.jpg", "123.png", "2024.webp", "00000000.gif", "123456789.JPEG", "0000001.png")
        extras.forEach { Files.writeString(target.resolve(it), "user-$it") }
        val page = Files.writeString(target.resolve("00000001.JPEG"), "old")
        fun verifyExtras() {
            extras.forEach { assertEquals("user-$it", Files.readString(target.resolve(it))) }
        }
        installArchive(archive(png), target, 1, {}) {
            verifyExtras()
            assertFalse(Files.exists(page))
        }
        verifyExtras()
        assertArrayEquals(png, Files.readAllBytes(target.resolve("00000001.png")))
    }

    @Test fun invalidOrIncompleteArchiveLeavesOriginal() {
        val original = old
        val broken = Files.writeString(tmp.newFile().toPath(), "not a zip")
        for (zip in listOf(broken, archive(), archive(png), archive(png, byteArrayOf(1)))) {
            val failure = runCatching { installArchive(zip, target, 2, {}) { fail() } }.exceptionOrNull()
            assertTrue(failure is Exception)
            assertTrue(Files.exists(original))
            assertRestored()
        }
    }

    @Test fun badCentralDirectoryCrcLeavesOriginal() {
        corruptCentralDirectory(16)
    }

    @Test fun understatedEntrySizeLeavesOriginal() {
        corruptCentralDirectory(24)
    }

    private fun corruptCentralDirectory(offset: Int) {
        val original = old
        val zip = archive(png)
        val bytes = Files.readAllBytes(zip)
        val central = bytes.indices.first { i ->
            bytes[i].toInt() == 0x50 && bytes[i + 1].toInt() == 0x4b &&
                bytes[i + 2].toInt() == 1 && bytes[i + 3].toInt() == 2
        }
        bytes[central + offset] = (bytes[central + offset] - 1).toByte()
        Files.write(zip, bytes)
        assertThrows(IOException::class.java) {
            installArchive(zip, target, 1, {}) { fail() }
        }
        assertTrue(Files.exists(original))
        assertRestored()
    }

    @Test fun failedCommitRestoresOriginal() {
        val original = old
        assertThrows(IOException::class.java) {
            installArchive(archive(png), target, 1, {}) {
                assertFalse(Files.exists(original))
                assertTrue(Files.exists(target.resolve("00000001.png")))
                throw IOException("database failed")
            }
        }
        assertRestored()
    }

    @Test fun cancelledDuringReplacementRestoresOriginal() {
        val original = old
        assertThrows(CancellationException::class.java) {
            installArchive(archive(png), target, 1, {
                if (!Files.exists(original)) throw CancellationException()
            }) { fail() }
        }
        assertRestored()
    }

    @Test fun moveConflictRollsBackEarlierPages() {
        val original = old
        val conflict = Files.createDirectory(target.resolve("00000002.png"))
        assertThrows(IOException::class.java) {
            installArchive(archive(png, png), target, 2, {}) { fail() }
        }
        assertTrue(Files.isDirectory(conflict))
        assertTrue(Files.exists(original))
        assertRestored()
    }

    @Test fun blockedRestoreRetainsBackupAndReportsLocation() {
        val original = old
        val error = assertThrows(IOException::class.java) {
            installArchive(archive(png), target, 1, {}) {
                Files.createDirectory(original)
                throw IOException("database failed")
            }
        }
        val backup = Files.list(target).use { files ->
            files.filter { it.fileName.toString().startsWith(".eh-archive-") }.findFirst().get()
        }.resolve("old")
        assertTrue(error.message!!.contains(backup.toString()))
        assertEquals("old", Files.readString(backup.resolve(original.fileName)))
    }

    @Test fun temporaryDirectoryMustBeUsable() {
        val path = tmp.root.toPath().resolve("new/temp")
        verifyArchiveDirectory(path)
        assertEquals(0L, Files.list(path).use { it.count() })
        val file = Files.writeString(path.resolve("file"), "keep")
        assertThrows(IOException::class.java) { verifyArchiveDirectory(file) }
        assertEquals("keep", Files.readString(file))
    }

    @Test fun processDeathAfterFirstReplacementRestoresBothOriginals() = interruptInstall(false)

    @Test fun processDeathDuringRedownloadRestoresBothOriginals() = interruptInstall(true)

    private fun interruptInstall(redownload: Boolean) {
        val first = Files.writeString(target.resolve("00000001.png"), "first")
        val second = Files.writeString(target.resolve("00000002.png"), "second")
        val db = tmp.root.toPath().resolve("ehviewer.db")
        val loader = javaClass.classLoader
        val classpath = if (loader is URLClassLoader) {
            loader.urLs.joinToString(File.pathSeparator) { File(it.toURI()).path }
        } else System.getProperty("java.class.path")
        val output = tmp.newFile()
        val source = if (redownload) Files.write(tmp.newFile().toPath(), png) else archive(png, png)
        val child = ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", classpath, InterruptedInstall::class.java.name,
            db.toString(), target.toString(), source.toString(), redownload.toString(),
        ).redirectErrorStream(true).redirectOutput(output).start()
        try {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS))
            assertEquals(output.readText(), 42, child.exitValue())
        } finally {
            if (child.isAlive) child.destroyForcibly().waitFor()
        }
        assertArrayEquals(png, Files.readAllBytes(first))
        assertFalse(Files.exists(second))
        SqliteRepositories(db).use {
            assertEquals(InstallPhase.REPLACING, it.pendingInstall()?.phase)
            recoverArchiveInstall(it)
            assertNull(it.pendingInstall())
        }
        assertEquals("first", Files.readString(first))
        assertEquals("second", Files.readString(second))
    }
}

// Separate JVM only. halt skips finally blocks and shutdown hooks.
private object InterruptedInstall {
    @JvmStatic fun main(args: Array<String>) {
        val target = Path.of(args[1])
        val first = target.resolve("00000001.png")
        SqliteRepositories(Path.of(args[0])).use { repos ->
            val check = Runnable {
                if (Files.exists(first) && Files.size(first) > 5L) Runtime.getRuntime().halt(42)
            }
            if (args[3].toBoolean()) {
                val info = DownloadInfo(42).apply { pages = 2 }
                pageReplacement(target.parent, repos).install(info, NioStorageRef(target), { dir ->
                    repeat(info.pages) { index ->
                        val name = com.hippo.ehviewer.spider.SpiderDen.generateImageFilename(index, ".png")
                        Files.copy(Path.of(args[2]), (dir as NioStorageRef).path.resolve(name))
                        info.downloaded++
                    }
                }, check) { error("Expected interruption") }
            } else {
                installArchive(Path.of(args[2]), target, 2, repos, 42, target.parent, 42L, check::run) { error("Expected interruption") }
            }
        }
    }
}
