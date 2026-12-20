package com.hippo.ehviewer.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Path
import java.nio.file.Paths

class DesktopDataDirectoriesTest {
    private val preferredConfig: Path = Paths.get("C:/Users/test/AppData/Roaming/EhViewer")
    private val preferredDownload: Path = Paths.get("C:/Users/test/EhViewer/download")
    private val portableRoot: Path = Paths.get("D:/Portable/EhViewer/data")
    private val tempRoot: Path = Paths.get("C:/Temp/EhViewer")

    @Test
    fun prefersStandardDirectoriesWhenWritable() {
        val result = selectDesktopDataDirectories(
            preferredConfig = preferredConfig,
            preferredDownload = preferredDownload,
            portableRoot = portableRoot,
            tempRoot = tempRoot,
            isWritable = { true },
        )

        assertEquals(preferredConfig, result.configRoot)
        assertEquals(preferredDownload, result.downloadRoot)
    }

    @Test
    fun usesPortableDirectoryWhenStandardConfigDirectoryIsDenied() {
        val result = selectDesktopDataDirectories(
            preferredConfig = preferredConfig,
            preferredDownload = preferredDownload,
            portableRoot = portableRoot,
            tempRoot = tempRoot,
            isWritable = { it == portableRoot || it == portableRoot.resolve("download") },
        )

        assertEquals(portableRoot, result.configRoot)
        assertEquals(portableRoot.resolve("download"), result.downloadRoot)
    }

    @Test
    fun keepsStandardConfigAndFallsBackOnlyForDeniedDownloadDirectory() {
        val portableDownload = portableRoot.resolve("download")
        val result = selectDesktopDataDirectories(
            preferredConfig = preferredConfig,
            preferredDownload = preferredDownload,
            portableRoot = portableRoot,
            tempRoot = tempRoot,
            isWritable = { it == preferredConfig || it == portableDownload },
        )

        assertEquals(preferredConfig, result.configRoot)
        assertEquals(portableDownload, result.downloadRoot)
    }

    @Test
    fun fallsBackToTempDirectoryWhenPortableLocationIsUnavailable() {
        val result = selectDesktopDataDirectories(
            preferredConfig = preferredConfig,
            preferredDownload = preferredDownload,
            portableRoot = null,
            tempRoot = tempRoot,
            isWritable = { it == tempRoot || it == tempRoot.resolve("download") },
        )

        assertEquals(tempRoot, result.configRoot)
        assertEquals(tempRoot.resolve("download"), result.downloadRoot)
    }

    @Test
    fun parsesBothDataDirectoryArgumentForms() {
        val expected = Paths.get("D:/EhViewerData").toAbsolutePath().normalize()
        assertEquals(expected, parseDataDirectoryArgument(arrayOf("--data-dir=D:/EhViewerData")))
        assertEquals(expected, parseDataDirectoryArgument(arrayOf("--data-dir", "D:/EhViewerData")))
        assertNull(parseDataDirectoryArgument(arrayOf("--data-dir")))
        assertNull(parseDataDirectoryArgument(arrayOf("--data-dir=")))
    }

    @Test
    fun commandLineDataDirectoryOverridesEnvironmentVariable() {
        val expected = Paths.get("D:/ArgData").toAbsolutePath().normalize()
        assertEquals(
            expected,
            configuredDesktopDataDirectory(
                arrayOf("--data-dir=D:/ArgData"),
                mapOf("EHV_DATA_DIR" to "D:/EnvData"),
            ),
        )
    }

    @Test
    fun environmentDataDirectoryIsUsedWhenNoArgumentIsPresent() {
        val expected = Paths.get("D:/EnvData").toAbsolutePath().normalize()
        assertEquals(
            expected,
            configuredDesktopDataDirectory(emptyArray(), mapOf("EHV_DATA_DIR" to "D:/EnvData")),
        )
    }
}
