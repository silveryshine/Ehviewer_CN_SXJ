package com.hippo.ehviewer.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hippo.ehviewer.client.data.ArchiverData
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.desktop.archive.ArchiveTask
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStatus
import com.hippo.ehviewer.spider.ScopedHttpCalls
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient
import java.nio.file.Path

// A fresh identity per opening, even when gid, token and URL are unchanged.
internal class ArchiveRequest(detail: GalleryDetail) {
    val gid = detail.gid
    val token = detail.token
    val url = detail.archiveUrl.orEmpty()
    private val title = detail.title
    private val titleJpn = detail.titleJpn
    private val thumb = detail.thumb
    private val category = detail.category
    private val posted = detail.posted
    private val uploader = detail.uploader
    private val rating = detail.rating
    private val language = detail.simpleLanguage
    private val pages = detail.pages

    fun matches(task: ArchiveTask) = task.gid == gid && task.token == token && task.archiveUrl == url

    fun task(form: String, origin: Boolean, tempDir: Path): ArchiveTask {
        val id = System.currentTimeMillis()
        return ArchiveTask(
            id = id, gid = gid, token = token, title = title, titleJpn = titleJpn, thumb = thumb,
            category = category, posted = posted, uploader = uploader, rating = rating,
            simpleLanguage = language, archiveUrl = url, formUrl = form, origin = origin,
            tempPath = tempDir.resolve("$gid-$id.zip").toString(), pages = pages,
            status = ArchiveTaskStatus.DOWNLOADING, message = "准备下载归档…",
        )
    }
}

internal class ArchiveForm(data: ArchiverData) {
    val originalUrl = data.originalUrl
    val originalCost = data.originalCost
    val originalSize = data.originalSize
    val resampleUrl = data.resampleUrl
    val resampleCost = data.resampleCost
    val resampleSize = data.resampleSize
}

internal data class ArchiveUiState(
    val request: ArchiveRequest,
    val loading: Boolean = false,
    val data: ArchiveForm? = null,
    val error: String? = null,
)

// Swing owns the dialog. Closing it only cancels the form GET, never a submitted task.
internal class ArchiveDialogController(
    scope: CoroutineScope,
    private val client: () -> OkHttpClient,
    private val tempDir: Path,
    private val fetch: (OkHttpClient, ArchiveRequest) -> ArchiverData?,
    private val submit: (ArchiveTask) -> Boolean,
) {
    private val latest = LatestRequest(scope)
    private var calls: ScopedHttpCalls? = null
    var state by mutableStateOf<ArchiveUiState?>(null, androidx.compose.runtime.referentialEqualityPolicy())
        private set

    fun close(expected: ArchiveRequest? = state?.request) {
        if (state?.request !== expected) return
        latest.cancel()
        calls?.close()
        calls = null
        state = null
    }

    fun open(detail: GalleryDetail) {
        close()
        val request = ArchiveRequest(detail)
        if (request.url.isBlank()) return
        val http = ScopedHttpCalls(client())
        calls = http
        state = ArchiveUiState(request, loading = true)
        latest.start({
            http.use { fetch(it.client, request)?.let(::ArchiveForm) }
        }) { result ->
            if (state?.request !== request) return@start
            calls = null
            val form = result.getOrNull()
            state = if (form == null) ArchiveUiState(request, error = "获取归档信息失败，请确认已登录")
                else ArchiveUiState(request, data = form)
        }
    }

    fun start(expected: ArchiveUiState, origin: Boolean) {
        if (state !== expected) return
        val data = expected.data ?: return
        val url = if (origin) data.originalUrl else data.resampleUrl
        if (url.isNullOrBlank()) {
            state = expected.copy(error = "该档位不可用")
            return
        }
        val accepted = submit(expected.request.task(url, origin, tempDir))
        if (state === expected) state = expected.copy(
            error = if (accepted) null else "请等待当前归档任务结束，或先取消已暂停的任务",
        )
    }
}
