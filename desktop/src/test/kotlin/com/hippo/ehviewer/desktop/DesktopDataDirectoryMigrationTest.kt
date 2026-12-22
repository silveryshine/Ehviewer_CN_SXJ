package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.desktop.archive.ArchiveTask
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStore
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import com.hippo.ehviewer.desktop.platform.SqliteCookieStore
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

class DesktopDataDirectoryMigrationTest {
    @get:Rule val temp = TemporaryFolder()

    private fun fixture(test: (DesktopPlatform, Path) -> Unit) {
        val root = temp.root.toPath()
        val previous = System.getProperty("compose.application.resources.dir")
        System.setProperty("compose.application.resources.dir", root.resolve("app/resources").toString())
        try {
            DesktopPlatform(root.resolve("source"), root.resolve("A")).use { platform ->
                saveConfiguredDesktopDataDirectory(platform.configDirectory)
                test(platform, root.resolve("target"))
            }
        } finally {
            restoreProperty(previous)
        }
    }

    @Test fun retryAfterEachCopyPublishAndPointerFailure() = fixture { platform, target ->
        val tags = Files.createDirectories(platform.configDirectory.resolve("tag-translations/extra"))
        Files.writeString(tags.resolve("zh"), "标签")
        platform.cookies().put("e-hentai.org", "name", "value")
        platform.settings().putInt("progress", 13)
        platform.repositories.downloads().upsert(DownloadInfo(71))
        val parts = listOf("ehviewer.db", "cookies.db", "settings.properties", "tag-translations")
        val steps = parts + parts.map { "published:$it" } + "pointer"
        for ((index, step) in steps.withIndex()) {
            val dest = target.resolve("场景 $index")
            saveConfiguredDesktopDataDirectory(platform.configDirectory)
            val failure = assertThrows(IllegalStateException::class.java) {
                switchDesktopDataDirectory(platform, dest) { if (it == step) error(step) }
            }
            assertEquals(step, failure.message)
            assertEquals(platform.configDirectory, readConfiguredDesktopDataDirectory())
            assertEquals(71L, platform.repositories.downloads().get(71)!!.gid)
            switchDesktopDataDirectory(platform, dest)
            assertEquals(dest, readConfiguredDesktopDataDirectory())
            assertEquals("标签", Files.readString(dest.resolve("tag-translations/extra/zh")))
            assertFalse(Files.exists(dest.resolve(".ehviewer-migration")))
            DesktopPlatform(dest, dest.resolve("unused")).use { reopened ->
                assertEquals(13, reopened.settings().getInt("progress", 0))
                assertEquals(71L, reopened.repositories.downloads().get(71)!!.gid)
                assertEquals(platform.currentDownloadDirectory(), reopened.currentDownloadDirectory())
                assertEquals("value", reopened.cookies().get("e-hentai.org", "name"))
            }
        }
    }

    @Test fun conflictDuringRetryDoesNotOverwriteForeignDatabase() = fixture { platform, target ->
        assertThrows(IllegalStateException::class.java) {
            switchDesktopDataDirectory(platform, target) { if (it == "published:cookies.db") error("stop") }
        }
        val foreign = Files.writeString(target.resolve("ehviewer.db"), "keep")
        assertThrows(IllegalStateException::class.java) { switchDesktopDataDirectory(platform, target) }
        assertEquals("keep", Files.readString(foreign))
        assertEquals(platform.configDirectory, readConfiguredDesktopDataDirectory())
    }

    @Test fun pointerFailureRestoresLiveAndPersistedSetting() = fixture { platform, target ->
        val old = platform.currentDownloadDirectory()
        platform.settings().putString(DesktopPlatform.KEY_DOWNLOAD_DIR, old.toString())
        assertThrows(IllegalStateException::class.java) {
            switchDesktopDataDirectory(platform, platform.configDirectory, target) {
                if (it == "pointer") error("cannot write pointer")
            }
        }
        platform.settings().putInt("progress", 18)
        assertEquals(old, readTargetDownloadDirectory(platform.configDirectory))
    }

    @Test fun archiveCannotStartDuringCopyAndCanStartAfterFailure() = fixture { platform, target ->
        val store = ArchiveTaskStore(platform.configDirectory)
        val task = ArchiveTask(id = 5, gid = 6)
        assertThrows(IllegalStateException::class.java) {
            switchDesktopDataDirectory(platform, target) {
                if (it == "cookies.db") {
                    assertTrue(store.save(task).isFailure)
                    error("interrupted")
                }
            }
        }
        assertTrue(store.save(task).isSuccess)
    }

    @Test fun sameDirectoryKeepsNextLaunchPathAcrossOtherWrites() = fixture { platform, target ->
        val old = platform.currentDownloadDirectory()
        switchDesktopDataDirectory(platform, platform.configDirectory, target)
        platform.settings().putInt("progress", 17)
        assertEquals(old, platform.currentDownloadDirectory())
        assertEquals(target, readTargetDownloadDirectory(platform.configDirectory))
        assertEquals(17, platform.settings().getInt("progress", 0))
    }

    @Test fun archiveRecordBlocksMigrationAndLiveSwitch() = fixture { platform, target ->
        val task = Files.writeString(platform.configDirectory.resolve("archive_task.json"), """{"status":"PAUSED"}""")
        assertThrows(IllegalStateException::class.java) { switchDesktopDataDirectory(platform, target) }
        assertThrows(IllegalStateException::class.java) { platform.updateDownloadDirectory(target) }
        assertEquals(platform.configDirectory, readConfiguredDesktopDataDirectory())
        assertFalse(Files.exists(target.resolve("ehviewer.db")))
        assertTrue(Files.exists(task))
    }

    @Test fun interruptedCopyCannotMasqueradeAsExistingDatabase() = fixture { platform, target ->
        val tags = Files.createDirectories(platform.configDirectory.resolve("tag-translations"))
        Files.writeString(tags.resolve("zh"), "标签")
        platform.cookies().put("e-hentai.org", "name", "value")
        Files.createDirectories(target.resolve("cookies.db/occupied"))
        assertThrows(Exception::class.java) { switchDesktopDataDirectory(platform, target) }
        assertFalse(Files.exists(target.resolve("ehviewer.db")))
        assertEquals(platform.configDirectory, readConfiguredDesktopDataDirectory())
        Files.delete(target.resolve("cookies.db/occupied"))
        Files.delete(target.resolve("cookies.db"))
        switchDesktopDataDirectory(platform, target)
        assertEquals("标签", Files.readString(target.resolve("tag-translations/zh")))
        SqliteCookieStore(target.resolve("cookies.db")).use { assertEquals("value", it.get("e-hentai.org", "name")) }
    }

    @Test
    fun copiesDatabaseCookiesAndSavesPointerToNewDirectory() {
        val sandbox = Files.createTempDirectory("ehviewer-data-migration-")
        val oldProperty = System.getProperty("compose.application.resources.dir")
        val installRoot = sandbox.resolve("install")
        val oldRoot = sandbox.resolve("old-data")
        val newRoot = sandbox.resolve("new-data")
        System.setProperty(
            "compose.application.resources.dir",
            installRoot.resolve("app/resources").toString(),
        )
        val platform = DesktopPlatform(oldRoot, oldRoot.resolve("download"))
        try {
            platform.repositories.downloads().upsert(
                DownloadInfo(42L).apply {
                    title = "migration check"
                    time = 123L
                }
            )
            platform.cookies().put("e-hentai.org", "ipb_member_id", "12345")

            switchDesktopDataDirectory(platform, newRoot)

            assertTrue(Files.exists(newRoot.resolve("ehviewer.db")))
            assertTrue(Files.exists(newRoot.resolve("cookies.db")))
            assertEquals(newRoot.toAbsolutePath().normalize(), readConfiguredDesktopDataDirectory())
            assertEquals(
                oldRoot.resolve("download").toAbsolutePath().normalize(),
                readTargetDownloadDirectory(newRoot),
            )

            val migrated = SqliteRepositories(newRoot.resolve("ehviewer.db"))
            try {
                assertEquals("migration check", migrated.downloads().get(42L)?.title)
            } finally {
                migrated.close()
            }
            val migratedCookies = SqliteCookieStore(newRoot.resolve("cookies.db"))
            try {
                assertEquals("12345", migratedCookies.get("e-hentai.org", "ipb_member_id"))
            } finally {
                migratedCookies.close()
            }
        } finally {
            platform.close()
            restoreProperty(oldProperty)
            deleteTree(sandbox)
        }
    }

    @Test
    fun usesExistingDesktopDatabaseWithoutOverwritingIt() {
        val sandbox = Files.createTempDirectory("ehviewer-data-existing-")
        val oldProperty = System.getProperty("compose.application.resources.dir")
        val installRoot = sandbox.resolve("install")
        val oldRoot = sandbox.resolve("old-data")
        val existingRoot = sandbox.resolve("existing-data")
        System.setProperty(
            "compose.application.resources.dir",
            installRoot.resolve("app/resources").toString(),
        )
        Files.createDirectories(existingRoot)
        Files.writeString(
            existingRoot.resolve("settings.properties"),
            "download_location=" + Path.of("D:/OldTargetDownload").toAbsolutePath().normalize() + "\n",
        )
        SqliteRepositories(existingRoot.resolve("ehviewer.db")).use { existing ->
            existing.downloads().upsert(
                DownloadInfo(7L).apply {
                    title = "existing data"
                    time = 1L
                }
            )
        }
        val platform = DesktopPlatform(oldRoot, oldRoot.resolve("download"))
        try {
            switchDesktopDataDirectory(platform, existingRoot)

            val readBack = SqliteRepositories(existingRoot.resolve("ehviewer.db"))
            try {
                assertEquals("existing data", readBack.downloads().get(7L)?.title)
            } finally {
                readBack.close()
            }
            assertEquals(
                existingRoot.toAbsolutePath().normalize(),
                readConfiguredDesktopDataDirectory(),
            )
            assertEquals(
                "existing target download_location must be replaced by the current download directory",
                oldRoot.resolve("download").toAbsolutePath().normalize(),
                readTargetDownloadDirectory(existingRoot),
            )
        } finally {
            platform.close()
            restoreProperty(oldProperty)
            deleteTree(sandbox)
        }
    }

    @Test
    fun explicitNewDownloadDirectoryIsSavedToTargetSettings() {
        val sandbox = Files.createTempDirectory("ehviewer-data-new-download-")
        val oldProperty = System.getProperty("compose.application.resources.dir")
        val installRoot = sandbox.resolve("install")
        val oldRoot = sandbox.resolve("old-data")
        val newRoot = sandbox.resolve("new-data")
        val newDownload = sandbox.resolve("new-download")
        System.setProperty(
            "compose.application.resources.dir",
            installRoot.resolve("app/resources").toString(),
        )
        val platform = DesktopPlatform(oldRoot, oldRoot.resolve("download"))
        try {
            switchDesktopDataDirectory(platform, newRoot, newDownload)

            assertEquals(
                newDownload.toAbsolutePath().normalize(),
                readTargetDownloadDirectory(newRoot),
            )
            assertEquals(newRoot.toAbsolutePath().normalize(), readConfiguredDesktopDataDirectory())
        } finally {
            platform.close()
            restoreProperty(oldProperty)
            deleteTree(sandbox)
        }
    }

    private fun restoreProperty(previous: String?) {
        if (previous == null) {
            System.clearProperty("compose.application.resources.dir")
        } else {
            System.setProperty("compose.application.resources.dir", previous)
        }
    }

    private fun deleteTree(root: Path) {
        Files.walk(root).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
}
