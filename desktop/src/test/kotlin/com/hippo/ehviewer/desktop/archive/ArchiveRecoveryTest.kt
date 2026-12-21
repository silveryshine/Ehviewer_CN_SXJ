package com.hippo.ehviewer.desktop.archive

import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.util.UUID

class ArchiveRecoveryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val config by lazy { tmp.root.toPath() }
    private val database by lazy { config.resolve("ehviewer.db") }
    private val target by lazy { tmp.newFolder("gallery").toPath() }
    private val work by lazy { target.resolve(".eh-archive-${UUID.randomUUID()}") }
    private val entry by lazy { ArchiveJournal(work, 42L) }
    private val names = listOf("00000001.jpg", "00000002.jpg")
    private val taskFile by lazy { config.resolve("archive_task.json") }
    private val zip by lazy { Files.createDirectories(config.resolve("archive-tmp")).resolve("42-42.zip") }

    @Before fun prepare() {
        Files.writeString(zip, "zip")
        Files.writeString(taskFile, ArchiveTaskCodec.toJson(ArchiveTask(
            id = 42, status = ArchiveTaskStatus.EXTRACTING, tempPath = zip.toString(), archiveReady = true,
        )))
        SqliteRepositories(database).use { it.beginInstall(entry) }
        Files.createDirectories(entry.backup)
        Files.createDirectories(entry.staged)
        val old = names.map { Files.writeString(target.resolve(it), "old-$it") }
        val pages = names.map { Files.writeString(entry.staged.resolve(it), "new-$it") }
        entry.writePlan(old, pages)
        Files.writeString(target.resolve(".spider"), "progress")
    }

    private fun advance(phase: InstallPhase) {
        SqliteRepositories(database).use { it.advanceInstall(work, phase) }
    }

    private fun replace(count: Int) {
        advance(InstallPhase.BACKING_UP)
        names.forEach { Files.move(target.resolve(it), entry.backup.resolve(it)) }
        advance(InstallPhase.REPLACING)
        names.take(count).forEach { Files.move(entry.staged.resolve(it), target.resolve(it)) }
    }

    private fun verifyRestart(committed: Boolean = false) {
        repeat(2) {
            SqliteRepositories(database).use { repos ->
                recoverArchiveInstall(repos)
                assertNull(repos.pendingInstall())
                assertEquals(committed, repos.downloads().get(42L) != null)
            }
            assertFalse(Files.exists(work))
            assertEquals("progress", Files.readString(target.resolve(".spider")))
            for (name in names) {
                val prefix = if (committed) "new" else "old"
                assertEquals("$prefix-$name", Files.readString(target.resolve(name)))
            }
            assertEquals(!committed, Files.exists(taskFile))
            assertEquals(!committed, Files.exists(zip))
            if (!committed) assertTrue(ArchiveTaskCodec.fromJson(Files.readString(taskFile)).archiveReady)
        }
    }

    @Test fun extractingWithPartialManifest() {
        Files.writeString(work.resolve("transaction.json"), "{")
        verifyRestart()
    }

    @Test fun interruptedBackup() {
        advance(InstallPhase.BACKING_UP)
        Files.move(target.resolve(names.first()), entry.backup.resolve(names.first()))
        verifyRestart()
    }

    @Test fun interruptedReplacement() {
        replace(1)
        verifyRestart()
    }

    @Test fun interruptedRollbackOfNewFiles() {
        replace(2)
        Files.move(target.resolve(names.first()), entry.staged.resolve(names.first()))
        verifyRestart()
    }

    @Test fun interruptedRestoreOfSameNameOriginals() {
        replace(0)
        advance(InstallPhase.RESTORING)
        Files.move(entry.backup.resolve(names.first()), target.resolve(names.first()))
        verifyRestart()
    }

    @Test fun transactionFailureUndoesMarkerAndDatabaseChanges() {
        replace(2)
        SqliteRepositories(database).use { repos ->
            assertThrows(IOException::class.java) {
                repos.inTransaction {
                    repos.downloads().upsert(DownloadInfo(42L))
                    repos.advanceInstall(work, InstallPhase.COMMITTED)
                    throw IOException("before commit")
                }
            }
        }
        verifyRestart()
    }

    @Test fun committedWithPartialCleanupKeepsNewFiles() {
        replace(2)
        SqliteRepositories(database).use { repos ->
            repos.inTransaction {
                repos.downloads().upsert(DownloadInfo(42L))
                repos.advanceInstall(work, InstallPhase.COMMITTED)
            }
        }
        Files.delete(entry.backup.resolve(names.first()))
        Files.delete(work.resolve("transaction.json"))
        verifyRestart(true)
    }

    @Test fun conflictPreservesJournalUntilNextRestart() {
        replace(0)
        val conflict = Files.createDirectory(target.resolve(names.last()))
        SqliteRepositories(database).use { repos ->
            assertThrows(IOException::class.java) { recoverArchiveInstall(repos) }
            assertEquals(InstallPhase.RESTORING, repos.pendingInstall()?.phase)
            assertTrue(Files.exists(entry.backup.resolve(names.last())))
        }
        Files.delete(conflict)
        verifyRestart()
    }
}
