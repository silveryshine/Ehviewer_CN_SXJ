package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import com.hippo.ehviewer.desktop.platform.SqliteCookieStore
import com.hippo.ehviewer.desktop.platform.initializeResource
import com.hippo.ehviewer.spider.DownloadEngine
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.sql.DriverManager
import java.sql.SQLException
import java.util.concurrent.TimeUnit

class ResourceInitializationTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun failedEngineIsStoppedAndRetryPublishesOnlyTheSuccessfulInstance() {
        val root = tmp.root.toPath()
        DesktopPlatform(root.resolve("config"), root.resolve("download")).use { platform ->
            val attempts = mutableListOf<DownloadEngine>()
            val downloads = DesktopDownloads(platform) {
                attempts.add(it)
                if (attempts.size == 1) throw IOException("resume failed")
                it.resumePending()
            }
            try {
                assertThrows(IOException::class.java) { downloads.get() }
                assertTrue(attempts.single().awaitTermination(5, TimeUnit.SECONDS))
                val retry = downloads.get()
                assertSame(retry, downloads.get())
                assertSame(retry, attempts[1])
                assertEquals(2, attempts.size)
            } finally {
                downloads.close()
            }
        }
    }

    @Test fun failedSchemaMigrationReleasesDatabaseForMoveAndRetry() {
        val file = tmp.root.toPath().resolve("cookies.db")
        DriverManager.getConnection("jdbc:sqlite:$file").use { db ->
            db.createStatement().use { it.execute("CREATE VIEW cookies AS SELECT 1 AS value") }
        }
        assertThrows(SQLException::class.java) { SqliteCookieStore(file).close() }
        Files.move(file, file.resolveSibling("old.db"))
        SqliteCookieStore(file).use { assertNull(it.get("example", "name")) }
    }

    @Test fun cleanupFailureDoesNotMaskStartupError() {
        val resource = AutoCloseable { throw IOException("close") }
        val error = assertThrows(IllegalStateException::class.java) {
            resource.initializeResource { error("init") }
        }
        assertEquals("init", error.message)
        assertEquals("close", error.suppressed.single().message)
    }
}
