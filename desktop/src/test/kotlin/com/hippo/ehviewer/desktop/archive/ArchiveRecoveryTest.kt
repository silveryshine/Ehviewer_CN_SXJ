package com.hippo.ehviewer.desktop.archive

import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import com.hippo.ehviewer.desktop.platform.withDirectoryLink
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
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

    @Test fun redirectedTargetWorkOrBackupRetainsOriginalsForRetry() {
        replace(1)
        SqliteRepositories(database).use { repos ->
            for (dir in listOf(target, work, entry.backup, entry.staged)) {
                val relocated = Files.move(dir, config.resolve("relocated"))
                try {
                    withDirectoryLink(dir, relocated) {
                        assertThrows(IOException::class.java) { recoverArchiveInstall(repos, config) }
                        assertEquals(InstallPhase.REPLACING, repos.pendingInstall()?.phase)
                        assertEquals("old-${names.first()}", Files.readString(entry.backup.resolve(names.first())))
                        assertEquals("new-${names.first()}", Files.readString(target.resolve(names.first())))
                    }
                } finally { Files.move(relocated, dir) }
            }
        }
        verifyRestart()
    }

    @Test fun windowsRootAliasesRecoverInBothDirectionsWithoutRewritingJournalKeys() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val long = config.toRealPath()
        val process = ProcessBuilder("cmd.exe", "/d", "/u", "/c", "for %I in (.) do @echo %~fsI")
            .directory(long.toFile()).start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_16LE).readText().trim()
        check(process.waitFor() == 0 && output.isNotEmpty())
        val short = Path.of(output).normalize()
        org.junit.Assume.assumeTrue("No 8.3 alias on this volume", short != long)
        assertEquals(long, short.toRealPath())
        for ((index, roots) in listOf(short to long, long to short, short to short).withIndex()) {
            val (recorded, configured) = roots
            val db = config.resolve("alias-$index.db")
            val gallery = Files.createDirectory(recorded.resolve("album$index"))
            val journal = ArchiveJournal(gallery.resolve(".eh-archive-${UUID.randomUUID()}"), 1L)
            val file = gallery.resolve(names.first())
            val saved = Files.createDirectories(journal.backup).resolve(file.fileName)
            val staged = Files.createDirectories(journal.staged).resolve(file.fileName)
            Files.writeString(saved, "original")
            Files.writeString(file, "replacement")
            journal.writePlan(listOf(file), listOf(staged))
            SqliteRepositories(db).use { it.beginInstall(journal.copy(phase = InstallPhase.REPLACING)) }
            if (index == 2) {
                java.sql.DriverManager.getConnection("jdbc:sqlite:$db").use { connection ->
                    connection.createStatement().use { it.executeUpdate("UPDATE archive_install SET real_root=NULL") }
                }
            }
            SqliteRepositories(db).use { repos ->
                assertEquals(journal.work, repos.pendingInstall()?.work)
                repeat(2) { recoverArchiveInstall(repos, configured) }
                assertNull(repos.pendingInstall())
                assertEquals("original", Files.readString(file))
                assertFalse(Files.exists(journal.work))
            }
        }
    }

    @Test fun junctionToSameRootCannotSubstituteForConfiguredPath() {
        replace(1)
        val alias = config.resolveSibling("alias-${UUID.randomUUID()}")
        withDirectoryLink(alias, config) {
            assertEquals(config.toRealPath(), alias.toRealPath())
            SqliteRepositories(database).use { repos ->
                assertThrows(IOException::class.java) { recoverArchiveInstall(repos, alias) }
                assertEquals(work, repos.pendingInstall()?.work)
                assertEquals("old-${names.first()}", Files.readString(entry.backup.resolve(names.first())))
                assertEquals("new-${names.first()}", Files.readString(target.resolve(names.first())))
            }
        }
        verifyRestart()
    }

    @Test fun rootChangedDuringBackupOrReplacement() {
        for (phase in listOf(InstallPhase.BACKING_UP, InstallPhase.REPLACING)) {
            val root = Files.createDirectory(config.resolve(phase.name))
            val gallery = Files.createDirectory(root.resolve("pictures"))
            val record = ArchiveJournal(gallery.resolve(".eh-redownload-${UUID.randomUUID()}"), 1L)
            val db = config.resolve("$phase.db")
            val file = gallery.resolve("00000001.jpg")
            val saved = Files.createDirectories(record.backup).resolve(file.fileName)
            val staged = Files.createDirectories(record.staged).resolve(file.fileName)
            Files.writeString(saved, "original")
            Files.writeString(staged, "new")
            record.writePlan(listOf(file), listOf(staged))
            if (phase == InstallPhase.REPLACING) Files.move(staged, file)
            SqliteRepositories(db).use { it.beginInstall(record.copy(phase = phase)) }
            val moved = Files.move(root, config.resolve("elsewhere"))
            try {
                withDirectoryLink(root, moved) {
                    SqliteRepositories(db).use { repos ->
                        assertThrows(IOException::class.java) { recoverArchiveInstall(repos, moved) }
                        assertThrows(IOException::class.java) { recoverArchiveInstall(repos, root) }
                        assertEquals(phase, repos.pendingInstall()?.phase)
                        assertEquals("original", Files.readString(saved))
                        assertEquals("new", Files.readString(if (phase == InstallPhase.REPLACING) file else staged))
                    }
                }
            } finally { Files.move(moved, root) }
            SqliteRepositories(db).use { repos ->
                repeat(2) { recoverArchiveInstall(repos, root) }
                assertNull(repos.pendingInstall())
                assertEquals("original", Files.readString(file))
            }
        }
    }

    @Test fun legacyJournalRequiresConfiguredRoot() {
        replace(1)
        java.sql.DriverManager.getConnection("jdbc:sqlite:$database").use { db ->
            db.createStatement().use {
                it.execute("ALTER TABLE archive_install DROP COLUMN real_root")
                it.execute("ALTER TABLE archive_install DROP COLUMN gallery_gid")
            }
        }
        SqliteRepositories(database).use { repos ->
            assertThrows(IOException::class.java) { recoverArchiveInstall(repos) }
            assertThrows(IOException::class.java) { recoverArchiveInstall(repos, target) }
            assertNotNull(repos.pendingInstall())
            recoverArchiveInstall(repos, config)
        }
        verifyRestart()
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

    @Test fun currentManifestRejectsNonPagesBeforeMovingAnything() {
        replace(1)
        val user = Files.writeString(target.resolve("1.jpg"), "mine")
        val manifest = work.resolve("transaction.json")
        val original = Files.readString(manifest)
        for (key in listOf("old", "new")) {
            val plan = com.alibaba.fastjson.JSON.parseObject(original)
            plan.getJSONArray(key).add("1.jpg")
            Files.writeString(manifest, plan.toJSONString())
            SqliteRepositories(database).use { repos ->
                assertThrows(IOException::class.java) { recoverArchiveInstall(repos) }
                assertEquals(InstallPhase.REPLACING, repos.pendingInstall()?.phase)
            }
            assertEquals("mine", Files.readString(user))
            assertEquals("new-00000001.jpg", Files.readString(target.resolve(names.first())))
        }
        Files.writeString(manifest, original)
        verifyRestart()
    }

    @Test fun legacyRollbackRestoresShortNumericImageWithoutTreatingItAsAPage() {
        replace(1)
        val manifest = work.resolve("transaction.json")
        val plan = com.alibaba.fastjson.JSON.parseObject(Files.readString(manifest))
        plan.remove("version")
        plan.getJSONArray("old").add("123.png")
        Files.writeString(manifest, plan.toJSONString())
        Files.writeString(entry.backup.resolve("123.png"), "mine")
        verifyRestart()
        assertEquals("mine", Files.readString(target.resolve("123.png")))
    }

    @Test fun committedCleanupRescuesLegacyFileWithoutManifestAndNeverOverwrites() {
        replace(2)
        SqliteRepositories(database).use { repos ->
            repos.inTransaction {
                repos.downloads().upsert(DownloadInfo(42L))
                repos.advanceInstall(work, InstallPhase.COMMITTED)
            }
        }
        Files.delete(work.resolve("transaction.json"))
        val saved = Files.writeString(entry.backup.resolve("2024.webp"), "saved")
        val conflict = Files.writeString(target.resolve("2024.webp"), "current")
        SqliteRepositories(database).use { repos ->
            assertThrows(IOException::class.java) { recoverArchiveInstall(repos) }
            assertEquals(InstallPhase.COMMITTED, repos.pendingInstall()?.phase)
        }
        assertEquals("current", Files.readString(conflict))
        assertEquals("saved", Files.readString(saved))
        Files.move(conflict, target.resolve("another.webp"))
        verifyRestart(true)
        assertEquals("saved", Files.readString(conflict))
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

    private fun recoverCommitted(json: String) {
        replace(2)
        advance(InstallPhase.COMMITTED)
        Files.writeString(taskFile, json)
        repeat(2) {
            SqliteRepositories(config.resolve(".").resolve("ehviewer.db")).use { repos ->
                recoverArchiveInstall(repos)
                assertNull(repos.pendingInstall())
            }
        }
        assertFalse(Files.exists(work))
        names.forEach { assertEquals("new-$it", Files.readString(target.resolve(it))) }
    }

    @Test fun malformedTaskIsQuarantinedAfterCommit() {
        recoverCommitted("{")
        assertFalse(Files.exists(taskFile))
        assertTrue(Files.exists(zip))
        val retained = Files.list(config).use { files ->
            files.filter { it.fileName.toString().startsWith("archive_task.json.invalid-") }.findFirst().get()
        }
        assertEquals("{", Files.readString(retained))
    }

    @Test fun invalidZipPathCannotBlockCommittedInstall() {
        recoverCommitted(ArchiveTaskCodec.toJson(ArchiveTask(id = 42, tempPath = "bad\u0000.zip")))
        assertFalse(Files.exists(taskFile))
        assertTrue(Files.exists(zip))
    }

    @Test fun committedCleanupLeavesUnrelatedTaskAlone() {
        val other = ArchiveTaskCodec.toJson(ArchiveTask(id = 43, tempPath = zip.toString()))
        recoverCommitted(other)
        assertEquals(other, Files.readString(taskFile))
        assertTrue(Files.exists(zip))
    }

    @Test fun committedCleanupIgnoresPathsOutsideArchiveTemp() {
        val outside = Files.writeString(config.resolve("42-42.zip"), "mine")
        recoverCommitted(ArchiveTaskCodec.toJson(ArchiveTask(id = 42, tempPath = outside.toString())))
        assertEquals("mine", Files.readString(outside))
        assertFalse(Files.exists(taskFile))
    }

    @Test fun committedCleanupNormalizesConfigPath() {
        recoverCommitted(Files.readString(taskFile))
        assertFalse(Files.exists(taskFile))
        assertFalse(Files.exists(zip))
    }

    @Test fun taskReadFailureStillPreservesJournalForRetry() {
        replace(2)
        advance(InstallPhase.COMMITTED)
        Files.delete(taskFile)
        Files.createDirectory(taskFile)
        SqliteRepositories(database).use { repos ->
            assertThrows(IOException::class.java) { recoverArchiveInstall(repos) }
            assertEquals(InstallPhase.COMMITTED, repos.pendingInstall()?.phase)
            assertTrue(Files.exists(entry.backup))
            Files.delete(taskFile)
            recoverArchiveInstall(repos)
            assertNull(repos.pendingInstall())
        }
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
