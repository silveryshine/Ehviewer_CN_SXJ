package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.core.repo.CoreRepositories
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.importer.AndroidDbImporter
import com.hippo.ehviewer.spider.SpiderDen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import com.hippo.ehviewer.desktop.ui.LibraryLocalFiles
import java.sql.DriverManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun withDirectoryLink(link: Path, destination: Path, action: () -> Unit) {
    if (System.getProperty("os.name").startsWith("Windows")) {
        val process = ProcessBuilder("cmd.exe", "/d", "/c", "mklink", "/J",
            link.toString(), destination.toString()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output }
    } else Files.createSymbolicLink(link, destination)
    try { action() } finally { Files.delete(link) }
}

class GalleryDirectoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.root.toPath() }
    private val db by lazy { root.resolve("desktop.db") }

    @Test fun staleHandleAndNestedRedirectCannotDeleteOrPublish() {
        val previous = CoreRepositories.get()
        val downloads = Files.createDirectory(root.resolve("downloads"))
        val external = Files.createDirectory(root.resolve("outside"))
        val sentinel = Files.writeString(external.resolve("00000001.jpg"), "outside")
        SqliteRepositories(db).use { repos ->
            CoreRepositories.init(repos)
            try {
                val item = LibraryItem(1).apply { sourcePath = "中文".repeat(62) }
                repos.library().upsert(item)
                val storage = NioStorage(downloads)
                val target = downloads.resolve(item.sourcePath)
                withDirectoryLink(target, external) {
                    assertThrows(IllegalStateException::class.java) { SpiderDen(storage, item).prepareDownloadStorage() }
                }
                Files.createDirectory(target)
                val original = Files.writeString(target.resolve("00000001.jpg"), "original")
                val dir = SpiderDen.getExistingGalleryDownloadDir(storage, item) as NioStorageRef
                withDirectoryLink(target.resolve("nested"), external) {
                    assertThrows(IllegalStateException::class.java) { LibraryLocalFiles.downloadFiles(dir) }
                    assertThrows(IllegalStateException::class.java) { LibraryLocalFiles.deleteDownload(storage, item) }
                }
                repos.library().delete(item.gid)
                repos.downloads().putDirname(2, item.sourcePath)
                assertThrows(IllegalStateException::class.java) { dir.deleteGallery() }
                assertThrows(IllegalStateException::class.java) { dir.child(".ehviewer").openOutputStream().close() }
                assertEquals("outside", Files.readString(sentinel))
                assertEquals("original", Files.readString(original))
            } finally { CoreRepositories.init(previous) }
        }
    }

    @Test fun libraryOnlyMappingSupportsCheckedDeletionAndRejectsInvalidLegacyNames() {
        val previous = CoreRepositories.get()
        val downloads = Files.createDirectory(root.resolve("downloads"))
        val sentinel = Files.writeString(downloads.resolve("root.txt"), "keep")
        val outer = Files.writeString(root.resolve("outside.txt"), "keep")
        SqliteRepositories(db).use { repos ->
            CoreRepositories.init(repos)
            try {
                val storage = NioStorage(downloads)
                val item = LibraryItem(10).apply { downloadDirname = "旧目录" }
                repos.library().upsert(item)
                repos.downloads().upsert(DownloadInfo(item.gid).apply { state = DownloadInfo.STATE_FINISH })
                repos.syncFinishedDownloadsToLibrary { 0 }
                assertEquals("旧目录", repos.downloads().resolveDirname(item.gid, null))
                val dir = Files.createDirectory(downloads.resolve(item.downloadDirname))
                Files.writeString(dir.resolve("00000001.jpg"), "page")
                LibraryLocalFiles.deleteDownload(storage, item)
                assertFalse(Files.exists(dir))
                for (name in listOf(".", "..", "", "a/b", "a\\b", "CON", "NUL.png", "abc.", "abc ", "x\u0000")) {
                    val invalid = LibraryItem(11).apply { sourcePath = name }
                    assertThrows(IllegalStateException::class.java) {
                        LibraryLocalFiles.deleteDownload(storage, invalid)
                    }
                }
                assertEquals("keep", Files.readString(sentinel))
                assertEquals("keep", Files.readString(outer))
            } finally { CoreRepositories.init(previous) }
        }
    }

    @Test fun ownerLookupUsesThreeIndexesAcrossLargeLibrary() {
        SqliteRepositories(db).use { repos ->
            repos.inTransaction {
                for (gid in 1L..1000L) {
                    repos.downloads().putDirname(gid, "Gallery-$gid")
                    repos.library().upsert(LibraryItem(gid).apply {
                        sourcePath = "Gallery-$gid"
                        downloadDirname = sourcePath
                    })
                }
            }
            DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("EXPLAIN QUERY PLAN " + GalleryOwners.OWNER_LOOKUP).use { rows ->
                        val steps = buildList { while (rows.next()) add(rows.getString("detail")) }
                        assertEquals(steps.toString(), 3, steps.count { it.startsWith("SEARCH") })
                        assertFalse(steps.any { it.startsWith("SCAN") })
                    }
                }
                conn.prepareStatement(GalleryOwners.OWNER_LOOKUP).use { query ->
                    var hits = 0
                    for (gid in 1L..1000L) {
                        for (i in 1..5 step 2) {
                            query.setString(i, "GALLERY-$gid")
                            query.setLong(i + 1, gid)
                        }
                        query.executeQuery().use { rows -> while (rows.next()) hits++ }
                    }
                    assertEquals(0, hits)
                }
            }
        }
    }

    @Test fun concurrentClaimsHaveOneWinner() {
        SqliteRepositories(db).use { repos ->
            val start = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(2)
            try {
                val claims = listOf("中文-Gallery", "中文-gallery").mapIndexed { index, name ->
                    pool.submit<Boolean> {
                        start.await()
                        runCatching { repos.downloads().putDirname(index.toLong(), name) }.isSuccess
                    }
                }
                start.countDown()
                assertEquals(1, claims.count { it.get(5, TimeUnit.SECONDS) })
                assertEquals(1, repos.downloads().getDirnames().size)
            } finally {
                pool.shutdownNow()
            }
        }
    }

    @Test fun importRejectsInvalidNamesAndLibraryAliases() {
        val android = root.resolve("input.db")
        DriverManager.getConnection("jdbc:sqlite:$android").use { conn ->
            conn.createStatement().use {
                it.execute("CREATE TABLE DOWNLOAD_DIRNAME (GID INTEGER PRIMARY KEY, DIRNAME TEXT)")
                it.execute("INSERT INTO DOWNLOAD_DIRNAME VALUES(1,'../x'),(2,'CON.txt'),(3,'C:foo'),(4,'pics'),(5,'中文'),(6,'other')")
            }
        }
        SqliteRepositories(db).use { repos ->
            repos.library().upsert(LibraryItem(42).apply { sourcePath = "Pics" })
            repos.library().upsert(LibraryItem(43).apply { downloadDirname = "Other" })
            val result = AndroidDbImporter(repos, android).importFromAndroid()
            assertEquals(5, result.skipped)
            assertEquals(mapOf(5L to "中文"), repos.downloads().getDirnames())
        }
    }

    @Test fun historicalNamesCannotEscapeOrShareDirectories() {
        DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
            conn.createStatement().use {
                it.execute("CREATE TABLE download_dirname(gid INTEGER PRIMARY KEY, dirname TEXT)")
                it.execute("INSERT INTO download_dirname VALUES(1,'..'),(2,'dir'),(3,'DIR')")
            }
        }
        val previous = CoreRepositories.get()
        SqliteRepositories(db).use { repos ->
            CoreRepositories.init(repos)
            try {
                for (id in 1L..3L) {
                    assertThrows(IllegalStateException::class.java) {
                        SpiderDen.getExistingGalleryDownloadDir(NioStorage(root), GalleryInfo().apply { gid = id })
                    }
                }
            } finally { CoreRepositories.init(previous) }
        }
    }
}
