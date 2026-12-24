package com.hippo.ehviewer.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hippo.ehviewer.client.data.ArchiverData
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.desktop.archive.ArchiveTask
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStatus
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient

internal data class ArchiveSubmission(
    val detail: GalleryDetail,
    val formUrl: String,
    val origin: Boolean,
)

/**
 * Bind archive dialog requests, underlying OkHttp calls, and form submissions to
 * a single immutable generation so closed or superseded dialogs never leak into another gallery.
 */
internal class ArchiveDialogController(
    scope: CoroutineScope,
    private val baseClient: () -> OkHttpClient,
    private val fetch: suspend (OkHttpClient, GalleryDetail) -> ArchiverData?,
    private val formatBytes: (Long) -> String = { "$it B" },
) {
    private val request = LatestRequest(scope)
    private var activeCalls: ReaderHttpCalls? = null

    var state by mutableStateOf<ArchiveUiState?>(null)
        private set

    fun open(detail: GalleryDetail) {
        val url = detail.archiveUrl
        if (url.isNullOrEmpty()) return
        closeActiveCalls()
        val calls = ReaderHttpCalls(baseClient())
        activeCalls = calls
        val ticket = request.generation + 1
        state = ArchiveUiState(requestId = ticket, detail = detail, loading = true)
        request.start({
            try {
                fetch(calls.client, detail)
            } finally {
                calls.close()
            }
        }) { result ->
            if (activeCalls === calls) activeCalls = null
            val current = state ?: return@start
            if (current.requestId != ticket || current.detail !== detail) return@start
            val data = result.getOrNull()
            state = if (data != null) {
                ArchiveUiState(requestId = ticket, detail = detail, data = data)
            } else {
                ArchiveUiState(requestId = ticket, detail = detail, error = "获取归档信息失败，请确认已登录")
            }
        }
    }

    fun close() {
        request.cancel()
        closeActiveCalls()
        state = null
    }

    fun resolveSubmission(origin: Boolean): ArchiveSubmission? {
        val current = state ?: return null
        if (current.loading) return null
        val detail = current.detail ?: return null
        val data = current.data ?: return null
        val formUrl = if (origin) data.originalUrl else data.resampleUrl
        if (formUrl.isNullOrEmpty()) {
            state = current.copy(error = "该档位不可用")
            return null
        }
        return ArchiveSubmission(detail = detail, formUrl = formUrl, origin = origin)
    }

    fun showError(message: String) {
        state = state?.copy(error = message)
    }

    fun syncTask(task: ArchiveTask) {
        val current = state ?: return
        if (current.detail?.gid != task.gid) return
        val downloading = task.status == ArchiveTaskStatus.DOWNLOADING
        state = current.copy(
            active = downloading || task.status == ArchiveTaskStatus.EXTRACTING,
            progress = if (task.status == ArchiveTaskStatus.DONE) 1f else task.progress,
            message = if (downloading && task.downloadedBytes > 0) {
                "下载归档 ${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}"
            } else task.message,
            error = task.error,
        )
    }

    private fun closeActiveCalls() {
        activeCalls?.close()
        activeCalls = null
    }
}
