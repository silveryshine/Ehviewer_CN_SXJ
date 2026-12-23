package com.hippo.ehviewer.desktop.importer

import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.archive.ArchiveJournal
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class AndroidDbImporterTest {
    @get:Rule val tmp = TemporaryFolder()
    private val fixedClock = Clock.fixed(Instant.parse("2026-01-02T03:04:05.006Z"), ZoneOffset.UTC)
    private val backupBase = "ehviewer-backup-20260102-030405-006"

    @Test
    fun sameMillisecondImportsPreserveEveryPreImportSnapshot() {
        val dir = tmp.newFolder().toPath()
        val source = dir.resolve("input.db")
        createAndroidDb(source)
        SqliteRepositories(dir.resolve("desktop.db")).use { db ->
            val importer = AndroidDbImporter(db, source, fixedClock)
            val backups = List(3) { index ->
                db.downloads().upsert(DownloadInfo(99).apply { title = "before-$index" })
                Path.of(importer.importFromAndroid().backupPath)
            }
            assertEquals(dir.resolve("$backupBase.db"), backups.first())
            assertEquals(3, backups.distinct().size)
            backups.forEachIndexed { index, path ->
                assertTrue(Files.size(path) > 0)
                SqliteRepositories(path).use { snapshot ->
                    assertEquals("before-$index", snapshot.downloads().get(99)!!.title)
                    assertEquals(index > 0, snapshot.downloads().get(1) != null)
                }
            }
        }
    }

    @Test
    fun existingEmptyFileIsNotUsedAndBackupFailureDoesNotStartImport() {
        val dir = tmp.newFolder().toPath()
        val source = dir.resolve("input.db")
        createAndroidDb(source)
        val occupied = Files.createFile(dir.resolve("$backupBase.db"))
        SqliteRepositories(dir.resolve("desktop.db")).use { db ->
            val importer = AndroidDbImporter(db, source, fixedClock)
            val work = dir.resolve("pending")
            db.beginInstall(ArchiveJournal(work, 42))
            assertThrows(IllegalStateException::class.java) { importer.importFromAndroid() }
            assertTrue(db.downloads().getAll().isEmpty())
            assertEquals(listOf(occupied), Files.list(dir).use { files ->
                files.filter { it.fileName.toString().startsWith(backupBase) }.toList()
            })
            db.finishInstall(work)
            val backup = Path.of(importer.importFromAndroid().backupPath)
            assertEquals(0L, Files.size(occupied))
            assertTrue(Files.size(backup) > 0)
        }
    }

    @Test
    fun repeatedImportsRespectPolicyAndPreserveIds() {
        for (policy in AndroidDbImporter.ConflictPolicy.values()) {
            val dir = tmp.newFolder().toPath()
            val source = dir.resolve("input.db")
            createAndroidDb(source)
            SqliteRepositories(dir.resolve("desktop.db")).use { db ->
                val importer = AndroidDbImporter(db, source)
                importer.importFromAndroid(policy)
                fun ids() = listOf(
                    db.filters().getAll().single().id,
                    db.blackList().getAll().single().id,
                    db.quickSearch().getAll().single().id,
                )
                val before = ids()
                DriverManager.getConnection("jdbc:sqlite:$source").use { conn ->
                    conn.createStatement().use { st ->
                        st.executeUpdate("UPDATE FILTER SET ENABLE=0")
                        st.executeUpdate("UPDATE Black_List SET REASON='updated'")
                        st.executeUpdate("UPDATE QUICK_SEARCH SET NAME='new'")
                        st.executeUpdate("INSERT INTO FILTER VALUES (2,0,'blocked',0)")
                        st.executeUpdate("INSERT INTO Black_List(BADGAYNAME,REASON) VALUES ('bad','updated')")
                        st.executeUpdate("INSERT INTO QUICK_SEARCH VALUES (2,'new',2,4,'artist:someone',3,2,10,20,600)")
                    }
                }
                repeat(2) { importer.importFromAndroid(policy) }
                val fileWins = policy == AndroidDbImporter.ConflictPolicy.FILE_WINS
                assertEquals(before, ids())
                assertTrue(before.all { it != null })
                assertEquals(!fileWins, db.filters().getAll().single().enable)
                assertEquals(if (fileWins) "updated" else "spam", db.blackList().getAll().single().reason)
                assertEquals(if (fileWins) "new" else "q", db.quickSearch().getAll().single().name)
                // Duplicate keys must also match rows inserted earlier in the same import.
                SqliteRepositories(tmp.newFolder().toPath().resolve("fresh.db")).use { fresh ->
                    AndroidDbImporter(fresh, source).importFromAndroid(policy)
                    assertEquals(1, fresh.filters().getAll().size)
                    assertEquals(1, fresh.blackList().getAll().size)
                    assertEquals(1, fresh.quickSearch().getAll().size)
                }
            }
        }
    }

    @Test
    fun quickSearchRatingAndBothPageBoundsDistinguishSearches() {
        val source = tmp.newFile().toPath()
        createAndroidDb(source)
        DriverManager.getConnection("jdbc:sqlite:$source").use { conn ->
            conn.createStatement().use { st ->
                st.executeUpdate("INSERT INTO QUICK_SEARCH VALUES (2,'q',2,4,'artist:someone',3,3,10,20,600)")
                st.executeUpdate("INSERT INTO QUICK_SEARCH VALUES (3,'q',2,4,'artist:someone',3,2,11,20,600)")
                st.executeUpdate("INSERT INTO QUICK_SEARCH VALUES (4,'q',2,4,'artist:someone',3,2,10,21,600)")
            }
        }
        for (policy in AndroidDbImporter.ConflictPolicy.values()) {
            SqliteRepositories(tmp.newFolder().toPath().resolve("desktop.db")).use { db ->
                repeat(2) { AndroidDbImporter(db, source).importFromAndroid(policy) }
                val keys = db.quickSearch().getAll().map { Triple(it.minRating, it.pageFrom, it.pageTo) }
                assertEquals(4, keys.size)
                assertEquals(setOf(Triple(2, 10, 20), Triple(3, 10, 20), Triple(2, 11, 20), Triple(2, 10, 21)), keys.toSet())
            }
        }
    }

    private fun createAndroidDb(file: Path, includeAllTables: Boolean = true) {
        DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { connection ->
            connection.createStatement().use { s ->
                s.executeUpdate(
                    "CREATE TABLE DOWNLOADS (GID INTEGER PRIMARY KEY NOT NULL, TOKEN TEXT, TITLE TEXT, " +
                        "TITLE_JPN TEXT, THUMB TEXT, CATEGORY INTEGER NOT NULL, POSTED TEXT, UPLOADER TEXT, " +
                        "RATING REAL NOT NULL, SIMPLE_LANGUAGE TEXT, STATE INTEGER NOT NULL, LEGACY INTEGER NOT NULL, " +
                        "TIME INTEGER NOT NULL, LABEL TEXT, ARCHIVE_URI TEXT)"
                )
                s.executeUpdate(
                    "INSERT INTO DOWNLOADS VALUES (1,'tok1','Android One','T1','thumb1',0,'2026-01-01','up1',4.5,'ZH',3,0,100,'default','')"
                )
                s.executeUpdate(
                    "INSERT INTO DOWNLOADS VALUES (2,'tok2','Android Two','T2','thumb2',2,'2026-01-02','up2',3.0,'EN',3,0,200,'default','')"
                )
                if (!includeAllTables) {
                    return
                }

                s.executeUpdate("CREATE TABLE DOWNLOAD_LABELS (_id INTEGER PRIMARY KEY, LABEL TEXT, TIME INTEGER NOT NULL)")
                s.executeUpdate("INSERT INTO DOWNLOAD_LABELS VALUES (1,'default',1)")

                s.executeUpdate("CREATE TABLE DOWNLOAD_DIRNAME (GID INTEGER PRIMARY KEY NOT NULL, DIRNAME TEXT)")
                s.executeUpdate("INSERT INTO DOWNLOAD_DIRNAME VALUES (1,'1-Android One')")

                s.executeUpdate(
                    "CREATE TABLE HISTORY (GID INTEGER PRIMARY KEY NOT NULL, TOKEN TEXT, TITLE TEXT, " +
                        "TITLE_JPN TEXT, THUMB TEXT, CATEGORY INTEGER NOT NULL, POSTED TEXT, UPLOADER TEXT, " +
                        "RATING REAL NOT NULL, SIMPLE_LANGUAGE TEXT, MODE INTEGER NOT NULL, TIME INTEGER NOT NULL)"
                )
                s.executeUpdate(
                    "INSERT INTO HISTORY VALUES (1,'tok1','Android One','T1','thumb1',0,'2026-01-01','up1',4.5,'ZH',0,300)"
                )

                s.executeUpdate("CREATE TABLE FILTER (_id INTEGER PRIMARY KEY, MODE INTEGER NOT NULL, TEXT TEXT, ENABLE INTEGER)")
                s.executeUpdate("INSERT INTO FILTER VALUES (1,0,'blocked',1)")

                s.executeUpdate(
                    "CREATE TABLE QUICK_SEARCH (_id INTEGER PRIMARY KEY, NAME TEXT, MODE INTEGER NOT NULL, " +
                        "CATEGORY INTEGER NOT NULL, KEYWORD TEXT, ADVANCE_SEARCH INTEGER NOT NULL, " +
                        "MIN_RATING INTEGER NOT NULL, PAGE_FROM INTEGER NOT NULL, PAGE_TO INTEGER NOT NULL, TIME INTEGER NOT NULL)"
                )
                s.executeUpdate("INSERT INTO QUICK_SEARCH VALUES (1,'q',2,4,'artist:someone',3,2,10,20,600)")

                s.executeUpdate(
                    "CREATE TABLE Black_List (_id INTEGER PRIMARY KEY AUTOINCREMENT, BADGAYNAME TEXT, REASON TEXT, " +
                        "ANGRYWITH TEXT, ADD_TIME TEXT, MODE INTEGER)"
                )
                s.executeUpdate("INSERT INTO Black_List(BADGAYNAME,REASON,ANGRYWITH,ADD_TIME,MODE) VALUES ('bad','spam','x','2026-01-01',1)")

                s.executeUpdate(
                    "CREATE TABLE LOCAL_FAVORITES (GID INTEGER PRIMARY KEY NOT NULL, TOKEN TEXT, TITLE TEXT, " +
                        "TITLE_JPN TEXT, THUMB TEXT, CATEGORY INTEGER NOT NULL, POSTED TEXT, UPLOADER TEXT, " +
                        "RATING REAL NOT NULL, SIMPLE_LANGUAGE TEXT, TIME INTEGER NOT NULL)"
                )
                s.executeUpdate(
                    "INSERT INTO LOCAL_FAVORITES VALUES (1,'tok1','Android One','T1','thumb1',0,'2026-01-01','up1',4.5,'ZH',400)"
                )

                s.executeUpdate(
                    "CREATE TABLE BOOKMARKS (GID INTEGER PRIMARY KEY NOT NULL, TOKEN TEXT, TITLE TEXT, " +
                        "TITLE_JPN TEXT, THUMB TEXT, CATEGORY INTEGER NOT NULL, POSTED TEXT, UPLOADER TEXT, " +
                        "RATING REAL NOT NULL, SIMPLE_LANGUAGE TEXT, PAGE INTEGER NOT NULL, TIME INTEGER NOT NULL)"
                )
                s.executeUpdate(
                    "INSERT INTO BOOKMARKS VALUES (1,'tok1','Android One','T1','thumb1',0,'2026-01-01','up1',4.5,'ZH',5,500)"
                )

                s.executeUpdate(
                    "CREATE TABLE Gallery_Tags (GID INTEGER PRIMARY KEY NOT NULL, \"ROWS\" TEXT, ARTIST TEXT, " +
                        "COSPLAYER TEXT, CHARACTER TEXT, FEMALE TEXT, \"GROUP\" TEXT, LANGUAGE TEXT, MALE TEXT, " +
                        "MISC TEXT, MIXED TEXT, OTHER TEXT, PARODY TEXT, RECLASS TEXT, CREATE_TIME INTEGER, " +
                        "UPDATE_TIME INTEGER, LOCATION TEXT)"
                )
                s.executeUpdate(
                    "INSERT INTO Gallery_Tags VALUES (1,'language:chinese','artist-a','','','','','chinese',''," +
                        "'','','','','',0,0,'')"
                )
            }
        }
    }

    @Test
    fun importsAllTablesAndKeepsDesktopOnConflict() {
        val androidDb = Files.createTempFile("android-export", ".db")
        createAndroidDb(androidDb)

        val desktopDb = Files.createTempFile("ehviewer-desktop", ".db")
        val repositories = SqliteRepositories(desktopDb)
        try {
            repositories.downloads().upsert(DownloadInfo(1L).apply {
                title = "Desktop One"
                time = 50L
            })

            val result = AndroidDbImporter(repositories, androidDb)
                .importFromAndroid(AndroidDbImporter.ConflictPolicy.DESKTOP_WINS)

            assertEquals("Desktop One", repositories.downloads().get(1L)!!.title)
            assertEquals("Android Two", repositories.downloads().get(2L)!!.title)
            assertEquals(1, result.downloads)
            assertTrue(result.skipped >= 1)
            assertEquals(1, result.labels)
            assertEquals(1, result.dirnames)
            assertEquals(1, result.history)
            assertEquals(1, result.filters)
            assertEquals(1, result.blackList)
            assertEquals(1, result.favorites)
            assertEquals(1, result.bookmarks)
            assertEquals(1, result.tags)
            assertEquals(1, result.quickSearch)

            assertTrue(repositories.blackList().contains("bad"))
            assertTrue(repositories.localFavorites().contains(1L))
            assertEquals("chinese", repositories.tagCache().get(1L)!!.language)
            assertNotNull(result.backupPath)
            assertTrue(Files.exists(Path.of(result.backupPath)))
        } finally {
            repositories.close()
        }
    }

    @Test
    fun fileWinsOverwritesDesktopRecord() {
        val androidDb = Files.createTempFile("android-export", ".db")
        createAndroidDb(androidDb)

        val desktopDb = Files.createTempFile("ehviewer-desktop", ".db")
        val repositories = SqliteRepositories(desktopDb)
        try {
            repositories.downloads().upsert(DownloadInfo(1L).apply { title = "Desktop One" })

            AndroidDbImporter(repositories, androidDb)
                .importFromAndroid(AndroidDbImporter.ConflictPolicy.FILE_WINS)

            assertEquals("Android One", repositories.downloads().get(1L)!!.title)
        } finally {
            repositories.close()
        }
    }

    @Test
    fun missingTablesAreSkipped() {
        val androidDb = Files.createTempFile("android-export-min", ".db")
        createAndroidDb(androidDb, includeAllTables = false)

        val desktopDb = Files.createTempFile("ehviewer-desktop", ".db")
        val repositories = SqliteRepositories(desktopDb)
        try {
            val result = AndroidDbImporter(repositories, androidDb)
                .importFromAndroid(AndroidDbImporter.ConflictPolicy.DESKTOP_WINS)
            assertEquals(2, result.downloads)
            assertEquals(0, result.labels)
        } finally {
            repositories.close()
        }
    }
}
