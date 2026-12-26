package com.hippo.ehviewer.desktop.archive

import com.hippo.ehviewer.client.parser.GalleryPageParser
import com.hippo.ehviewer.spider.SpiderQueen
import com.hippo.ehviewer.core.repo.CoreRepositories
import com.hippo.ehviewer.core.platform.Storage
import com.hippo.ehviewer.core.platform.StorageRef
import java.util.function.BooleanSupplier
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.DownloadLabel
import com.hippo.ehviewer.dao.DownloadInfo.*
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.desktop.platform.NioStorage
import com.hippo.ehviewer.desktop.platform.NioStorageRef
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import com.hippo.ehviewer.desktop.ui.isCurrentOrigin
import com.hippo.ehviewer.desktop.ui.ReaderSession
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import com.hippo.ehviewer.desktop.ui.modeText
import com.hippo.ehviewer.desktop.ui.sourceLabel
import com.hippo.ehviewer.spider.*
import com.sun.nio.file.ExtendedOpenOption
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class RedownloadTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.root.toPath() }
    private val target by lazy { tmp.newFolder("gallery").toPath() }
    private val db by lazy { root.resolve("data.db") }
    private val previous = CoreRepositories.get()
    private lateinit var repos: SqliteRepositories
    private lateinit var engine: DownloadEngine
    private val item = LibraryItem(42).apply {
        title = "gallery"
        token = "0123456789"
        pages = 2
        imageMode = IMAGE_MODE_ORIGIN
        lastPage = 1
        sourcePath = "gallery"
    }
    private fun png(width: Int) = ByteArrayOutputStream().apply {
        ImageIO.write(BufferedImage(width, 2, BufferedImage.TYPE_INT_RGB), "png", this)
    }.toByteArray()
    private val old = png(4)
    private val fresh = png(2)
    private fun page(i: Int) = target.resolve(SpiderDen.generateImageFilename(i, ".png"))
    private val requests = mutableListOf<String>()
    private var fetch: (String) -> ByteArray = { fresh }
    private val fetcher = object : PageFetcher {
        override fun fetchPTokens(url: String, referer: String) = List(100) { "0123456789" }
        override fun fetchPage(pageUrl: String, gid: Long, galleryToken: String) =
            GalleryPageParser.Result().apply {
                imageUrl = "normal"
                originImageUrl = "origin"
            }
        override fun fetchDetail(detailUrl: String) = error("unexpected detail request")
        override fun fetchPageApi(gid: Long, index: Int, pToken: String, showKey: String, previousPToken: String?) =
            error("unexpected api request")
        override fun fetchImage(imageUrl: String, referer: String): ByteArray {
            requests.add(imageUrl)
            return fetch(imageUrl)
        }
    }

    private fun open() {
        repos = SqliteRepositories(db)
        CoreRepositories.init(repos)
        engine = DownloadEngine(NioStorage(root), repos, fetcher, 1, null, pageReplacement(root, repos))
    }

    @Before fun prepare() {
        open()
        repos.downloads().putDirname(42, "gallery")
        repos.library().upsert(item)
        Files.write(page(0), old)
        Files.write(page(1), old)
        Files.writeString(target.resolve("1.jpg"), "user")
        Files.writeString(target.resolve("20241201.jpg"), "photo")
        Files.writeString(target.resolve("notes.txt"), "notes")
    }

    private fun close() {
        engine.close()
        assertTrue(engine.awaitTermination(10, TimeUnit.SECONDS))
        repos.close()
    }

    @After fun cleanup() {
        try { close() } finally { CoreRepositories.init(previous) }
    }

    private fun awaitState(state: Int): DownloadInfo {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (true) {
            val info = repos.downloads().get(42)!!
            if (info.state == state) return info
            if (info.state == STATE_FAILED || System.nanoTime() > deadline) {
                fail("expected $state, got ${info.state} with ${info.downloaded} pages")
            }
            Thread.sleep(10)
        }
    }

    private fun verify(mode: Int, bytes: ByteArray) {
        assertArrayEquals(bytes, Files.readAllBytes(page(0)))
        assertArrayEquals(bytes, Files.readAllBytes(page(1)))
        assertEquals("user", Files.readString(target.resolve("1.jpg")))
        assertEquals("photo", Files.readString(target.resolve("20241201.jpg")))
        assertEquals("notes", Files.readString(target.resolve("notes.txt")))
        val local = repos.library().get(42)!!
        assertEquals(1, local.lastPage)
        assertEquals(mode, local.imageMode)
        assertEquals(mode, repos.downloads().get(42)!!.imageMode)
    }

    private fun withActiveLabel(change: (DownloadInfo) -> Unit) {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        repos.downloads().upsertLabel(DownloadLabel("old", 1))
        repos.library().upsert(item.apply { label = "old" })
        repos.library().upsert(LibraryItem(88).apply { label = "old"; lastPage = 7 })
        repos.downloads().upsert(DownloadInfo(99).apply { label = "old"; downloaded = 3 })
        fetch = {
            started.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            fresh
        }
        val active = engine.redownload(item, "old", false)
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            change(active)
        } finally {
            engine.setListener(null)
            release.countDown()
        }
        awaitState(STATE_FINISH)
    }

    private fun assertStoredLabel(expected: String?) {
        assertEquals(listOfNotNull(expected), repos.downloads().getLabels().map { it.label })
        assertEquals(expected, repos.downloads().get(42)!!.label)
        assertEquals(expected, repos.downloads().get(99)!!.label)
        assertEquals(3, repos.downloads().get(99)!!.downloaded)
        assertEquals(expected, repos.library().get(42)!!.label)
        assertEquals(expected, repos.library().get(88)!!.label)
        assertEquals(7, repos.library().get(88)!!.lastPage)
    }

    @Test fun libraryRemovalSerializesWithFinishedImportAndSurvivesReopen() {
        repos.downloads().upsert(DownloadInfo(77).apply { state = STATE_FINISH; pages = 3 })
        val importing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val deleting = CountDownLatch(1)
        val workers = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val sync = workers.submit {
                repos.syncFinishedDownloadsToLibrary {
                    importing.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    1
                }
            }
            assertTrue(importing.await(5, TimeUnit.SECONDS))
            val removal = workers.submit {
                deleting.countDown()
                engine.removeFromLibrary(77)
            }
            assertTrue(deleting.await(5, TimeUnit.SECONDS))
            release.countDown()
            sync.get(5, TimeUnit.SECONDS)
            removal.get(5, TimeUnit.SECONDS)
        } finally {
            release.countDown()
            workers.shutdownNow()
        }
        close()
        open()
        repos.syncFinishedDownloadsToLibrary { error("deleted task was reimported") }
        assertNull(repos.downloads().get(77))
        assertNull(repos.library().get(77))
        assertNotNull(repos.library().get(42))
    }

    @Test fun failedLibraryRemovalRollsBackAndLeavesActiveTaskRunning() {
        withActiveLabel {
            java.sql.DriverManager.getConnection("jdbc:sqlite:$db").use { other ->
                other.createStatement().use { statement ->
                    statement.executeUpdate(
                        "CREATE TRIGGER fail_remove BEFORE DELETE ON library " +
                            "BEGIN SELECT RAISE(ABORT, 'removal failed'); END"
                    )
                }
            }
            var notifications = 0
            engine.setListener { notifications++ }
            assertThrows(java.sql.SQLException::class.java) { engine.removeFromLibrary(42) }
            assertEquals(0, notifications)
            assertEquals(STATE_DOWNLOAD, repos.downloads().get(42)!!.state)
            assertNotNull(repos.library().get(42))
        }
        assertEquals(STATE_FINISH, repos.downloads().get(42)!!.state)
    }

    @Test fun taskDeletionKeepsLibraryAndLibraryRemovalDetachesActiveTask() {
        repos.downloads().upsert(DownloadInfo(42).apply { state = STATE_FINISH })
        engine.delete(42)
        assertNull(repos.downloads().get(42))
        assertNotNull(repos.library().get(42))
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        fetch = {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            fresh
        }
        try {
            engine.redownload(item, null, false)
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            engine.removeFromLibrary(42)
        } finally {
            release.countDown()
        }
        close()
        open()
        repos.syncFinishedDownloadsToLibrary { error("unexpected import") }
        assertNull(repos.downloads().get(42))
        assertNull(repos.library().get(42))
        assertArrayEquals(old, Files.readAllBytes(page(0)))
    }

    @Test fun renameAndDeleteLabelSurviveActiveDownloadPersistence() {
        withActiveLabel { active ->
            var notifications = 0
            engine.setListener { notifications++ }
            engine.replaceLabel("old", "renamed")
            assertEquals("renamed", active.label)
            assertStoredLabel("renamed")
            assertEquals(1, notifications)
        }
        assertStoredLabel("renamed")
        engine.replaceLabel("renamed", null)
        close()
        open()
        assertStoredLabel(null)
    }

    @Test fun duplicateLabelIsRejectedAndSuccessfulDeleteSurvivesActiveWrite() {
        withActiveLabel { active ->
            repos.downloads().upsertLabel(DownloadLabel("taken", 2))
            var notifications = 0
            engine.setListener { notifications++ }
            assertThrows(IllegalStateException::class.java) { engine.replaceLabel("old", "taken") }
            assertEquals(0, notifications)
            assertEquals("old", active.label)
            assertEquals("old", repos.library().get(42)!!.label)
            assertEquals(listOf("old", "taken"), repos.downloads().getLabels().map { it.label })
            engine.replaceLabel("old", null)
            assertEquals(1, notifications)
            assertNull(active.label)
        }
        assertNull(repos.downloads().get(42)!!.label)
        assertNull(repos.library().get(42)!!.label)
        assertEquals(listOf("taken"), repos.downloads().getLabels().map { it.label })
    }

    @Test fun lateFailureRollsBackLabelChangesAndKeepsActiveTaskUntouched() {
        withActiveLabel { active ->
            java.sql.DriverManager.getConnection("jdbc:sqlite:$db").use { other ->
                other.createStatement().use {
                    it.executeUpdate(
                        "CREATE TRIGGER fail_label BEFORE DELETE ON download_labels " +
                            "BEGIN SELECT RAISE(ABORT, 'last statement failed'); END"
                    )
                }
            }
            var notifications = 0
            engine.setListener { notifications++ }
            for (replacement in listOf("renamed", null)) {
                assertThrows(java.sql.SQLException::class.java) { engine.replaceLabel("old", replacement) }
                assertEquals("old", active.label)
                assertStoredLabel("old")
                assertEquals(0, notifications)
            }
        }
        assertStoredLabel("old")
    }

    @Test fun libraryAndDownloadListReplaceOnlyManagedPages() {
        val metadata = Files.writeString(target.resolve(".ehviewer"), "metadata")
        val nested = Files.writeString(Files.createDirectory(target.resolve("user")).resolve("00000001.png"), "mine")
        val zip = Files.writeString(Files.createDirectories(root.resolve("archive-tmp")).resolve("42-42.zip"), "zip")
        val task = Files.writeString(root.resolve("archive_task.json"), ArchiveTaskCodec.toJson(
            ArchiveTask(id = 42, gid = 42, status = ArchiveTaskStatus.PAUSED, tempPath = zip.toString()),
        ))
        val duplicate = Files.write(target.resolve("00000002.jpg"), old)
        engine.redownload(item, null, false)
        val done = awaitState(STATE_FINISH)
        assertFalse(done.replacePages)
        assertFalse(Files.exists(duplicate))
        verify(IMAGE_MODE_NORMAL, fresh)
        fetch = { old }
        engine.redownload(done, null, true)
        awaitState(STATE_FINISH)
        verify(IMAGE_MODE_ORIGIN, old)
        assertEquals(listOf("normal", "normal", "origin", "origin"), requests)
        assertEquals("metadata", Files.readString(metadata))
        assertEquals("mine", Files.readString(nested))
        assertTrue(Files.exists(task))
        assertEquals("zip", Files.readString(zip))
    }

    @Test fun networkFailureCannotUseOtherModeAndRetrySurvivesRestart() {
        fetch = { if (requests.size > 1 && it == "normal") throw IOException("offline") else fresh }
        engine.redownload(item, null, false)
        assertTrue(awaitState(STATE_FAILED).replacePages)
        verify(IMAGE_MODE_ORIGIN, old)
        close()
        open()
        fetch = { fresh }
        engine.resume(42)
        awaitState(STATE_FINISH)
        verify(IMAGE_MODE_NORMAL, fresh)
    }

    // Stop after NIO's cancellation check, on either side of the guarded rename.
    private fun interruptPublication(beforeMove: Boolean = false, action: () -> Unit) {
        engine.close()
        assertTrue(engine.awaitTermination(5, TimeUnit.SECONDS))
        Files.delete(page(1))
        val stopped = CountDownLatch(1)
        val release = CountDownLatch(1)
        class ObservedRef(val ref: StorageRef) : StorageRef by ref {
            override fun child(name: String): StorageRef = ObservedRef(ref.child(name))
            override fun writeImageAtomically(data: ByteArray, cancelled: BooleanSupplier, commit: StorageRef.ImageCommit) {
                ref.writeImageAtomically(data, cancelled) { move ->
                    if (!beforeMove) commit.publish(move)
                    stopped.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    if (beforeMove) commit.publish(move)
                }
            }
        }
        val nio = NioStorage(root)
        val storage = object : Storage by nio {
            override fun downloadDir(): StorageRef = ObservedRef(nio.downloadDir())
            override fun ensureDirectory(dir: StorageRef) = nio.ensureDirectory((dir as ObservedRef).ref)
        }
        engine = DownloadEngine(storage, repos, fetcher, 1)
        engine.enqueue(item, null, false)
        try {
            assertTrue(stopped.await(5, TimeUnit.SECONDS))
            if (beforeMove) assertFalse(Files.exists(page(1)))
            else assertArrayEquals(fresh, Files.readAllBytes(page(1)))
            action()
        } finally { release.countDown() }
    }

    @Test fun pauseAfterLastCancellationCheckPreventsRenameAndModeChange() {
        interruptPublication(beforeMove = true) { engine.pause(42) }
        assertTrue(engine.pauseAndAwait(42, 5, TimeUnit.SECONDS))
        assertFalse(Files.exists(page(1)))
        assertEquals(IMAGE_MODE_ORIGIN, repos.downloads().get(42)!!.imageMode)
        assertEquals(IMAGE_MODE_ORIGIN, repos.library().get(42)!!.imageMode)
    }

    @Test fun pauseAfterPublicationKeepsMixedMode() {
        interruptPublication { engine.pause(42) }
        assertTrue(engine.pauseAndAwait(42, 5, TimeUnit.SECONDS))
        assertEquals(STATE_PAUSED, repos.downloads().get(42)!!.state)
        assertEquals(IMAGE_MODE_MIXED, repos.downloads().get(42)!!.imageMode)
        assertEquals(IMAGE_MODE_MIXED, repos.library().get(42)!!.imageMode)
    }

    @Test fun requeueAfterPublicationInheritsMixedModeWithoutOldProgress() {
        interruptPublication {
            engine.pause(42)
            engine.enqueue(item, "replacement", true)
        }
        val done = awaitState(STATE_FINISH)
        assertEquals("replacement", done.label)
        assertEquals(IMAGE_MODE_ORIGIN, done.requestedImageMode)
        assertEquals(IMAGE_MODE_MIXED, done.imageMode)
        assertEquals(IMAGE_MODE_MIXED, repos.library().get(42)!!.imageMode)
        assertEquals(listOf("normal"), requests)
    }

    @Test fun deleteAfterPublicationKeepsLibraryModeWithoutRevivingTask() {
        interruptPublication { engine.delete(42) }
        assertTrue(engine.pauseAndAwait(42, 5, TimeUnit.SECONDS))
        assertNull(repos.downloads().get(42))
        assertEquals(IMAGE_MODE_MIXED, repos.library().get(42)!!.imageMode)
    }

    @Test fun lateWriterDrainsBeforeQueuedReplacementStarts() {
        Files.delete(page(1))
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        fetch = { url ->
            if (url == "origin") {
                started.countDown()
                release.await(10, TimeUnit.SECONDS)
                old
            } else fresh
        }
        engine.enqueue(item, null, true)
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            engine.redownload(item, null, false)
            engine.resume(42)
            engine.enqueue(item, null, true)
            assertEquals(listOf(42L), engine.queueOrder)
            assertNull(repos.pendingInstall())
            assertEquals(IMAGE_MODE_ORIGIN, repos.downloads().get(42)!!.imageMode)
            assertEquals(IMAGE_MODE_NORMAL, repos.downloads().get(42)!!.requestedImageMode)
        } finally { release.countDown() }
        awaitState(STATE_FINISH)
        verify(IMAGE_MODE_NORMAL, fresh)
        assertEquals(listOf("origin", "normal", "normal"), requests)
    }

    @Test fun databaseFailureRollsBackPagesModeAndCompletionTogether() {
        java.sql.DriverManager.getConnection("jdbc:sqlite:$db").use { connection ->
            connection.createStatement().use {
                it.executeUpdate("""CREATE TRIGGER fail_commit BEFORE UPDATE OF phase ON archive_install
                    WHEN NEW.phase = 'COMMITTED' BEGIN SELECT RAISE(ABORT, 'commit failed'); END""")
            }
        }
        engine.redownload(item, null, false)
        val failed = awaitState(STATE_FAILED)
        assertTrue(failed.replacePages)
        assertEquals(0L, failed.finishTime)
        assertEquals(2, requests.size)
        assertNull(repos.pendingInstall())
        verify(IMAGE_MODE_ORIGIN, old)
    }

    @Test fun cancelledStagingLeavesOldPagesAndProgress() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        fetch = {
            if (requests.size == 2) {
                started.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
            fresh
        }
        engine.redownload(item, null, false)
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            engine.pause(42)
            verify(IMAGE_MODE_ORIGIN, old)
        } finally { release.countDown() }
        assertTrue(engine.pauseAndAwait(42, 5, TimeUnit.SECONDS))
        assertNull(repos.pendingInstall())
        verify(IMAGE_MODE_ORIGIN, old)
    }

    @Test fun lockedSecondPageRollsBackOnWindows() {
        Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        Files.newByteChannel(page(1), StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE).use {
            engine.redownload(item, null, false)
            awaitState(STATE_FAILED)
            verify(IMAGE_MODE_ORIGIN, old)
        }
        assertNull(repos.pendingInstall())
    }

    @Test fun onlinePreparationReportsNewGalleryRedirectOnSwingAndClosesSession() {
        val detail = com.hippo.ehviewer.client.data.GalleryDetail().apply {
            gid = 123
            token = item.token
            title = "unmapped"
            pages = 2
        }
        val storage = NioStorage(root)
        val outside = Files.createDirectory(root.resolve("outside"))
        com.hippo.ehviewer.desktop.platform.withDirectoryLink(root.resolve("123-unmapped"), outside) {
            runBlocking {
                val session = ReaderSession(this, detail.gid, false, SpiderQueen(storage, detail, fetcher, 1))
                var failure: Exception? = null
                var onSwing = false
                try {
                    session.prepare(onFailure = { error ->
                        failure = error
                        onSwing = javax.swing.SwingUtilities.isEventDispatchThread()
                    }) {
                        assertNull(SpiderDen.getExistingGalleryDownloadDir(storage, detail))
                        session.queen!!.setDetail(detail)
                    }.join()
                    assertTrue(onSwing)
                    assertTrue(failure is IllegalStateException)
                    assertFalse(session.scope.isActive)
                    assertNull(repos.downloads().getDirname(detail.gid))
                    assertTrue(Files.list(outside).use { it.findAny().isEmpty })
                } finally { session.close() }
            }
        }
    }

    @Test fun rejectedRedownloadLeavesCurrentAttemptRunning() {
        Files.delete(page(1))
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        fetch = {
            started.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            fresh
        }
        engine.enqueue(item, null, false)
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            java.sql.DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
                conn.createStatement().use { st ->
                    st.execute("UPDATE download_dirname SET dirname='..' WHERE gid=42")
                    try {
                        assertThrows(IllegalStateException::class.java) {
                            engine.redownload(repos.downloads().get(42), null, true)
                        }
                        assertEquals(STATE_DOWNLOAD, repos.downloads().get(42).state)
                    } finally { st.execute("UPDATE download_dirname SET dirname='gallery' WHERE gid=42") }
                }
            }
        } finally { release.countDown() }
        awaitState(STATE_FINISH)
    }

    @Test fun metadataGuardFailureCanBeRetried() {
        val detail = com.hippo.ehviewer.client.data.GalleryDetail().apply {
            gid = item.gid
            token = item.token
            pages = item.pages
        }
        val metadata = target.resolve(".ehviewer")
        SpiderQueen(NioStorage(root), item, fetcher, 1).use { queen ->
            queen.setDetail(detail)
            Files.delete(metadata)
            val outside = Files.createDirectory(root.resolve("outside"))
            com.hippo.ehviewer.desktop.platform.withDirectoryLink(metadata, outside) {
                queen.setDetail(detail)
                assertTrue(Files.list(outside).use { it.findAny().isEmpty })
            }
            queen.setDetail(detail)
            assertTrue(Files.isRegularFile(metadata))
        }
    }

    @Test fun redirectedDownloadAndOutsideReplacementFailBeforeWriting() {
        val outside = Files.createDirectory(root.resolve("outside"))
        val moved = Files.move(target, outside.resolve("gallery"))
        try {
            assertThrows(IllegalStateException::class.java) {
                pageReplacement(root, repos).install(DownloadInfo(42), NioStorageRef(moved), { fail() }, {}, { it.run() })
            }
            com.hippo.ehviewer.desktop.platform.withDirectoryLink(target, moved) {
                val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
                var finished = false
                SpiderQueen(NioStorage(root), item, fetcher, 2).use { queen ->
                    queen.downloadAll(object : SpiderQueen.DownloadListener {
                        override fun onPageFailure(index: Int, total: Int, error: Throwable) {
                            errors.add(error)
                        }
                        override fun onFinished(success: Int, failed: Int) {
                            finished = success == 0 && failed == item.pages
                        }
                    })
                }
                assertTrue(finished)
                assertEquals(item.pages, errors.size)
                assertTrue(errors.all { it is IllegalStateException })
                engine.enqueue(item, null, false)
                awaitState(STATE_FAILED)
                assertTrue(requests.isEmpty())
                assertNull(repos.pendingInstall())
                assertFalse(Files.exists(moved.resolve(".ehviewer")))
                assertArrayEquals(old, Files.readAllBytes(page(0)))
            }
        } finally { Files.move(moved, target) }
    }

    @Test fun stagingWriteFailureAndBusyJournalPreserveOriginal() {
        val install = pageReplacement(root, repos)
        val info = DownloadInfo(42).apply { pages = 2 }
        assertThrows(IOException::class.java) {
            install.install(info, NioStorageRef(target), {
                Files.write((it as NioStorageRef).path.resolve("00000001.png"), fresh)
                throw IOException("disk full")
            }, {}, { it.run() })
        }
        assertNull(repos.pendingInstall())
        val pending = ArchiveJournal(target.resolve(".eh-archive-${java.util.UUID.randomUUID()}"), 42)
        repos.beginInstall(pending)
        engine.redownload(item, null, false)
        awaitState(STATE_FAILED)
        assertEquals(pending.copy(realRoot = target.parent.toRealPath()), repos.pendingInstall())
        verify(IMAGE_MODE_ORIGIN, old)
    }

    @Test fun repairOneOfHundredPersistsMixedModeAcrossRestart() {
        item.pages = 100
        repos.library().upsert(item)
        for (i in 2..99) Files.write(page(i), old)
        Files.delete(page(1))
        engine.enqueue(item, null, false)
        assertEquals(IMAGE_MODE_MIXED, awaitState(STATE_FINISH).imageMode)
        close()
        open()
        assertEquals(listOf("normal"), requests)
        val local = repos.library().get(42)!!
        val task = repos.downloads().get(42)!!
        assertEquals(IMAGE_MODE_MIXED, local.imageMode)
        assertEquals(IMAGE_MODE_MIXED, task.imageMode)
        assertTrue(sourceLabel(local).contains("混合"))
        assertTrue(modeText(task.imageMode, "4096×2048").contains("混合"))
        assertFalse(isCurrentOrigin(task.imageMode, "4096×2048"))
        assertFalse(isCurrentOrigin(local.imageMode))
        assertArrayEquals(old, Files.readAllBytes(page(0)))
        assertArrayEquals(fresh, Files.readAllBytes(page(1)))
    }

    @Test fun failedRepairPreservesModeAndResumeUsesRequestedMode() {
        Files.delete(page(1))
        fetch = { throw IOException("offline") }
        engine.enqueue(item, null, false)
        val failed = awaitState(STATE_FAILED)
        assertEquals(IMAGE_MODE_NORMAL, failed.requestedImageMode)
        assertEquals(IMAGE_MODE_ORIGIN, failed.imageMode)
        assertEquals(IMAGE_MODE_ORIGIN, repos.library().get(42)!!.imageMode)
        close()
        open()
        fetch = { fresh }
        engine.resume(42)
        assertEquals(IMAGE_MODE_MIXED, awaitState(STATE_FINISH).imageMode)
        assertEquals("normal", requests.last())
    }

    @Test fun partialRepairRecordsMixedAsSoonAsDifferentPageIsPublished() {
        item.pages = 3
        Files.delete(page(1))
        fetch = { if (requests.size > 1) throw IOException("offline") else fresh }
        engine.enqueue(item, null, false)
        assertEquals(IMAGE_MODE_MIXED, awaitState(STATE_FAILED).imageMode)
        assertEquals(IMAGE_MODE_MIXED, repos.library().get(42)!!.imageMode)
        assertArrayEquals(old, Files.readAllBytes(page(0)))
        assertArrayEquals(fresh, Files.readAllBytes(page(1)))
        assertFalse(Files.exists(page(2)))
    }

    @Test fun emptyGalleryDoesNotCountMissingPagesAsOriginals() {
        Files.delete(page(0))
        Files.delete(page(1))
        engine.enqueue(item, null, false)
        awaitState(STATE_FINISH)
        verify(IMAGE_MODE_NORMAL, fresh)
    }

    @Test fun fallbackToOriginalDoesNotMislabelTheRepairAsNormal() {
        Files.delete(page(1))
        fetch = { if (it == "normal") throw IOException("unavailable") else old }
        engine.enqueue(item, null, false)
        val done = awaitState(STATE_FINISH)
        assertEquals(IMAGE_MODE_NORMAL, done.requestedImageMode)
        assertEquals(listOf("normal", "origin"), requests)
        verify(IMAGE_MODE_ORIGIN, old)
    }

    @Test fun sameModeRepairKeepsOriginalMode() {
        Files.delete(page(1))
        engine.enqueue(item, null, true)
        assertEquals(IMAGE_MODE_ORIGIN, awaitState(STATE_FINISH).imageMode)
        assertEquals(IMAGE_MODE_ORIGIN, repos.library().get(42)!!.imageMode)
        assertEquals(listOf("origin"), requests)
    }
}
