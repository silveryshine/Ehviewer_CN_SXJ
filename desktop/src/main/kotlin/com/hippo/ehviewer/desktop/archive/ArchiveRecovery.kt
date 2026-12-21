package com.hippo.ehviewer.desktop.archive

import com.alibaba.fastjson.JSON
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.UUID

internal enum class InstallPhase { EXTRACTING, BACKING_UP, REPLACING, RESTORING, ROLLED_BACK, COMMITTED }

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
        val plan = mapOf("old" to old.map { it.fileName.toString() }, "new" to pages.map { it.fileName.toString() })
        Files.writeString(manifest, JSON.toJSONString(plan), CREATE_NEW)
    }

    // The plan is immutable. SQLite advances past EXTRACTING only after the file is closed.
    fun restore(repos: SqliteRepositories) {
        check(Files.isDirectory(backup, NOFOLLOW_LINKS) && Files.isDirectory(staged, NOFOLLOW_LINKS))
        val plan = JSON.parseObject(Files.readString(manifest))
        fun names(key: String) = plan.getJSONArray(key).map {
            require(it is String && pageName.matches(it)) { "无效的归档页名：$it" }
            it
        }
        val old = names("old")
        val new = names("new")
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

internal fun recoverArchiveInstall(repos: SqliteRepositories) {
    val entry = repos.pendingInstall() ?: return
    val work = entry.work
    try {
        val id = UUID.fromString(work.fileName.toString().removePrefix(".eh-archive-"))
        require(work.isAbsolute && work.normalize() == work && work.fileName.toString() == ".eh-archive-$id")
        check(Files.isDirectory(entry.target, NOFOLLOW_LINKS)) { "画廊目录不可用：${entry.target}" }
        check(!Files.isSymbolicLink(work))
        when (entry.phase) {
            InstallPhase.BACKING_UP, InstallPhase.REPLACING, InstallPhase.RESTORING -> entry.restore(repos)
            InstallPhase.COMMITTED -> clearCommittedTask(repos.databaseFile.toAbsolutePath().parent, entry.taskId)
            InstallPhase.EXTRACTING, InstallPhase.ROLLED_BACK -> Unit
        }
        if (!Files.notExists(work, NOFOLLOW_LINKS)) {
            Files.walk(work).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
        repos.finishInstall(work)
    } catch (e: Exception) {
        throw IOException("归档恢复或清理未完成，工作目录：$work，备份位置：${entry.backup}。原因：${e.message}", e)
    }
}

private fun clearCommittedTask(config: Path, taskId: Long) {
    val file = config.resolve("archive_task.json")
    if (Files.notExists(file)) return
    val task = ArchiveTaskCodec.fromJson(Files.readString(file))
    if (task.id != taskId) return
    val zip = Path.of(task.tempPath).toAbsolutePath().normalize()
    if (zip.parent == config.resolve("archive-tmp") && zip.fileName.toString().endsWith(".zip")) {
        Files.deleteIfExists(zip)
    }
    Files.deleteIfExists(file)
}
