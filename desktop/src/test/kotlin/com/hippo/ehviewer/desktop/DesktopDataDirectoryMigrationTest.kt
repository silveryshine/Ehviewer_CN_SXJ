package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import com.hippo.ehviewer.desktop.platform.SqliteCookieStore
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

class DesktopDataDirectoryMigrationTest {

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
