package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.core.platform.KeyValueStore
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Properties

// Fail closed if the filesystem cannot replace atomically. Never truncate the live file.
internal fun writeAtomically(
    file: Path,
    open: (Path) -> OutputStream = { Files.newOutputStream(it) },
    write: (OutputStream) -> Unit,
) {
    val target = file.toAbsolutePath()
    Files.createDirectories(target.parent)
    val temp = Files.createTempFile(target.parent, ".${target.fileName}-", ".tmp")
    try {
        open(temp).use(write)
        Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
    } catch (failure: Throwable) {
        runCatching { Files.deleteIfExists(temp) }.exceptionOrNull()?.let(failure::addSuppressed)
        throw failure
    }
}

class PropertiesKeyValueStore(private val file: Path) : KeyValueStore {
    private var properties = Properties()

    init {
        if (!Files.notExists(file, NOFOLLOW_LINKS)) {
            Files.newInputStream(file).use { properties.load(it) }
        }
    }

    @Synchronized
    override fun getString(key: String, def: String?): String? = properties.getProperty(key, def)

    @Synchronized
    override fun putString(key: String, value: String?) {
        val next = Properties().apply { putAll(properties) }
        if (value == null) next.remove(key) else next.setProperty(key, value)
        writeAtomically(file) { next.store(it, "EhViewer settings") }
        properties = next
    }

    override fun getInt(key: String, def: Int): Int = getString(key, null)?.toIntOrNull() ?: def
    override fun putInt(key: String, value: Int) = putString(key, value.toString())
    override fun getLong(key: String, def: Long): Long = getString(key, null)?.toLongOrNull() ?: def
    override fun putLong(key: String, value: Long) = putString(key, value.toString())
    override fun getBoolean(key: String, def: Boolean): Boolean = getString(key, null)?.toBooleanStrictOrNull() ?: def
    override fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())
    override fun remove(key: String) = putString(key, null)
}
