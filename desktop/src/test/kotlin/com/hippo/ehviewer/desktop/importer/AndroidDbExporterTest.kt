package com.hippo.ehviewer.desktop.importer

import com.hippo.ehviewer.dao.BlackList
import com.hippo.ehviewer.dao.DownloadLabel
import com.hippo.ehviewer.dao.Filter
import com.hippo.ehviewer.dao.GalleryTags
import com.hippo.ehviewer.dao.HistoryInfo
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.sql.DriverManager

class AndroidDbExporterTest {

    @Test
    fun exportsAndroidCompatibleSchemaAndLibrary() {
        val dir = Files.createTempDirectory("eh-export-test")
        val desktopDb = dir.resolve("desktop.db")
        val exportDb = dir.resolve("eh.export.db")
        try {
            val repos = SqliteRepositories(desktopDb)
            repos.library().upsert(LibraryItem(100L).apply {
                title = "downloaded"
                pages = 10
                total = 10
                sourceType = LibraryItem.SOURCE_DOWNLOAD
                sourcePath = "100-downloaded"
                downloadDirname = "100-downloaded"
                addedTime = 1_700_000_000_000L
            })
            repos.library().upsert(LibraryItem(200L).apply {
                title = "archived"
                pages = 3
                total = 3
                sourceType = LibraryItem.SOURCE_ZIP
                sourcePath = dir.resolve("a.zip").toString()
                archiveUri = dir.resolve("a.zip").toUri().toString()
                addedTime = 1_700_000_100_000L
            })
            repos.downloads().upsertLabel(DownloadLabel("Archiver", 1_700_000_000_000L))
            repos.downloads().putDirname(100L, "100-downloaded")
            repos.history().upsert(HistoryInfo(300L).apply {
                title = "history"
                time = 1_700_000_200_000L
                mode = 0
            })
            repos.filters().upsert(Filter(0, "some filter"))
            repos.blackList().add(BlackList("uploader").apply { reason = "test" })
            repos.tagCache().put(GalleryTags().apply {
                gid = 300L
                rows = "1"
                group = "group"
            })

            val rows = AndroidDbExporter(repos, exportDb).export()
            assertTrue(rows >= 4)

            DriverManager.getConnection("jdbc:sqlite:${exportDb.toAbsolutePath()}").use { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("PRAGMA user_version").use { rs ->
                        assertTrue(rs.next())
                        assertEquals(8, rs.getInt(1))
                    }
                    val tables = mutableSetOf<String>()
                    st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                        while (rs.next()) tables.add(rs.getString(1))
                    }
                    for (table in listOf(
                        "DOWNLOADS", "DOWNLOAD_LABELS", "DOWNLOAD_DIRNAME", "HISTORY",
                        "QUICK_SEARCH", "LOCAL_FAVORITES", "BOOKMARKS", "FILTER",
                        "Black_List", "Gallery_Tags",
                    )) {
                        assertTrue("missing $table", tables.contains(table))
                    }
                    st.executeQuery("SELECT COUNT(*) FROM DOWNLOADS").use { rs ->
                        assertTrue(rs.next())
                        assertEquals(2, rs.getInt(1))
                    }
                    st.executeQuery("SELECT STATE, ARCHIVE_URI FROM DOWNLOADS WHERE GID=200").use { rs ->
                        assertTrue(rs.next())
                        assertEquals(3, rs.getInt("STATE"))
                        assertTrue(rs.getString("ARCHIVE_URI").isNotEmpty())
                    }
                }
            }
            repos.close()

            // 反向验证：桌面导入器按 Android 列读取导出的库。
            val imported = SqliteRepositories(dir.resolve("imported.db"))
            try {
                AndroidDbImporter(imported, exportDb).importFromAndroid(
                    AndroidDbImporter.ConflictPolicy.FILE_WINS
                )
                assertEquals(2, imported.downloads().getAll().size)
            } finally {
                imported.close()
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
