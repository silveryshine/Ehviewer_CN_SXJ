package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.sql.DriverManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

class LibraryOperationsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun damagedRowRejectsAllThreeOperationsWithoutLosingOriginal() = runBlocking {
        val file = tmp.root.toPath().resolve("library.db")
        SqliteRepositories(file).use { repos ->
            DriverManager.getConnection("jdbc:sqlite:$file").use { db ->
                db.createStatement().use { statement ->
                    // Valid JSON with a mismatched gid would otherwise accept json_set.
                    val original = """{"gid":77,"lastPage":6}"""
                    statement.execute("INSERT INTO library(gid,data) VALUES(42,'$original')")
                    val warnings = mutableListOf<String>()
                    val operations = listOf<() -> Any?>(
                        { repos.library().upsert(LibraryItem(42).apply { sourceType = LibraryItem.SOURCE_ZIP }) },
                        { repos.saveLibraryProgress(42, 8, 10, true) },
                        { repos.library().get(42) },
                    )
                    for (work in operations) {
                        launchLibraryOperation("本地库操作", 42,
                            isCurrent = { assertTrue(SwingUtilities.isEventDispatchThread()); true },
                            onFailure = { warnings.add(it) },
                            onSuccess = { fail("unexpected success") },
                            work = work,
                        ).join()
                    }
                    assertThrows(IllegalStateException::class.java) {
                        repos.library().updateProgress(42, 9, 11)
                    }
                    assertEquals(3, warnings.size)
                    assertTrue(warnings.all { it.contains("损坏") })
                    statement.executeQuery("SELECT data FROM library WHERE gid=42").use {
                        assertTrue(it.next())
                        assertEquals(original, it.getString(1))
                    }
                }
            }
        }
    }

    @Test fun staleCompletionsAndCancellationAreSilent() = runBlocking {
        for (failure in listOf(false, true)) {
            val release = CountDownLatch(1)
            val started = CountDownLatch(1)
            var current = true
            var completed = false
            val job = launchLibraryOperation("旧请求", 42,
                isCurrent = { current },
                onFailure = { fail("stale error") },
                onSuccess = { _: Unit -> fail("stale success") },
            ) {
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                completed = true
                if (failure) error("late failure")
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            current = false
            release.countDown()
            job.join()
            assertTrue(completed)
        }
        val cancelled = launchLibraryOperation<Unit>("取消", 42,
            isCurrent = { true }, onFailure = { fail("unexpected error") },
        ) { throw CancellationException("cancel") }
        cancelled.join()
        assertTrue(cancelled.isCancelled)
    }

    @Test fun archiveProgressCannotModifyDownloadAfterRejectedRegistration() = runBlocking {
        SqliteRepositories(tmp.root.toPath().resolve("library.db")).use { repos ->
            repos.library().upsert(LibraryItem(42).apply { sourcePath = "original"; lastPage = 1 })
            assertThrows(IllegalStateException::class.java) {
                repos.saveLibraryProgress(42, 5, 10, true)
            }
            assertEquals(1, repos.library().get(42).lastPage)
            var page = -1
            launchLibraryOperation("保存进度", 42,
                isCurrent = { true },
                onFailure = { fail(it) },
                onSuccess = { row: LibraryItem? ->
                    assertTrue(SwingUtilities.isEventDispatchThread())
                    page = row!!.lastPage
                },
            ) { repos.saveLibraryProgress(42, 3, 11, false) }.join()
            assertEquals(3, page)
        }
    }
}
