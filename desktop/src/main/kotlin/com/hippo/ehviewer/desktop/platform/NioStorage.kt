package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.core.platform.Storage
import com.hippo.ehviewer.core.platform.StorageRef
import com.hippo.ehviewer.spider.SpiderDen
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.util.function.BooleanSupplier

class NioStorageRef(private val raw: Path, private val guard: (() -> Unit)? = null) : StorageRef {
    val path: Path get() {
        guard?.invoke()
        return raw
    }

    internal fun deleteGallery() = deleteCheckedTree(path, checkNotNull(guard))

    // Only expose guarded references or immutable results outside this class.
    private fun <T> inspectFiles(
        missing: T,
        inspect: (Path, List<Pair<Path, BasicFileAttributes>>) -> T,
    ): T {
        val dir = path
        if (Files.notExists(dir, NOFOLLOW_LINKS)) return missing
        val real = dir.toRealPath()
        val files = Files.list(dir).use { stream ->
            stream.sorted().iterator().asSequence().mapNotNull { file ->
                val attrs = checkChild(dir, file, null, real)
                if (attrs.isDirectory) null else file to attrs
            }.toList()
        }
        val result = inspect(real, files)
        guard?.invoke()
        return result
    }

    internal fun regularFiles(): List<StorageRef> = inspectFiles(emptyList()) { _, files ->
        files.map { (file, _) -> child(file.fileName.toString()) }
    }

    internal fun scanImages(
        pageIndex: (String) -> Int?,
        verifyImages: Boolean,
        reuse: (String) -> Set<Int>?,
    ): Pair<String, Set<Int>> = inspectFiles("missing|$raw" to emptySet()) { real, files ->
        val pages = ArrayList<Pair<Path, Int>>()
        val fingerprint = buildString {
            append("dir|").append(real).append('|')
            for ((file, attrs) in files) {
                val name = file.fileName.toString()
                append(name).append(':').append(attrs.size()).append(':')
                    .append(attrs.lastModifiedTime().toMillis()).append(';')
                pageIndex(name)?.let { pages.add(file to it) }
            }
        }
        val selected = if (!verifyImages) pages.mapTo(HashSet()) { it.second }
        else reuse(fingerprint) ?: pages.mapNotNullTo(HashSet()) { (file, index) ->
            // The directory or an entry could have changed since enumeration.
            checkChild(raw, file, false, real)
            index.takeIf { PageImages.complete(file) }
        }
        fingerprint to selected
    }

    override fun name(): String = raw.fileName?.toString() ?: raw.toString()

    override fun exists(): Boolean = Files.exists(path)

    override fun isDirectory(): Boolean = Files.isDirectory(path)

    override fun size(): Long = try {
        Files.size(path)
    } catch (e: IOException) {
        0L
    }

    override fun child(name: String): StorageRef {
        val child = raw.resolve(name)
        if (guard == null) return NioStorageRef(child)
        check(child.parent == raw && child.fileName.toString() == name && child.normalize() == child)
        return NioStorageRef(child) {
            guard.invoke()
            if (!Files.notExists(child, NOFOLLOW_LINKS)) {
                checkChild(raw, child, null)
            }
        }
    }

    override fun children(): Array<StorageRef> =
        if (!Files.isDirectory(path)) emptyArray()
        else Files.list(path).use { stream ->
            stream.map { child(it.fileName.toString()) }.toArray { size -> arrayOfNulls<StorageRef>(size) }
        }

    override fun openInputStream(): InputStream = Files.newInputStream(path)

    override fun isCompleteImage(): Boolean = PageImages.complete(path)

    override fun writeImageAtomically(data: ByteArray, cancelled: BooleanSupplier, commit: StorageRef.ImageCommit) =
        PageImages.publish(path, data, cancelled) { move ->
            commit.publish {
                guard?.invoke()
                move.run()
            }
        }

    override fun writeMetadataAtomically(writer: StorageRef.MetadataWriter) =
        writeAtomically(path) { stream ->
            writer.write(stream)
            guard?.invoke()
        }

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

    private val root = downloadDirectory.toAbsolutePath().normalize()
    @Volatile private var realRoot: Path? = null

    @Synchronized private fun pinnedRoot(): Path? {
        if (realRoot == null && !Files.notExists(root, NOFOLLOW_LINKS)) realRoot = root.toRealPath()
        return realRoot
    }

    override fun galleryDir(name: String, verifyOwner: Runnable): StorageRef {
        check(SpiderDen.isValidDirectoryName(name)) { "画廊目录名无效：$name" }
        val target = root.resolve(name)
        checkGalleryDirectory(root, target, realRoot ?: pinnedRoot())
        return NioStorageRef(target) {
            verifyOwner.run()
            checkGalleryDirectory(root, target, realRoot ?: pinnedRoot())
        }
    }

    // Leave space for the replacement workspace, page number and unique .part suffix.
    override fun galleryNameLimit(): Int =
        (259 - downloadDirectory.toAbsolutePath().normalize().toString().length - 100).coerceIn(21, 120)

    override fun ensureDirectory(dir: StorageRef): Boolean {
        val path = (dir as? NioStorageRef)?.path ?: return false
        return try {
            Files.createDirectories(path)
            dir.path // recheck the created directory before handing it to a writer
            Files.isDirectory(path)
        } catch (e: IOException) {
            false
        }
    }
}
