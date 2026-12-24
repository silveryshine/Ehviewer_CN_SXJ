package com.hippo.ehviewer.desktop.archive

import com.alibaba.fastjson.JSON
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import com.hippo.ehviewer.desktop.platform.deleteDirectoryTreeNoFollow
import com.hippo.ehviewer.desktop.platform.verifyChildDirectory
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.UUID

internal enum class InstallPhase { EXTRACTING, BACKING_UP, REPLACING, RESTORING, ROLLED_BACK, COMMITTED }

// Only for rescuing files already moved by the old installer. Never use this to select pages.
private val legacyNumericImage = Regex("""[0-9]+\.(jpg|jpeg|png|gif|webp)""", RegexOption.IGNORE_CASE)

internal data class ArchiveJournal(
    val work: Path,
    val taskId: Long,
    val phase: InstallPhase = InstallPhase.EXTRACTING,
) {
    val target: Path get() = work.parent
    val backup: Path get() = work.resolve("old")
    val staged: Path get() = work.resolve("new")
    private val manifest: Path get() = work.resolve("transaction.json")

    fun writePlan(old: List<Path>, pages: List<Path>) {
        fun names(files: List<Path>) = files.map {
            val name = it.fileName.toString()
            require(pageName.matches(name)) { "无效的归档页名：$name" }
            name
        }
        val plan = mapOf("version" to 2, "old" to names(old), "new" to names(pages))
        Files.writeString(manifest, JSON.toJSONString(plan), CREATE_NEW)
    }

    // Use the actual backup entries, never a non-page path supplied by a manifest.
    // COMMITTED cleanup may already have removed transaction.json before a crash.
    fun rescueLegacyImages() {
        if (Files.notExists(backup, NOFOLLOW_LINKS)) return
        check(Files.isDirectory(backup, NOFOLLOW_LINKS))
        val extras = Files.list(backup).use { files ->
            files.filter { !pageName.matches(it.fileName.toString()) }.toList()
        }
        for (file in extras) {
            val name = file.fileName.toString()
            check(legacyNumericImage.matches(name) && Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                "备份中存在无法识别的文件：$file"
            }
            Files.move(file, target.resolve(name))
        }
    }

    // The plan is immutable. SQLite advances past EXTRACTING only after the file is closed.
    fun restore(repos: SqliteRepositories) {
        check(Files.isDirectory(backup, NOFOLLOW_LINKS) && Files.isDirectory(staged, NOFOLLOW_LINKS))
        val plan = JSON.parseObject(Files.readString(manifest))
        val legacy = !plan.containsKey("version")
        require(legacy || plan.getInteger("version") == 2) { "无法识别的归档事务版本" }
        fun names(key: String) = plan.getJSONArray(key).mapNotNull {
            require(it is String) { "无效的归档页名：$it" }
            if (legacy && key == "old" && !pageName.matches(it) && legacyNumericImage.matches(it)) {
                return@mapNotNull null
            }
            require(pageName.matches(it)) { "无效的归档页名：$it" }
            it
        }
        val old = names("old")
        val new = names("new")
        rescueLegacyImages()
        if (phase == InstallPhase.REPLACING) {
            // All originals are in old/. A missing staged file has already been installed.
            // Move it back so an interruption during this loop is safe to retry.
            for (name in new) {
                val temp = staged.resolve(name)
                if (Files.notExists(temp, NOFOLLOW_LINKS)) {
                    val installed = target.resolve(name)
                    check(Files.isRegularFile(installed, NOFOLLOW_LINKS)) { "找不到待撤回的图片：$installed" }
                    Files.move(installed, temp)
                }
                check(Files.isRegularFile(temp, NOFOLLOW_LINKS))
            }
        }
        // Never remove a restored original, even if it has the same name as a new page.
        repos.advanceInstall(work, InstallPhase.RESTORING)
        for (name in old) {
            val saved = backup.resolve(name)
            val original = target.resolve(name)
            if (!Files.notExists(saved, NOFOLLOW_LINKS)) {
                check(Files.isRegularFile(saved, NOFOLLOW_LINKS))
                Files.move(saved, original)
            }
            check(Files.isRegularFile(original, NOFOLLOW_LINKS)) { "无法确认原图已恢复：$original" }
        }
        check(Files.list(backup).use { it.findAny().isEmpty }) { "存在未恢复的备份：$backup" }
        repos.advanceInstall(work, InstallPhase.ROLLED_BACK)
    }
}

internal fun recoverArchiveInstall(repos: SqliteRepositories, expectedDownloadRoot: Path? = null) {
    val entry = repos.pendingInstall() ?: return
    val work = entry.work
    try {
        val name = work.fileName.toString()
        val redownload = name.startsWith(".eh-redownload-")
        val prefix = if (redownload) ".eh-redownload-" else ".eh-archive-"
        val id = UUID.fromString(name.removePrefix(prefix))
        require(work.isAbsolute && work.normalize() == work && name == "$prefix$id")
        val targetParent = entry.target.parent ?: throw IOException("画廊目录父路径无效：${entry.target}")
        if (expectedDownloadRoot != null) {
            val normalizedExpected = expectedDownloadRoot.toAbsolutePath().normalize()
            check(targetParent.toAbsolutePath().normalize() == normalizedExpected) {
                "归档恢复目标不在当前下载根目录内：${entry.target}"
            }
            check(entry.target.toRealPath().parent == normalizedExpected.toRealPath()) {
                "归档恢复目标或下载根目录已重定向：${entry.target}"
            }
        }
        verifyChildDirectory(targetParent, entry.target, "画廊目录")
        if (!Files.notExists(work, NOFOLLOW_LINKS)) {
            verifyChildDirectory(entry.target, work, "归档工作目录")
            if (!Files.notExists(entry.backup, NOFOLLOW_LINKS)) {
                verifyChildDirectory(work, entry.backup, "归档备份目录")
            }
            if (!Files.notExists(entry.staged, NOFOLLOW_LINKS)) {
                verifyChildDirectory(work, entry.staged, "归档暂存目录")
            }
        }
        when (entry.phase) {
            InstallPhase.BACKING_UP, InstallPhase.REPLACING, InstallPhase.RESTORING -> entry.restore(repos)
            InstallPhase.COMMITTED -> {
                entry.rescueLegacyImages()
                if (!redownload) {
                    ArchiveTaskStore(repos.databaseFile.toAbsolutePath().parent).clearCommitted(entry.taskId)
                }
            }
            InstallPhase.EXTRACTING, InstallPhase.ROLLED_BACK -> Unit
        }
        if (!Files.notExists(work, NOFOLLOW_LINKS)) {
            deleteDirectoryTreeNoFollow(work)
        }
        repos.finishInstall(work)
    } catch (e: Exception) {
        throw IOException("归档恢复或清理未完成，工作目录：$work，备份位置：${entry.backup}。原因：${e.message}", e)
    }
}
