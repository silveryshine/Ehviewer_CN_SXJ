package com.hippo.ehviewer.desktop

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.Closeable
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * 本地归档读取：ZIP 用 JDK，7z 用 Apache Commons Compress（纯 Java）。
 */
interface ArchiveHandle : Closeable {
    fun entries(): List<String>
    fun read(name: String): ByteArray
}

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp")

internal fun isImageEntry(name: String): Boolean {
    val path = name.replace('\\', '/')
    if (path.startsWith("__MACOSX/") || path.substringAfterLast('/').startsWith(".")) {
        return false
    }
    return name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS
}

class ZipArchiveHandle(path: Path) : ArchiveHandle {

    private val zip = ZipFile(path.toFile())

    override fun entries(): List<String> =
        zip.entries().asSequence()
            .filter { !it.isDirectory }
            .map { it.name }
            .filter(::isImageEntry)
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
            .toList()

    override fun read(name: String): ByteArray {
        val entry = zip.getEntry(name) ?: throw IllegalStateException("归档条目不存在：$name")
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    override fun close() {
        zip.close()
    }
}

class SevenZipArchiveHandle(path: Path) : ArchiveHandle {

    private val seven = SevenZFile.builder().setFile(path.toFile()).get()
    private val entryMap = seven.entries
        .filter { !it.isDirectory }
        .filter { isImageEntry(it.name) }
        .associateBy { it.name }
    private val entryNames = entryMap.keys.sortedWith(String.CASE_INSENSITIVE_ORDER)

    override fun entries(): List<String> = entryNames

    override fun read(name: String): ByteArray {
        val entry = entryMap[name] ?: throw IllegalStateException("归档条目不存在：$name")
        return seven.getInputStream(entry).use { it.readBytes() }
    }

    override fun close() {
        seven.close()
    }
}
