package com.hippo.ehviewer.desktop.archive

import com.hippo.ehviewer.spider.SpiderDen
import com.hippo.ehviewer.spider.DownloadEngine
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.desktop.platform.NioStorageRef
import com.hippo.ehviewer.desktop.platform.checkGalleryDirectory
import com.hippo.ehviewer.desktop.platform.PageImages
import com.hippo.ehviewer.desktop.isImageEntry
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import java.util.UUID
import org.jetbrains.skia.Image
import org.slf4j.LoggerFactory
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipFile

// SpiderDen numbers downloaded pages from 00000001. Other numeric files can be user data.
internal val pageName = Regex("""(?!00000000)[0-9]{8}\.(jpg|jpeg|png|gif|webp)""", RegexOption.IGNORE_CASE)
private val log = LoggerFactory.getLogger("ArchiveInstaller")

internal fun verifyArchiveDirectory(dir: Path) {
    try {
        Files.createDirectories(dir)
        val probe = Files.createTempFile(dir, ".eh-probe-", ".tmp")
        try {
            Files.writeString(probe, "ok")
            if (Files.readString(probe) != "ok") throw IOException("读写校验失败")
        } finally {
            Files.delete(probe)
        }
    } catch (e: IOException) {
        throw IOException("归档临时目录不可用：$dir，" + e.message, e)
    }
}

// Stage on the gallery volume. Only numbered pages belong to the installer.
internal fun installArchive(
    zip: Path,
    target: Path,
    expectedPages: Int,
    repos: SqliteRepositories,
    taskId: Long,
    root: Path,
    gid: Long,
    checkActive: () -> Unit,
    commit: (Int) -> Unit,
): Int = installPages(target, repos, taskId, root, gid, false, checkActive,
    stage = { entry -> extractPages(zip, entry.staged, expectedPages, checkActive) { entry.verify(root) } },
    commitGuard = { it.run() }, commit = commit)

internal fun pageReplacement(root: Path, repos: SqliteRepositories) =
    DownloadEngine.PageReplacement { info, directory, download, checkActive, guard ->
        val target = (directory as NioStorageRef).path.toAbsolutePath()
        installPages(target, repos, info.gid, root, info.gid, true, checkActive::run, stage = { entry ->
            val staged = entry.staged
            download.accept(NioStorageRef(staged) { entry.verify(root) })
            checkActive.run()
            entry.verify(root)
            check(info.pages > 0 && info.downloaded == info.pages) { "重下未完成，保留原画廊" }
            // Every page was decoded before atomic publication. Recheck the staged files and sequence.
            val files = Files.list(staged).use { it.sorted().toList() }
            check(files.size == info.pages)
            files.forEachIndexed { index, file ->
                checkActive.run()
                val name = file.fileName.toString()
                check(pageName.matches(name) && name.take(8).toInt() == index + 1 &&
                    Files.isRegularFile(file, NOFOLLOW_LINKS) && PageImages.complete(file)) {
                    "重下页面无效：$file"
                }
            }
            files
        }, commitGuard = guard::accept) { count ->
            repos.downloads().upsert(info)
            repos.library().get(info.gid)?.takeIf { it.sourceType == LibraryItem.SOURCE_DOWNLOAD }?.let {
                it.imageMode = info.imageMode
                it.pages = count
                it.total = count
                it.width = 0
                it.height = 0
                it.sizeBytes = -1
                repos.library().upsert(it)
            }
        }
    }

private fun installPages(
    target: Path,
    repos: SqliteRepositories,
    taskId: Long,
    root: Path,
    gid: Long,
    redownload: Boolean,
    checkActive: () -> Unit,
    stage: (ArchiveJournal) -> List<Path>,
    commitGuard: (Runnable) -> Unit,
    commit: (Int) -> Unit,
): Int {
    fun verifyOwner() {
        repos.downloads().resolveDirname(gid, target.fileName.toString())
    }
    verifyOwner()
    checkGalleryDirectory(root, target)
    Files.createDirectories(target)
    val prefix = if (redownload) ".eh-redownload-" else ".eh-archive-"
    val work = target.toAbsolutePath().normalize().resolve(prefix + UUID.randomUUID())
    val entry = ArchiveJournal(work, taskId, realRoot = root.toRealPath(), gid = gid)
    entry.verify(root)
    repos.beginInstall(entry)
    val count: Int
    try {
        Files.createDirectory(work)
        entry.verify(root)
        verifyArchiveDirectory(work)
        Files.createDirectory(entry.backup)
        Files.createDirectory(entry.staged)
        entry.verify(root)
        val pages = stage(entry)
        entry.verify(root)
        verifyOwner()
        count = pages.size
        val old = Files.list(target).use { stream ->
            stream.filter { file ->
                val name = file.fileName.toString()
                pageName.matches(name) && (!redownload || name.take(8).toInt() <= count) &&
                    Files.isRegularFile(file, NOFOLLOW_LINKS)
            }
                .toList()
        }
        entry.writePlan(old, pages)
        repos.advanceInstall(work, InstallPhase.BACKING_UP)
        for (file in old) {
            checkActive()
            entry.verify(root)
            verifyOwner()
            Files.move(file, entry.backup.resolve(file.fileName))
        }
        repos.advanceInstall(work, InstallPhase.REPLACING)
        for (file in pages) {
            checkActive()
            entry.verify(root)
            verifyOwner()
            Files.move(file, target.resolve(file.fileName))
        }
        checkActive()
        commitGuard {
            repos.inTransaction {
                entry.verify(root)
                verifyOwner()
                commit(count)
                repos.advanceInstall(work, InstallPhase.COMMITTED)
            }
        }
    } catch (failure: Throwable) {
        try {
            recoverArchiveInstall(repos, root)
        } catch (recovery: Exception) {
            recovery.addSuppressed(failure)
            throw recovery
        }
        throw failure
    }
    // A cleanup error after commit must never trigger rollback.
    try {
        recoverArchiveInstall(repos, root)
    } catch (e: IOException) {
        log.warn("归档已提交，下次启动将重试清理 $work", e)
    }
    return count
}

private fun extractPages(
    zip: Path, work: Path, expected: Int, checkActive: () -> Unit, verifyStage: () -> Unit,
): List<Path> =
    ZipFile(zip.toFile()).use { archive ->
        val entries = archive.entries().asSequence().filter {
            !it.isDirectory && !it.name.contains("..") && isImageEntry(it.name)
        }.toList()
        require(entries.isNotEmpty()) { "归档里没有图片" }
        require(expected <= 0 || entries.size == expected) {
            "归档页数不符，预计 $expected 页，实际 ${entries.size} 页"
        }
        val required = entries.fold(0L) { sum, entry ->
            require(entry.size >= 0) { "归档图片大小未知：${entry.name}" }
            Math.addExact(sum, entry.size)
        }
        if (required > Files.getFileStore(work).usableSpace) throw IOException("解压空间不足：$work")
        val buffer = ByteArray(64 * 1024)
        entries.mapIndexed { index, entry ->
            checkActive()
            verifyStage()
            val ext = "." + entry.name.substringAfterLast('.').lowercase()
            val file = work.resolve(SpiderDen.generateImageFilename(index, ext))
            val crc = CRC32()
            CheckedInputStream(archive.getInputStream(entry), crc).use { input ->
                Files.newOutputStream(file, java.nio.file.StandardOpenOption.CREATE_NEW).use { out ->
                    copyArchivePage(input, out, buffer, entry.size, checkActive)
                }
            }
            if (Files.size(file) != entry.size || crc.value != entry.crc) {
                throw IOException("归档图片校验失败：${entry.name}")
            }
            Image.makeFromEncoded(Files.readAllBytes(file)).close()
            file
        }
    }

internal fun copyArchivePage(
    input: InputStream,
    output: OutputStream,
    buffer: ByteArray,
    size: Long,
    checkActive: () -> Unit,
) {
    require(size >= 0 && buffer.isNotEmpty())
    var remaining = size
    while (true) {
        checkActive()
        val n = input.read(buffer)
        if (n < 0) return
        if (n > remaining) throw IOException("归档图片超过声明大小")
        output.write(buffer, 0, n)
        remaining -= n
    }
}
