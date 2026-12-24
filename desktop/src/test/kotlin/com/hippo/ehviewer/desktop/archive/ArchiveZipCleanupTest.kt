package com.hippo.ehviewer.desktop.archive

import com.sun.nio.file.ExtendedOpenOption
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ

class ArchiveZipCleanupTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.root.toPath() }
    private val dir by lazy { Files.createDirectory(root.resolve("archive-tmp")) }
    private val zip by lazy { Files.writeString(dir.resolve("42-100.zip"), "partial") }
    private val old by lazy { ArchiveTask(id = 100, gid = 42, status = ArchiveTaskStatus.FAILED, tempPath = zip.toString()) }
    private val next by lazy { ArchiveTask(id = 101, gid = 43, tempPath = dir.resolve("43-101.zip").toString()) }
    private val record by lazy { root.resolve("archive_task.json") }
    private fun intents() = ArchiveZipCleanup(root).candidates()

    private class InterruptedPublication : Error()

    private fun interrupt(afterMove: Boolean) {
        ArchiveTaskStore(root).save(old).getOrThrow()
        val broken = ArchiveTaskStore(root) { temp, file ->
            if (afterMove) Files.move(temp, file, REPLACE_EXISTING)
            throw InterruptedPublication()
        }
        val replacement = next
        assertThrows(InterruptedPublication::class.java) { broken.save(replacement, old) }
        assertEquals(1, intents().size)
        assertTrue(Files.exists(zip))
    }

    @Test fun interruptedBeforePublicationPreservesResumableTask() {
        interrupt(false)
        val store = ArchiveTaskStore(root)
        store.retryObsoleteZips()
        assertEquals(old, store.load())
        assertEquals("partial", Files.readString(zip))
        assertTrue(intents().isEmpty())
    }

    @Test fun failedPublicationKeepsOldZipAndDoesNotAuthorizeLaterDeletion() {
        ArchiveTaskStore(root).save(old).getOrThrow()
        val broken = ArchiveTaskStore(root) { _, _ -> throw IOException("disk full") }
        assertTrue(broken.save(next, old).isFailure)
        broken.retryObsoleteZips()
        assertTrue(intents().isEmpty())
        assertEquals("partial", Files.readString(zip))
        assertEquals(old, broken.load())
    }

    @Test fun interruptedAfterPublicationRetriesOnlyObsoleteFileAfterInstallRecovery() {
        interrupt(true)
        val active = Files.writeString(dir.resolve("43-101.zip"), "paused")
        val other = Files.writeString(dir.resolve("42-99.zip"), "unrelated")
        ArchiveTaskStore(root, hasPendingInstall = { true }).retryObsoleteZips()
        assertTrue(Files.exists(zip))
        repeat(2) { ArchiveTaskStore(root).retryObsoleteZips() }
        assertFalse(Files.exists(zip))
        assertEquals(next, ArchiveTaskStore(root).load())
        assertEquals("paused", Files.readString(active))
        assertEquals("unrelated", Files.readString(other))
        assertTrue(intents().isEmpty())
    }

    @Test fun unreadableAndQuarantinedRecordsDoNotAuthorizeDeletion() {
        interrupt(true)
        val retained = Files.move(record, root.resolve("retained"))
        Files.createDirectory(record)
        val store = ArchiveTaskStore(root)
        store.retryObsoleteZips()
        Files.delete(record)
        Files.writeString(record, "{")
        store.retryObsoleteZips()
        assertTrue(Files.exists(record))
        assertNull(store.load())
        Files.move(retained, record)
        store.retryObsoleteZips()
        assertEquals(1, intents().size)
        assertEquals("partial", Files.readString(zip))
    }

    @Test fun sameNameReplacementIsNeverDeleted() {
        interrupt(true)
        val modified = Files.getLastModifiedTime(zip)
        Files.move(zip, dir.resolve("saved.zip"))
        Files.writeString(zip, "private")
        Files.setLastModifiedTime(zip, modified)
        ArchiveTaskStore(root).retryObsoleteZips()
        assertEquals("private", Files.readString(zip))
    }

    @Test fun blockedCleanupSurvivesCompletionOfReplacementTask() {
        val store = ArchiveTaskStore(root, hasPendingInstall = { true })
        store.save(old).getOrThrow()
        store.save(next, old).getOrThrow()
        assertTrue(Files.exists(zip))
        store.discard(next).getOrThrow()
        ArchiveTaskStore(root).retryObsoleteZips()
        assertFalse(Files.exists(zip))
        assertTrue(intents().isEmpty())
    }

    @Test fun restoredPausedTaskProtectsPreviouslyObsoletePath() {
        val store = ArchiveTaskStore(root, hasPendingInstall = { true })
        store.save(old).getOrThrow()
        store.save(next, old).getOrThrow()
        val paused = old.copy(status = ArchiveTaskStatus.PAUSED)
        store.save(paused).getOrThrow()
        ArchiveTaskStore(root).retryObsoleteZips()
        assertEquals(paused, store.load())
        assertEquals("partial", Files.readString(zip))
        assertTrue(intents().isEmpty())
    }

    @Test fun windowsLockedZipIsRetriedEvenAfterNextTaskIsGone() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val store = ArchiveTaskStore(root)
        store.save(old).getOrThrow()
        Files.newByteChannel(zip, READ, ExtendedOpenOption.NOSHARE_DELETE).use {
            store.save(next, old).getOrThrow()
            assertEquals(next, store.load())
            assertTrue(Files.exists(zip))
            assertEquals(1, intents().size)
            store.discard(next).getOrThrow()
        }
        ArchiveTaskStore(root).retryObsoleteZips()
        assertFalse(Files.exists(zip))
        assertTrue(intents().isEmpty())
    }
}
