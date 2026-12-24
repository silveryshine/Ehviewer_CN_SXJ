package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.desktop.archive.ArchiveJournal
import com.hippo.ehviewer.desktop.archive.InstallPhase
import com.hippo.ehviewer.desktop.archive.recoverArchiveInstall
import com.hippo.ehviewer.desktop.importer.AndroidDbImporter
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.core.repo.CoreRepositories
import com.hippo.ehviewer.spider.SpiderDen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID

class DownloadDirectoryGuardTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun rejectsInvalidLeafNamesAndPreservesValidLegacyChineseName() {
        val invalid = listOf(
            null, "", "   ", ".", "..", "../outside", "a/b", "a\\b",
            "C:\\Windows", "123:stream", "CON", "NUL.txt", "COM1", "CONIN$", "CONOUT$", "CLOCK$",
            "123-trailing.", "123-trailing ", "bad\u0000name", "a".repeat(256),
        )
        for (name in invalid) {
            assertFalse("Expected invalid: $name", SpiderDen.isValidDirectoryName(name))
            assertNull(validateGalleryLeafName(name))
        }
        val legacyChinese = "10086-中文画廊标题_Legacy"
        assertTrue(SpiderDen.isValidDirectoryName(legacyChinese))
        assertEquals(legacyChinese, validateGalleryLeafName(legacyChinese))
    }

    @Test
    fun importerSkipsInvalidDirnamesAndKeepsValidOnes() {
        val dir = tmp.newFolder().toPath()
        val androidDb = dir.resolve("android.db")
        DriverManager.getConnection("jdbc:sqlite:${androidDb.toAbsolutePath()}").use { conn ->
            conn.createStatement().use { st ->
                st.execute("CREATE TABLE DOWNLOAD_DIRNAME (GID INTEGER PRIMARY KEY, DIRNAME TEXT)")
                st.execute("INSERT INTO DOWNLOAD_DIRNAME VALUES (1, '../outside')")
                st.execute("INSERT INTO DOWNLOAD_DIRNAME VALUES (2, 'C:\\\\Windows')")
                st.execute("INSERT INTO DOWNLOAD_DIRNAME VALUES (3, 'CON')")
                st.execute("INSERT INTO DOWNLOAD_DIRNAME VALUES (4, '4-合法中文目录')")
            }
        }
        SqliteRepositories(dir.resolve("desktop.db")).use { repos ->
            val result = AndroidDbImporter(repos, androidDb).importFromAndroid()
            assertEquals(1, result.dirnames)
            assertEquals(3, result.skipped)
            assertNull(repos.downloads().getDirname(1))
            assertNull(repos.downloads().getDirname(2))
            assertNull(repos.downloads().getDirname(3))
            assertEquals("4-合法中文目录", repos.downloads().getDirname(4))
        }
    }

    @Test
    fun rejectsDuplicateDirnameAliasesAcrossDifferentGids() {
        val dir = tmp.newFolder().toPath()
        val androidDb = dir.resolve("android-alias.db")
        DriverManager.getConnection("jdbc:sqlite:${androidDb.toAbsolutePath()}").use { conn ->
            conn.createStatement().use { st ->
                st.execute("CREATE TABLE DOWNLOAD_DIRNAME (GID INTEGER PRIMARY KEY, DIRNAME TEXT)")
                st.execute("INSERT INTO DOWNLOAD_DIRNAME VALUES (10, 'Shared-Gallery')")
                st.execute("INSERT INTO DOWNLOAD_DIRNAME VALUES (20, 'shared-gallery')")
            }
        }
        SqliteRepositories(dir.resolve("desktop.db")).use { repos ->
            val result = AndroidDbImporter(repos, androidDb).importFromAndroid()
            assertEquals(1, result.dirnames)
            assertEquals(1, result.skipped)
            assertEquals("Shared-Gallery", repos.downloads().getDirname(10))
            assertNull(repos.downloads().getDirname(20))
            assertTrue(SpiderDen.isDirnameOwnedByOther(repos, 20L, "shared-gallery"))
            assertFalse(SpiderDen.isDirnameOwnedByOther(repos, 10L, "shared-gallery"))
        }
    }

    @Test
    fun windowsJunctionIsRejectedByResolveDeleteAndRecovery() {
        if (!System.getProperty("os.name").lowercase().contains("win")) return

        val sandbox = tmp.newFolder().toPath()
        val root = Files.createDirectory(sandbox.resolve("downloads"))
        val outside = Files.createDirectory(sandbox.resolve("outside"))
        val sentinel = Files.writeString(outside.resolve("00000001.jpg"), "keep-me")

        // 1. Top-level junction under download root: resolve & delete must refuse and keep sentinel.
        val topJunction = root.resolve("100-gallery")
        createJunction(topJunction, outside)
        assertThrows(IllegalStateException::class.java) {
            resolveGalleryDirectory(root, "100-gallery", createIfMissing = false)
        }
        val storage = NioStorage(root)
        assertNull(storage.galleryDir("100-gallery", false))
        assertNull(storage.galleryDir("100-gallery", true))
        val info = GalleryInfo().apply { gid = 100L; title = "gallery" }
        val den = SpiderDen(storage, info)
        assertFalse(den.prepareDownloadStorage())
        assertNull(den.downloadDir)
        assertNull(SpiderDen.findImageFile(den.downloadDir, 0))
        assertFalse(deleteGalleryTreeSafely(root, "100-gallery"))
        assertEquals("keep-me", Files.readString(sentinel))

        // 2. Nested junction inside a valid gallery: delete must unlink junction only, never touch outside.
        val realGallery = Files.createDirectory(root.resolve("101-real"))
        Files.writeString(realGallery.resolve("00000001.jpg"), "inner")
        val nestedJunction = realGallery.resolve("nested-link")
        createJunction(nestedJunction, outside)
        assertTrue(deleteGalleryTreeSafely(root, "101-real"))
        assertTrue(Files.notExists(realGallery))
        assertEquals("keep-me", Files.readString(sentinel))

        // 3. Recovery must refuse when target gallery was replaced with a junction, keeping pending transaction.
        SqliteRepositories(sandbox.resolve("desktop.db")).use { repos ->
            val work = topJunction.resolve(".eh-archive-${UUID.randomUUID()}")
            repos.beginInstall(ArchiveJournal(work, 7L, InstallPhase.EXTRACTING))
            assertThrows(IOException::class.java) { recoverArchiveInstall(repos) }
            assertNotNull(repos.pendingInstall())
            assertEquals("keep-me", Files.readString(sentinel))

            // Restore real directory and retry recovery: should now succeed and clear pending transaction.
            Files.delete(topJunction)
            Files.createDirectory(topJunction)
            // Recovery against a different expected download root must refuse and preserve transaction.
            val otherRoot = Files.createDirectory(sandbox.resolve("other-downloads"))
            assertThrows(IOException::class.java) { recoverArchiveInstall(repos, otherRoot) }
            assertNotNull(repos.pendingInstall())

            recoverArchiveInstall(repos, root)
            assertNull(repos.pendingInstall())
            assertEquals("keep-me", Files.readString(sentinel))
        }
    }

    private fun createJunction(link: Path, target: Path) {
        val process = ProcessBuilder(
            "cmd", "/c", "mklink", "/J",
            link.toAbsolutePath().toString(),
            target.toAbsolutePath().toString(),
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals("mklink /J failed: $output", 0, process.waitFor())
    }
}
