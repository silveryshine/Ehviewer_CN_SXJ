package com.hippo.ehviewer.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.data.ListUrlBuilder
import com.hippo.ehviewer.client.parser.GalleryListParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface Route {
    data object List : Route
    data object Popular : Route
    data object Favorites : Route
    data object Downloads : Route
    data object Settings : Route
    data class Detail(val info: GalleryInfo) : Route
}

data class ListUiState(
    val title: String = "首页",
    val loading: Boolean = false,
    val items: List<GalleryInfo> = emptyList(),
    val error: String? = null,
    val nextHref: String? = null,
    val pages: Int = 0,
)

data class DetailUiState(
    val loading: Boolean = false,
    val detail: GalleryDetail? = null,
    val error: String? = null,
)

/**
 * Compose 状态层：把 EhClient 回调包装为挂起函数，并统一切回 Swing 线程更新 UI。
 */
class MainViewModel {

    private val client = EhClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val logger = LoggerFactory.getLogger("EhViewer.UI")

    var route by mutableStateOf<Route>(Route.List)
        private set

    var listState by mutableStateOf(ListUiState())
        private set

    var detailState by mutableStateOf<DetailUiState?>(null)
        private set

    fun loadHome() {
        loadList("首页", ListUrlBuilder().build(), append = false)
    }

    fun loadPopular() {
        val builder = ListUrlBuilder().apply { mode = ListUrlBuilder.MODE_WHATS_HOT }
        route = Route.Popular
        loadList("热门", builder.build(), append = false)
    }

    fun search(keyword: String) {
        val text = keyword.trim()
        if (text.isEmpty()) {
            loadHome()
            return
        }
        val builder = ListUrlBuilder().apply { setKeyword(text) }
        route = Route.List
        loadList("搜索：$text", builder.build(), append = false)
    }

    fun loadMore() {
        val href = listState.nextHref ?: return
        loadList(listState.title, href, append = true)
    }

    fun openDetail(info: GalleryInfo) {
        route = Route.Detail(info)
        detailState = DetailUiState(loading = true)
        scope.launch {
            runCatching {
                request<GalleryDetail>(
                    EhClient.METHOD_GET_GALLERY_DETAIL,
                    EhUrl.getGalleryDetailUrl(info.gid, info.token),
                )
            }.onSuccess { detail ->
                logger.info("gallery detail loaded: gid={}, title={}, pages={}", detail.gid, detail.title, detail.pages)
                withContext(Dispatchers.Swing) {
                    detailState = DetailUiState(loading = false, detail = detail)
                }
            }.onFailure { error ->
                logger.error("gallery detail failed: gid={}, error={}", info.gid, error.toString())
                withContext(Dispatchers.Swing) {
                    detailState = DetailUiState(loading = false, error = error.message ?: error.javaClass.simpleName)
                }
            }
        }
    }

    fun backToList() {
        detailState = null
        route = Route.List
    }

    fun showPlaceholder(route: Route) {
        this.route = route
        detailState = null
    }

    private fun loadList(title: String, url: String, append: Boolean) {
        scope.launch {
            withContext(Dispatchers.Swing) {
                listState = listState.copy(
                    title = title,
                    loading = true,
                    error = null,
                    items = if (append) listState.items else emptyList(),
                )
            }
            runCatching {
                request<GalleryListParser.Result>(EhClient.METHOD_GET_GALLERY_LIST, url, 0)
            }.onSuccess { result ->
                logger.info(
                    "gallery list loaded: title={}, items={}, pages={}, next={}",
                    title, result.galleryInfoList.size, result.pages, result.nextHref != null,
                )
                withContext(Dispatchers.Swing) {
                    val merged = if (append) listState.items + result.galleryInfoList else result.galleryInfoList
                    listState = listState.copy(
                        loading = false,
                        items = merged,
                        nextHref = result.nextHref,
                        pages = result.pages,
                        error = result.customErrorString,
                    )
                }
            }.onFailure { error ->
                logger.error("gallery list failed: title={}, error={}", title, error.toString())
                withContext(Dispatchers.Swing) {
                    listState = listState.copy(
                        loading = false,
                        error = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    private suspend fun <T> request(method: Int, vararg args: Any?): T =
        suspendCancellableCoroutine { continuation ->
            val request = EhRequest()
                .setMethod(method)
                .setArgs(*args)
                .setCallback(object : EhClient.Callback<T> {
                    override fun onSuccess(result: T) {
                        if (continuation.isActive) continuation.resume(result)
                    }

                    override fun onFailure(e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }

                    override fun onCancel() {
                        if (continuation.isActive) continuation.cancel()
                    }
                })
            continuation.invokeOnCancellation { request.cancel() }
            client.execute(request)
        }

    fun close() {
        scope.cancel()
    }
}
