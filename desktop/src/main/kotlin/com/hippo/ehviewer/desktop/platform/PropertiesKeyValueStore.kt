package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.core.platform.KeyValueStore
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

/**
 * 基于 java.util.Properties 的设置存储。文件很小，每次写入直接落盘，保证异常退出不丢配置。
 */
class PropertiesKeyValueStore(private val file: Path) : KeyValueStore {

    private val properties = Properties()

    init {
        if (Files.exists(file)) {
            Files.newInputStream(file).use { properties.load(it) }
        }
    }

    @Synchronized
    private fun persist() {
        file.parent?.let { Files.createDirectories(it) }
        Files.newOutputStream(file).use { properties.store(it, "EhViewer settings") }
    }

    @Synchronized
    override fun getString(key: String, def: String?): String? = properties.getProperty(key, def)

    @Synchronized
    override fun putString(key: String, value: String?) {
        if (value == null) properties.remove(key) else properties.setProperty(key, value)
        persist()
    }

    @Synchronized
    override fun getInt(key: String, def: Int): Int = properties.getProperty(key)?.toIntOrNull() ?: def

    @Synchronized
    override fun putInt(key: String, value: Int) {
        properties.setProperty(key, value.toString()); persist()
    }

    @Synchronized
    override fun getLong(key: String, def: Long): Long = properties.getProperty(key)?.toLongOrNull() ?: def

    @Synchronized
    override fun putLong(key: String, value: Long) {
        properties.setProperty(key, value.toString()); persist()
    }

    @Synchronized
    override fun getBoolean(key: String, def: Boolean): Boolean =
        properties.getProperty(key)?.toBooleanStrictOrNull() ?: def

    @Synchronized
    override fun putBoolean(key: String, value: Boolean) {
        properties.setProperty(key, value.toString()); persist()
    }

    @Synchronized
    override fun remove(key: String) {
        properties.remove(key); persist()
    }
}
