package com.hippo.ehviewer.desktop.archive

import com.alibaba.fastjson.JSON
import com.hippo.ehviewer.desktop.DesktopBootstrap
import java.nio.file.Files
import java.nio.file.Path

enum class ArchiveTaskStatus {
    DOWNLOADING,
    PAUSED,
    EXTRACTING,
    DONE,
    FAILED,
    CANCELLED,
}

/**
 * 单个归档下载任务。持久化到 archive_task.json，进程重启后可继续/清理。
 */
data class ArchiveTask(
    var id: Long = 0L,
    var gid: Long = 0L,
    var token: String? = null,
    var title: String? = null,
    var titleJpn: String? = null,
    var thumb: String? = null,
    var category: Int = 0,
    var posted: String? = null,
    var uploader: String? = null,
    var rating: Float = 0f,
    var simpleLanguage: String? = null,
    var archiveUrl: String = "",
    var formUrl: String = "",
    var origin: Boolean = false,
    var tempPath: String = "",
    var archiveReady: Boolean = false,
    var downloadedBytes: Long = 0L,
    var totalBytes: Long = -1L,
    var status: ArchiveTaskStatus = ArchiveTaskStatus.PAUSED,
    var message: String? = null,
    var pages: Int = 0,
    var error: String? = null,
) {
    val progress: Float?
        get() = if (totalBytes > 0) {
            (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            null
        }
}

object ArchiveTaskCodec {

    fun toJson(task: ArchiveTask): String = JSON.toJSONString(task)

    fun fromJson(text: String): ArchiveTask {
        val json = JSON.parseObject(text)
        return ArchiveTask(
            id = json.getLongValue("id"),
            gid = json.getLongValue("gid"),
            token = json.getString("token"),
            title = json.getString("title"),
            titleJpn = json.getString("titleJpn"),
            thumb = json.getString("thumb"),
            category = json.getIntValue("category"),
            posted = json.getString("posted"),
            uploader = json.getString("uploader"),
            rating = json.getFloatValue("rating"),
            simpleLanguage = json.getString("simpleLanguage"),
            archiveUrl = json.getString("archiveUrl") ?: "",
            formUrl = json.getString("formUrl") ?: "",
            origin = json.getBooleanValue("origin"),
            tempPath = json.getString("tempPath") ?: "",
            archiveReady = json.getBooleanValue("archiveReady"),
            downloadedBytes = json.getLongValue("downloadedBytes"),
            totalBytes = json.getLongValue("totalBytes"),
            status = runCatching {
                ArchiveTaskStatus.valueOf(json.getString("status"))
            }.getOrDefault(ArchiveTaskStatus.PAUSED),
            message = json.getString("message"),
            pages = json.getIntValue("pages"),
            error = json.getString("error"),
        )
    }
}

object ArchiveTaskStore {

    private val file: Path
        get() = DesktopBootstrap.get().configDirectory.resolve("archive_task.json")

    fun load(): ArchiveTask? {
        return try {
            if (!Files.isRegularFile(file)) return null
            ArchiveTaskCodec.fromJson(Files.readString(file))
        } catch (e: Exception) {
            null
        }
    }

    fun save(task: ArchiveTask) {
        try {
            Files.createDirectories(file.parent)
            val temp = file.resolveSibling("archive_task.json.tmp")
            Files.writeString(temp, ArchiveTaskCodec.toJson(task))
            Files.move(
                temp,
                file,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (e: Exception) {
            // task persistence must not break downloads
        }
    }

    fun clear() {
        try {
            Files.deleteIfExists(file)
        } catch (e: Exception) {
            // ignore
        }
    }
}
