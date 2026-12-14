package com.hippo.ehviewer.desktop.importer

import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

class AndroidDbImporterTest {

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
