package com.hippo.ehviewer.desktop.archive

import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.sun.nio.file.ExtendedOpenOption
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ArchiveTaskControllerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.root.toPath() }
    private val store by lazy { ArchiveTaskStore(root) }
    private val zip by lazy { Files.createDirectories(root.resolve("archive-tmp")).resolve("42-100.zip") }
    private val task by lazy {
        ArchiveTask(id = 100, gid = 42, tempPath = zip.toString(), status = ArchiveTaskStatus.DOWNLOADING)
    }
    private val next by lazy {
        task.copy(id = 101, gid = 43, tempPath = zip.resolveSibling("43-101.zip").toString())
    }

    private val record by lazy { root.resolve("archive_task.json") }
    @Volatile private var failWrites = false
    private val unreliable by lazy {
        ArchiveTaskStore(root) { temp, destination ->
            if (failWrites) throw IOException("disk full")
            Files.move(temp, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    @Test fun unreadableRecordBlocksReplacementUntilRetryRestoresPausedTask() = runBlocking {
        val paused = task.copy(status = ArchiveTaskStatus.PAUSED)
        store.save(paused)
        Files.writeString(zip, "partial")
        val retained = Files.move(record, root.resolve("retained"))
        Files.createDirectory(record)
        val controller = ArchiveTaskController(this, store, { fail("unexpected download") }, {})
        assertNull(controller.restore())
        assertEquals(ArchiveRetry.RESTORE, controller.storageIssue.value?.retry)
        assertNull(controller.retryStorage())
        assertFalse(controller.canStart)
        assertFalse(controller.start(next))
        assertTrue(Files.isDirectory(record))
        Files.delete(record)
        Files.move(retained, record)
        assertEquals(paused, controller.retryStorage())
        assertNull(controller.storageIssue.value)
        assertFalse(controller.canStart)
        assertEquals("partial", Files.readString(zip))
    }

    @Test fun failedFirstSaveDoesNotStartNetworkOrDiscardFailedTask() = runBlocking {
        val failed = task.copy(status = ArchiveTaskStatus.FAILED)
        store.save(failed)
        Files.writeString(zip, "partial")
        val controller = ArchiveTaskController(this, unreliable, { fail("unexpected download") }, {})
        assertEquals(failed, controller.restore())
        failWrites = true
        assertFalse(controller.start(next))
        assertTrue(controller.storageIssue.value!!.message.contains("disk full"))
        controller.resume()
        assertNotNull(controller.storageIssue.value)
        assertEquals(failed, store.load())
        assertEquals("partial", Files.readString(zip))
    }

    @Test fun windowsReadLockBlocksNewTasksWithoutChangingOldRecord() = runBlocking {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val paused = task.copy(status = ArchiveTaskStatus.PAUSED)
        store.save(paused).getOrThrow()
        val before = Files.readAllBytes(record)
        val controller = ArchiveTaskController(this, store, { fail("unexpected download") }, {})
        Files.newByteChannel(record, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_READ).use {
            assertNull(controller.restore())
            assertEquals(ArchiveRetry.RESTORE, controller.storageIssue.value?.retry)
            assertFalse(controller.start(next))
        }
        assertArrayEquals(before, Files.readAllBytes(record))
        assertEquals(paused, controller.retryStorage())
        assertNull(controller.storageIssue.value)
    }

    @Test fun failedCreationCanBeRetriedAfterDiskRecovers() = runBlocking {
        val attempts = AtomicInteger()
        val controller = ArchiveTaskController(this, unreliable, { worker ->
            attempts.incrementAndGet()
            worker.status = ArchiveTaskStatus.DONE
        }) {}
        withContext(Dispatchers.Swing) {
            failWrites = true
            assertFalse(controller.start(task))
            assertNull(store.load())
            assertTrue(controller.canStart)
            assertNotNull(controller.storageIssue.value)
            failWrites = false
            assertTrue(controller.start(task))
            assertNull(controller.storageIssue.value)
        }
        val workers = coroutineContext.job.children.toList()
        withTimeout(5000) { workers.joinAll() }
        assertEquals(1, attempts.get())
    }

    @Test fun damagedRecordIsIsolatedAndDoesNotBlockNewDownloads() = runBlocking {
        Files.writeString(record, "{")
        val controller = ArchiveTaskController(this, store, {}, {})
        assertNull(controller.restore())
        assertTrue(controller.canStart)
        assertTrue(controller.storageIssue.value!!.message.contains("archive_task.json.invalid-"))
        assertNull(controller.storageIssue.value!!.retry)
        assertFalse(Files.exists(record))
    }

    @Test fun progressWriteFailureIsNonFatalAndNextCheckpointClearsWarning() = runBlocking {
        val done = CompletableDeferred<Unit>()
        lateinit var controller: ArchiveTaskController
        controller = ArchiveTaskController(this, unreliable, { worker ->
            failWrites = true
            worker.downloadedBytes = 7
            controller.checkpoint(worker)
            assertNotNull(controller.storageIssue.value)
            assertEquals(0L, store.load()!!.downloadedBytes)
            failWrites = false
            worker.downloadedBytes = 14
            controller.checkpoint(worker)
            assertNull(controller.storageIssue.value)
            assertEquals(14L, store.load()!!.downloadedBytes)
            worker.status = ArchiveTaskStatus.DONE
        }) { if (it.status == ArchiveTaskStatus.DONE) done.complete(Unit) }
        withContext(Dispatchers.Swing) { assertTrue(controller.start(task)) }
        withTimeout(5000) { done.await() }
    }

    @Test fun pausedSnapshotCanBeSavedAfterStorageRecovers() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val controller = ArchiveTaskController(this, unreliable, { worker ->
            worker.downloadedBytes = 17
            entered.complete(Unit)
            awaitCancellation()
        }) {}
        withContext(Dispatchers.Swing) { controller.start(task) }
        withTimeout(5000) { entered.await() }
        failWrites = true
        withContext(Dispatchers.Swing) { controller.pause() }
        val workers = coroutineContext.job.children.toList()
        withTimeout(5000) { workers.joinAll() }
        assertEquals(ArchiveRetry.SAVE, controller.storageIssue.value?.retry)
        assertFalse(controller.canStart)
        assertEquals(ArchiveTaskStatus.DOWNLOADING, store.load()?.status)
        failWrites = false
        withContext(Dispatchers.Swing) { controller.retryStorage() }
        assertNull(controller.storageIssue.value)
        assertEquals(ArchiveTaskStatus.PAUSED, store.load()?.status)
        assertEquals(17L, store.load()?.downloadedBytes)
    }

    @Test fun cancellationStillCleansUpWhenSavingCancelledStateFails() = runBlocking {
        Files.writeString(zip, "partial")
        store.save(task.copy(status = ArchiveTaskStatus.PAUSED))
        val controller = ArchiveTaskController(this, unreliable, {}, {})
        controller.restore()
        failWrites = true
        controller.cancel()
        assertNull(controller.storageIssue.value)
        assertNull(store.load())
        assertFalse(Files.exists(zip))
        assertTrue(controller.canStart)
    }

    @Test fun failedCleanupBlocksReplacementAndCanBeRetried() = runBlocking {
        Files.writeString(zip, "partial")
        store.save(task.copy(status = ArchiveTaskStatus.PAUSED))
        val controller = ArchiveTaskController(this, unreliable, {}, {})
        controller.restore()
        Files.delete(record)
        Files.createDirectory(record)
        failWrites = true
        controller.cancel()
        assertEquals(ArchiveRetry.CLEANUP, controller.storageIssue.value?.retry)
        assertFalse(controller.start(next))
        assertTrue(Files.exists(zip))
        Files.delete(record)
        controller.retryStorage()
        assertNull(controller.storageIssue.value)
        assertFalse(Files.exists(zip))
        assertTrue(controller.canStart)
    }

    @Test fun completedDownloadAllowsAnotherGalleryWithoutRestart() = runBlocking {
        val completed = mutableListOf<Long>()
        val controller = ArchiveTaskController(this, store, { worker ->
            worker.status = ArchiveTaskStatus.DONE
        }) { if (it.status == ArchiveTaskStatus.DONE) completed.add(it.gid) }
        for (request in listOf(task, next)) {
            withContext(Dispatchers.Swing) {
                assertTrue(controller.canStart)
                assertTrue(controller.start(request))
                assertFalse(controller.canStart)
                assertFalse(controller.start(request))
            }
            val workers = coroutineContext.job.children.toList()
            withTimeout(5000) { workers.joinAll() }
        }
        assertEquals(listOf(42L, 43L), completed)
    }

    @Test fun resumingFailedTaskReusesItsPartialZip() = runBlocking {
        val partial = task.copy(status = ArchiveTaskStatus.FAILED, downloadedBytes = 7)
        Files.writeString(zip, "partial")
        store.save(partial)
        val done = CompletableDeferred<Unit>()
        val controller = ArchiveTaskController(this, store, { worker ->
            assertEquals(partial.id, worker.id)
            assertEquals(7L, worker.downloadedBytes)
            assertEquals("partial", Files.readString(zip))
            worker.status = ArchiveTaskStatus.DONE
        }) { if (it.status == ArchiveTaskStatus.DONE) done.complete(Unit) }
        withContext(Dispatchers.Swing) {
            assertEquals(partial, controller.restore())
            assertTrue(controller.canStart)
            controller.resume()
        }
        withTimeout(5000) { done.await() }
        assertNull(store.load())
    }

    @Test fun failedDownloadRetainsZipUntilUserChoosesNewGallery() = runBlocking {
        Files.writeString(zip, "partial")
        val failed = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        val controller = ArchiveTaskController(this, store, { worker ->
            if (worker.gid == task.gid) throw IOException("network")
            worker.status = ArchiveTaskStatus.DONE
        }) {
            if (it.status == ArchiveTaskStatus.FAILED) failed.complete(Unit)
            if (it.status == ArchiveTaskStatus.DONE) done.complete(Unit)
        }
        withContext(Dispatchers.Swing) { controller.start(task) }
        withTimeout(5000) { failed.await() }
        withContext(Dispatchers.Swing) {
            assertTrue(controller.canStart)
            assertTrue(Files.exists(zip))
            assertTrue(controller.start(next))
            assertFalse(Files.exists(zip))
        }
        withTimeout(5000) { done.await() }
    }

    @Test fun cancelAfterProgressRejectsLateCheckpointAndKeepsNextTask() = runBlocking {
        val progress = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        lateinit var old: ArchiveTask
        lateinit var controller: ArchiveTaskController
        var latest: ArchiveTask? = null
        controller = ArchiveTaskController(this, store, { worker ->
            if (worker.gid == next.gid) {
                worker.status = ArchiveTaskStatus.DONE
                return@ArchiveTaskController
            }
            old = worker
            Files.writeString(zip, "partial")
            worker.downloadedBytes = 7
            controller.publish(worker)
            progress.complete(Unit)
            check(release.await(5, TimeUnit.SECONDS))
            controller.checkpoint(worker)
        }) { latest = it }
        withContext(Dispatchers.Swing) { controller.start(task) }
        try {
            withTimeout(5000) { progress.await() }
            withContext(Dispatchers.Swing) {
                assertNotSame(old, latest)
                assertEquals(7L, latest!!.downloadedBytes)
                controller.cancel()
                assertFalse(controller.canStart)
                assertFalse(controller.start(next))
                assertEquals(ArchiveTaskStatus.CANCELLED, store.load()?.status)
            }
        } finally {
            release.countDown()
        }
        val workers = coroutineContext.job.children.toList()
        withTimeout(5000) { workers.joinAll() }
        assertNull(store.load())
        assertFalse(Files.exists(zip))
        assertEquals(ArchiveTaskStatus.CANCELLED, latest!!.status)
        withContext(Dispatchers.Swing) {
            assertTrue(controller.canStart)
            assertTrue(controller.start(next))
            controller.checkpoint(old)
            store.discard(old)
            assertEquals(next, store.load())
        }
    }

    @Test fun immediateResumeWaitsForOldWriterBeforeReusingZip() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val attempts = AtomicInteger()
        val done = CompletableDeferred<Unit>()
        lateinit var controller: ArchiveTaskController
        lateinit var first: ArchiveTask
        controller = ArchiveTaskController(this, store, { worker ->
            if (attempts.incrementAndGet() == 1) {
                first = worker
                Files.writeString(zip, "partial")
                worker.downloadedBytes = 7
                entered.complete(Unit)
                check(release.await(5, TimeUnit.SECONDS))
            } else {
                assertEquals(7L, worker.downloadedBytes)
                assertEquals("partial", Files.readString(zip))
                first.downloadedBytes = 999
                controller.checkpoint(first)
                assertEquals(7L, store.load()!!.downloadedBytes)
                worker.status = ArchiveTaskStatus.DONE
            }
        }) { if (it.status == ArchiveTaskStatus.DONE) done.complete(Unit) }
        withContext(Dispatchers.Swing) { controller.start(task) }
        try {
            withTimeout(5000) { entered.await() }
            withContext(Dispatchers.Swing) {
                controller.pause()
                assertEquals(ArchiveTaskStatus.PAUSED, store.load()?.status)
                assertFalse(controller.start(next))
                controller.resume()
                assertEquals(1, attempts.get())
            }
        } finally {
            release.countDown()
        }
        withTimeout(5000) { done.await() }
        assertNull(store.load())
        assertFalse(Files.exists(zip))
    }

    @Test fun restartDiscardsCancelledDownloadButPreservesPausedZip() = runBlocking {
        Files.writeString(zip, "partial")
        val controller = ArchiveTaskController(this, store, {}, {})
        store.save(task.copy(status = ArchiveTaskStatus.PAUSED))
        assertEquals(ArchiveTaskStatus.PAUSED, controller.restore()?.status)
        assertFalse(controller.canStart)
        assertFalse(controller.start(next))
        assertTrue(Files.exists(zip))
        store.save(task.copy(status = ArchiveTaskStatus.CANCELLED))
        assertNull(controller.restore())
        assertFalse(Files.exists(zip))
        assertNull(store.load())
    }

    @Test fun cancellationAfterCommitDoesNotResurrectOrUndoCompletedTask() = runBlocking {
        val committed = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val finished = CompletableDeferred<ArchiveTaskStatus>()
        val controller = ArchiveTaskController(this, store, { worker ->
            worker.status = ArchiveTaskStatus.DONE
            committed.complete(Unit)
            check(release.await(5, TimeUnit.SECONDS))
        }) { if (it.status == ArchiveTaskStatus.DONE) finished.complete(it.status) }
        withContext(Dispatchers.Swing) { controller.start(task) }
        try {
            withTimeout(5000) { committed.await() }
            withContext(Dispatchers.Swing) { controller.cancel() }
        } finally {
            release.countDown()
        }
        assertEquals(ArchiveTaskStatus.DONE, withTimeout(5000) { finished.await() })
        assertNull(store.load())
    }

    @Test fun failedDownloadCanBeCancelledAfterRestart() = runBlocking {
        Files.writeString(zip, "partial")
        val failed = CompletableDeferred<Unit>()
        val original = ArchiveTaskController(this, store, { throw IOException("network") }) {
            if (it.status == ArchiveTaskStatus.FAILED) failed.complete(Unit)
        }
        withContext(Dispatchers.Swing) { original.start(task) }
        withTimeout(5000) { failed.await() }
        val restarted = ArchiveTaskController(this, store, {}, {})
        withContext(Dispatchers.Swing) {
            assertEquals(ArchiveTaskStatus.FAILED, restarted.restore()?.status)
            restarted.cancel()
        }
        assertFalse(Files.exists(zip))
        assertNull(store.load())
    }

    @Test fun fallbackAndFailedPublishPreserveLastValidSnapshot() {
        val fallback = ArchiveTaskStore(root) { _, _ ->
            throw AtomicMoveNotSupportedException("a", "b", "unsupported")
        }
        store.save(task)
        val paused = task.copy(status = ArchiveTaskStatus.PAUSED)
        fallback.save(paused)
        assertEquals(paused, store.load())
        ArchiveTaskStore(root) { _, _ -> throw IOException("injected failure") }.save(task)
        assertEquals(paused, store.load())
        assertFalse(Files.list(root).use { paths -> paths.anyMatch { it.toString().endsWith(".tmp") } })
    }

    @Test fun discardNeverDeletesUnmanagedFiles() {
        for (file in listOf(root.resolve("42-100.zip"), zip.resolveSibling("personal.zip"), zip.resolveSibling("43-100.zip"))) {
            Files.writeString(file, "mine")
            store.discard(task.copy(tempPath = file.toString()))
            assertEquals("mine", Files.readString(file))
        }
    }
}
