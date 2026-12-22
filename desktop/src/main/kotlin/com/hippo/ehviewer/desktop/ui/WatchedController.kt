package com.hippo.ehviewer.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hippo.ehviewer.client.data.userTag.UserTag
import com.hippo.ehviewer.client.parser.GalleryListParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext

/** UI-thread state for one visit to the subscription page. Never performs navigation. */
internal class WatchedController(
    private val scope: CoroutineScope,
    private val loggedIn: () -> Boolean,
    private val firstUrl: () -> String,
    private val tags: suspend () -> List<UserTag>,
    private val galleries: suspend (String) -> GalleryListParser.Result,
) {
    private val request = LatestRequest(scope)
    private var visit = 0L
    private var active = false
    private var latestEdit = 0L
    private var pendingEdits = 0
    private var needsRefresh = true
    var state by mutableStateOf(WatchedUiState())
        private set
    var message by mutableStateOf<String?>(null)

    fun enter(refresh: Boolean) {
        visit++
        active = true
        message = null
        if (refresh || needsRefresh || !loggedIn()) reload()
    }

    fun leave() {
        visit++
        active = false
        request.cancel()
        if (state.loading) state = state.copy(loading = false)
    }

    private fun reload() {
        if (!loggedIn()) {
            request.cancel()
            needsRefresh = true
            state = WatchedUiState(error = "未登录：请先在设置中登录")
            return
        }
        needsRefresh = true
        if (pendingEdits > 0) {
            request.cancel()
            state = state.copy(loading = false)
            return
        }
        load(firstUrl(), append = false)
    }

    fun more() {
        if (!active || state.loading || pendingEdits > 0) return
        val url = state.nextHref ?: return
        load(url, append = true)
    }

    private fun load(url: String, append: Boolean) {
        val base = if (append) state else WatchedUiState()
        state = base.copy(loading = true, error = null)
        var loadedTags = base.tags
        var tagError: String? = null
        request.start({
            if (!append) loadedTags = try {
                tags()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                tagError = "订阅标签加载失败：${error.message ?: error.javaClass.simpleName}"
                emptyList()
            }
            galleries(url)
        }) { page ->
            state = page.fold(
                onSuccess = { result ->
                    val error = result.customErrorString?.takeIf { it.isNotBlank() } ?: tagError
                    if (!append && error == null && pendingEdits == 0) needsRefresh = false
                    base.copy(
                        tags = loadedTags,
                        galleries = base.galleries + result.galleryInfoList.orEmpty(),
                        nextHref = result.nextHref?.takeIf { it.isNotBlank() },
                        error = error,
                    )
                },
                onFailure = { error ->
                    base.copy(tags = loadedTags, error = error.message ?: error.javaClass.simpleName)
                },
            )
        }
    }

    fun changeTag(success: String, failure: String, change: suspend () -> Unit) {
        if (!active) return
        val ticket = visit
        val edit = ++latestEdit
        pendingEdits++
        needsRefresh = true
        scope.launch(Dispatchers.Swing) {
            try {
                withContext(Dispatchers.IO) { change() }
                if (visit == ticket && edit == latestEdit) message = success
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (visit == ticket && edit == latestEdit) message = "$failure：${error.message}"
            } finally {
                // Edits survive navigation. Only messages belong to the originating visit.
                pendingEdits--
                if (pendingEdits == 0 && active && scope.isActive) reload()
            }
        }
    }
}
