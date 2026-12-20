package com.hippo.ehviewer.desktop

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

internal data class DesktopDataDirectories(
    val configRoot: Path,
    val downloadRoot: Path,
)

/**
 * Selects writable data and download directories.
 *
 * The standard per-user locations remain the first choice. Some restricted
 * Windows environments deny writes there, so fall back to a portable `data`
 * directory next to the application (and finally the system temp directory).
 */
internal fun selectDesktopDataDirectories(
    preferredConfig: Path,
    preferredDownload: Path,
    portableRoot: Path?,
    tempRoot: Path,
    isWritable: (Path) -> Boolean,
): DesktopDataDirectories {
    val configCandidates = listOfNotNull(preferredConfig, portableRoot, tempRoot).distinct()
    val configRoot = configCandidates.firstOrNull(isWritable)
        ?: throw IOException("No writable data directory. Tried: ${configCandidates.joinToString()}")

    val downloadCandidates = buildList {
        if (configRoot == preferredConfig) {
            add(preferredDownload)
        } else {
            add(configRoot.resolve("download"))
        }
        if (portableRoot != null) add(portableRoot.resolve("download"))
        add(tempRoot.resolve("download"))
        add(preferredDownload)
    }.distinct()
    val downloadRoot = downloadCandidates.firstOrNull(isWritable)
        ?: throw IOException("No writable download directory. Tried: ${downloadCandidates.joinToString()}")

    return DesktopDataDirectories(configRoot, downloadRoot)
}

internal fun isWritableDirectory(path: Path): Boolean {
    return try {
        Files.createDirectories(path)
        if (!Files.isDirectory(path)) return false
        val probe = Files.createTempFile(path, ".ehviewer-write-probe-", ".tmp")
        try {
            Files.deleteIfExists(probe)
        } catch (_: IOException) {
            // The directory itself is writable; a leftover probe is harmless.
        }
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

/**
 * Returns the application's portable data directory when the Compose or
 * jpackage launcher has exposed the install location.
 */
internal fun portableDesktopDataRoot(): Path? {
    val resourcesDir = System.getProperty("compose.application.resources.dir")
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { Paths.get(it).toAbsolutePath().normalize() }.getOrNull() }
    if (resourcesDir != null) {
        val appDir = resourcesDir.parent
        val installDir = appDir?.parent ?: appDir
        if (installDir != null) return installDir.resolve("data")
    }
    val appPath = System.getProperty("jpackage.app-path")
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { Paths.get(it).toAbsolutePath().normalize() }.getOrNull() }
    return appPath?.parent?.resolve("data")
}
