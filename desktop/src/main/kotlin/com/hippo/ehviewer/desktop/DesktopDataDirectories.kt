package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.desktop.platform.writeAtomically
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

/** Same as [isWritableDirectory], but also verifies that files can be deleted. */
internal fun isStrictWritableDirectory(path: Path): Boolean {
    return try {
        Files.createDirectories(path)
        if (!Files.isDirectory(path)) return false
        val probe = Files.createTempFile(path, ".ehviewer-data-probe-", ".tmp")
        Files.delete(probe)
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

/**
 * Returns the application directory (the directory containing EhViewer.exe)
 * when the Compose or jpackage launcher has exposed the install location.
 */
internal fun portableDesktopInstallRoot(): Path? {
    val resourcesDir = System.getProperty("compose.application.resources.dir")
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { Paths.get(it).toAbsolutePath().normalize() }.getOrNull() }
    if (resourcesDir != null) {
        val appDir = resourcesDir.parent
        val installDir = appDir?.parent ?: appDir
        if (installDir != null) return installDir
    }
    val appPath = System.getProperty("jpackage.app-path")
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { Paths.get(it).toAbsolutePath().normalize() }.getOrNull() }
    return appPath?.parent
}

/**
 * Returns the application's portable data directory when the Compose or
 * jpackage launcher has exposed the install location.
 */
internal fun portableDesktopDataRoot(): Path? = portableDesktopInstallRoot()?.resolve("data")

private const val DATA_DIRECTORY_FILE = "data-dir.txt"

private fun desktopDataDirectoryPointerFile(): Path? =
    portableDesktopInstallRoot()?.resolve(DATA_DIRECTORY_FILE)

/** Reads the `data-dir.txt` file written by the Settings page, if present. */
internal fun readConfiguredDesktopDataDirectory(): Path? {
    val pointer = desktopDataDirectoryPointerFile() ?: return null
    if (!Files.isRegularFile(pointer)) return null
    return try {
        val firstLine = Files.readAllLines(pointer)
            .map { it.trim().trimStart('\uFEFF') }
            .firstOrNull { it.isNotBlank() } ?: return null
        Paths.get(firstLine).toAbsolutePath().normalize()
    } catch (_: Exception) {
        null
    }
}

internal fun saveConfiguredDesktopDataDirectory(directory: Path): Path {
    val pointer = desktopDataDirectoryPointerFile()
        ?: throw IOException("Cannot locate the application directory for $DATA_DIRECTORY_FILE")
    writeAtomically(pointer) { it.write((directory.toAbsolutePath().normalize().toString() + "\n").toByteArray()) }
    return pointer
}

/** Parses `--data-dir=PATH` and `--data-dir PATH` from the application arguments. */
internal fun parseDataDirectoryArgument(args: Array<String>): Path? {
    for (index in args.indices) {
        val arg = args[index]
        val value = when {
            arg.startsWith("--data-dir=") -> arg.substringAfter('=')
            arg == "--data-dir" && index + 1 < args.size -> args[index + 1]
            else -> null
        }
        if (!value.isNullOrBlank()) {
            return runCatching { Paths.get(value).toAbsolutePath().normalize() }.getOrNull()
        }
    }
    return null
}

/**
 * Data-directory override priority:
 * 1. `--data-dir`
 * 2. `EHV_DATA_DIR`
 * 3. `data-dir.txt` written by the Settings page
 */
internal fun configuredDesktopDataDirectory(
    args: Array<String>,
    env: Map<String, String> = System.getenv(),
): Path? {
    parseDataDirectoryArgument(args)?.let { return it }
    env["EHV_DATA_DIR"]?.trim()?.takeIf { it.isNotEmpty() }?.let { value ->
        runCatching { Paths.get(value).toAbsolutePath().normalize() }.getOrNull()?.let { return it }
    }
    return readConfiguredDesktopDataDirectory()
}
