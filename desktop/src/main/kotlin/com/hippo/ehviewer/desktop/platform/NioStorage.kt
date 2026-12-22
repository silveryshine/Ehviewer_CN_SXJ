package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.core.platform.Storage
import com.hippo.ehviewer.core.platform.StorageRef
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.function.BooleanSupplier

class NioStorageRef(val path: Path) : StorageRef {

    override fun name(): String = path.fileName?.toString() ?: path.toString()

    override fun exists(): Boolean = Files.exists(path)

    override fun isDirectory(): Boolean = Files.isDirectory(path)

    override fun size(): Long = try {
        Files.size(path)
    } catch (e: IOException) {
        0L
    }

    override fun child(name: String): StorageRef = NioStorageRef(path.resolve(name))

    override fun children(): Array<StorageRef> =
        if (!Files.isDirectory(path)) emptyArray()
        else Files.list(path).use { stream ->
            stream.map { NioStorageRef(it) }.toArray { size -> arrayOfNulls<StorageRef>(size) }
        }

    override fun openInputStream(): InputStream = Files.newInputStream(path)

    override fun isCompleteImage(): Boolean = PageImages.complete(path)

    override fun writeImageAtomically(data: ByteArray, cancelled: BooleanSupplier, commit: StorageRef.ImageCommit) =
        PageImages.publish(path, data, cancelled, commit)

    override fun writeMetadataAtomically(writer: StorageRef.MetadataWriter) =
        writeAtomically(path, write = writer::write)

    override fun openOutputStream(): OutputStream {
        path.parent?.let { Files.createDirectories(it) }
        return Files.newOutputStream(path)
    }

    override fun delete(): Boolean = try {
        Files.deleteIfExists(path)
    } catch (e: IOException) {
        false
    }
}

class NioStorage(val downloadDirectory: Path) : Storage {

    override fun resolve(path: String): StorageRef = NioStorageRef(Paths.get(path))

    override fun downloadDir(): StorageRef = NioStorageRef(downloadDirectory)

    // Leave space for the replacement workspace, page number and unique .part suffix.
    override fun galleryNameLimit(): Int =
        (259 - downloadDirectory.toAbsolutePath().normalize().toString().length - 100).coerceIn(21, 120)

    override fun ensureDirectory(dir: StorageRef): Boolean {
        val path = (dir as? NioStorageRef)?.path ?: return false
        return try {
            Files.createDirectories(path)
            Files.isDirectory(path)
        } catch (e: IOException) {
            false
        }
    }
}
