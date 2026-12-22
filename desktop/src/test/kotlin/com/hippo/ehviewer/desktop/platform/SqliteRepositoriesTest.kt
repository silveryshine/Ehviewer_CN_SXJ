package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.dao.BlackList
import com.hippo.ehviewer.dao.BookmarkInfo
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.DownloadLabel
import com.hippo.ehviewer.dao.Filter
import com.hippo.ehviewer.dao.GalleryTags
import com.hippo.ehviewer.dao.HistoryInfo
import com.hippo.ehviewer.dao.LocalFavoriteInfo
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.dao.QuickSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class SqliteRepositoriesTest {

    @Test
    fun progressOnlyChangesReadingFieldsAndRejectsOlderEvents() {
        val (repos, file) = open()
        try {
            repos.use {
                val library = it.library()
                library.upsert(LibraryItem(7).apply { label = "old"; title = "原始标题"; addedTime = 12 })
                it.updateLibraryLabel(7, "new")
                library.updateProgress(7, 4, 200)
                it.replaceLibraryLabel("new", "renamed")
                library.updateProgress(7, 9, 100)
                val saved = library.get(7)!!
                assertEquals("原始标题", saved.title)
                assertEquals("renamed", saved.label)
                assertEquals(12L, saved.addedTime)
                assertEquals(4, saved.lastPage)
                assertEquals(200L, saved.lastReadTime)
                library.updateProgress(7, 1, 201)
                it.replaceLibraryLabel("renamed", null)
                assertEquals(1, library.get(7)!!.lastPage)
                assertNull(library.get(7)!!.label)
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun concurrentProgressLabelAndDeleteDoNotResurrectLibraryRows() {
        val (repos, file) = open()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
        try {
            val library = repos.library()
            for (gid in 1L..20L) {
                library.upsert(LibraryItem(gid))
                val start = java.util.concurrent.CyclicBarrier(3)
                val jobs = listOf(
                    pool.submit { start.await(); library.updateProgress(gid, 5, 100) },
                    pool.submit { start.await(); repos.updateLibraryLabel(gid, "new") },
                    pool.submit { start.await(); library.delete(gid) },
                )
                jobs.forEach { it.get(5, java.util.concurrent.TimeUnit.SECONDS) }
                assertNull(library.get(gid))
            }
        } finally {
            pool.shutdownNow()
            repos.close()
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun sqlIdsSurviveReloadAndOverrideStaleJson() {
        val (repos, file) = open()
        try {
            val filter = Filter(0, "blocked")
            val user = BlackList("bad")
            val search = QuickSearch().apply { name = "old" }
            repos.use {
                it.filters().upsert(filter)
                it.blackList().add(user)
                it.quickSearch().upsert(search)
                assertEquals(filter.id, it.filters().getAll().single().id)
            }
            java.sql.DriverManager.getConnection("jdbc:sqlite:$file").use { db ->
                db.createStatement().use {
                    it.executeUpdate("""UPDATE filters SET data = '{"id":999,"mode":0,"text":"blocked"}'""")
                }
            }
            SqliteRepositories(file).use { db ->
                val f = db.filters().getAll().single()
                val b = db.blackList().getAll().single()
                val q = db.quickSearch().getAll().single()
                assertEquals(filter.id, f.id)
                assertEquals(user.id, b.id)
                assertEquals(search.id, q.id)
                db.filters().upsert(f.apply { enable = false })
                db.blackList().add(b.apply { reason = "spam" })
                db.quickSearch().upsert(q.apply { name = "new" })
                assertFalse(db.filters().getAll().single().enable)
                assertEquals("spam", db.blackList().getAll().single().reason)
                assertEquals("new", db.quickSearch().getAll().single().name)
                db.filters().delete(f.id!!)
                db.blackList().remove(b.id!!)
                db.quickSearch().delete(q.id!!)
                assertTrue(db.filters().getAll().isEmpty())
                assertTrue(db.blackList().getAll().isEmpty())
                assertTrue(db.quickSearch().getAll().isEmpty())
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun rejectsNestedTransactionBeforeItCanCommitOuterChanges() {
        val (repos, file) = open()
        try {
            repos.use { db ->
                assertThrows(IllegalStateException::class.java) {
                    db.inTransaction {
                        db.blackList().add(BlackList("outer"))
                        db.inTransaction { db.blackList().add(BlackList("inner")) }
                    }
                }
                assertTrue(db.blackList().getAll().isEmpty())
                db.inTransaction { db.blackList().add(BlackList("next")) }
                assertTrue(db.blackList().contains("next"))
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    private fun open(): Pair<SqliteRepositories, java.nio.file.Path> {
        val file = Files.createTempFile("ehviewer-repo", ".db")
        return SqliteRepositories(file) to file
    }

    @Test
    fun downloadRecordsLabelsAndDirnames() {
        val (repos, _) = open()
        try {
            val downloads = repos.downloads()
            val info = DownloadInfo(42L).apply {
                token = "abcdef1234"
                title = "Test gallery"
                state = DownloadInfo.STATE_FINISH
                time = 1000L
                label = "default"
                total = 12
                finished = 12
            }
            downloads.upsert(info)

            val loaded = downloads.get(42L)
            assertNotNull(loaded)
            assertEquals("Test gallery", loaded!!.title)
            assertEquals(DownloadInfo.STATE_FINISH, loaded.state)
            assertEquals(1, downloads.getAll().size)

            downloads.upsert(info.apply { title = "Updated" })
            assertEquals("Updated", downloads.get(42L)!!.title)

            downloads.upsertLabel(DownloadLabel("wanted", 1L))
            assertEquals(1, downloads.getLabels().size)
            downloads.deleteLabel("wanted")
            assertTrue(downloads.getLabels().isEmpty())

            downloads.putDirname(42L, "42-Test gallery")
            assertEquals("42-Test gallery", downloads.getDirname(42L))

            downloads.delete(42L)
            assertNull(downloads.get(42L))
        } finally {
            repos.close()
        }
    }

    @Test
    fun historyFiltersAndBlackList() {
        val (repos, _) = open()
        try {
            val history = repos.history()
            history.upsert(HistoryInfo(7L).apply {
                title = "History item"
                mode = 1
                time = 2000L
            })
            assertEquals(1, history.getAll().size)
            history.delete(7L)
            assertTrue(history.getAll().isEmpty())

            val filters = repos.filters()
            val filter = Filter(0, "blocked")
            filters.upsert(filter)
            assertEquals(1, filters.getAll().size)
            filters.delete(filter.id!!)
            assertTrue(filters.getAll().isEmpty())

            val blackList = repos.blackList()
            val item = BlackList("bad-uploader").apply {
                reason = "spam"
                add_time = "2026-01-01"
                mode = 1
            }
            blackList.add(item)
            assertTrue(blackList.contains("bad-uploader"))
            assertFalse(blackList.contains("someone-else"))
            blackList.remove(item.id!!)
            assertFalse(blackList.contains("bad-uploader"))
        } finally {
            repos.close()
        }
    }

    @Test
    fun quickSearchCrud() {
        val (repos, _) = open()
        try {
            val quickSearch = repos.quickSearch()
            val item = QuickSearch(null).apply {
                name = "artist search"
                mode = 2
                category = 4
                keyword = "artist:someone"
                advanceSearch = 3
                minRating = 2
                pageFrom = 10
                pageTo = 20
                time = 500L
            }
            quickSearch.upsert(item)
            assertEquals(1, quickSearch.getAll().size)
            assertEquals("artist:someone", quickSearch.getAll().first().keyword)
            quickSearch.delete(item.id!!)
            assertTrue(quickSearch.getAll().isEmpty())
        } finally {
            repos.close()
        }
    }

    @Test
    fun localFavoritesBookmarksAndTagCache() {
        val (repos, _) = open()
        try {
            val favorites = repos.localFavorites()
            favorites.add(LocalFavoriteInfo(99L).apply {
                title = "Favorite"
                time = 3000L
            })
            assertTrue(favorites.contains(99L))
            assertEquals(1, favorites.getAll().size)
            favorites.remove(99L)
            assertFalse(favorites.contains(99L))

            val bookmarks = repos.bookmarks()
            bookmarks.upsert(BookmarkInfo().apply {
                gid = 55L
                page = 3
                time = 4000L
            })
            assertEquals(1, bookmarks.getAll().size)
            bookmarks.delete(55L, 3)
            assertTrue(bookmarks.getAll().isEmpty())

            val tags = repos.tagCache()
            tags.put(GalleryTags().apply {
                gid = 55L
                rows = "language:chinese"
                artist = "someone"
            })
            assertEquals("someone", tags.get(55L)!!.artist)
            tags.delete(55L)
            assertNull(tags.get(55L))
        } finally {
            repos.close()
        }
    }
}
