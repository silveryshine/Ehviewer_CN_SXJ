package com.hippo.ehviewer.desktop.archive

import com.hippo.ehviewer.spider.SpiderDen
import org.jetbrains.skia.Image
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipFile

private val pageName = Regex("""\d+\.(jpg|jpeg|png|gif|webp)""", RegexOption.IGNORE_CASE)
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
    checkActive: () -> Unit,
    commit: (Int) -> Unit,
): Int {
    Files.createDirectories(target)
    val work = Files.createTempDirectory(target, ".eh-archive-")
    var keepBackup = false
    try {
        verifyArchiveDirectory(work)
        val backup = Files.createDirectory(work.resolve("old"))
        val pages = extractPages(zip, work, expectedPages, checkActive)
        val old = Files.list(target).use { stream ->
            stream.filter { pageName.matches(it.fileName.toString()) && Files.isRegularFile(it, NOFOLLOW_LINKS) }
                .toList()
        }
        val saved = mutableListOf<Path>()
        val installed = mutableListOf<Path>()
        try {
            for (file in old) {
                checkActive()
                saved.add(Files.move(file, backup.resolve(file.fileName)))
            }
            for (file in pages) {
                checkActive()
                installed.add(Files.move(file, target.resolve(file.fileName)))
            }
            checkActive()
            commit(pages.size)
        } catch (failure: Throwable) {
            fun recover(action: () -> Unit) {
                try {
                    action()
                } catch (e: Exception) {
                    keepBackup = true
                    failure.addSuppressed(e)
                }
            }
            for (file in installed) recover { Files.deleteIfExists(file) }
            for (file in saved) recover { Files.move(file, target.resolve(file.fileName)) }
            if (keepBackup) throw IOException("回滚未完成，保留的备份位于 $backup", failure)
            throw failure
        }
        return pages.size
    } finally {
        if (!keepBackup) {
            try {
                Files.walk(work).use { paths ->
                    paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
                }
            } catch (e: IOException) {
                log.warn("无法清理归档临时目录 $work", e)
            }
        }
    }
}

private fun extractPages(zip: Path, work: Path, expected: Int, checkActive: () -> Unit): List<Path> =
    ZipFile(zip.toFile()).use { archive ->
        val entries = archive.entries().asSequence().filter {
            !it.isDirectory && !it.name.contains("..") &&
                "." + it.name.substringAfterLast('.', "").lowercase() in SpiderDen.SUPPORT_IMAGE_EXTENSIONS
        }.toList()
        require(entries.isNotEmpty()) { "归档里没有图片" }
        require(expected <= 0 || entries.size == expected) {
            "归档页数不符，预计 $expected 页，实际 ${entries.size} 页"
        }
        val required = entries.fold(0L) { sum, entry -> Math.addExact(sum, entry.size) }
        if (required > Files.getFileStore(work).usableSpace) throw IOException("解压空间不足：$work")
        val buffer = ByteArray(64 * 1024)
        entries.mapIndexed { index, entry ->
            checkActive()
            val ext = "." + entry.name.substringAfterLast('.').lowercase()
            val file = work.resolve(SpiderDen.generateImageFilename(index, ext))
            val crc = CRC32()
            CheckedInputStream(archive.getInputStream(entry), crc).use { input ->
                Files.newOutputStream(file).use { out ->
                    while (true) {
                        checkActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
            }
            if (Files.size(file) != entry.size || crc.value != entry.crc) {
                throw IOException("归档图片校验失败：${entry.name}")
            }
            Image.makeFromEncoded(Files.readAllBytes(file)).close()
            file
        }
    }
