package com.hippo.ehviewer.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.EhRequestBuilder
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhTagDatabase
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.GalleryComment
import com.hippo.ehviewer.client.data.GalleryCommentList
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.data.ListUrlBuilder
import com.hippo.ehviewer.client.data.Tag
import com.hippo.ehviewer.client.data.userTag.TagPushParam
import com.hippo.ehviewer.client.data.userTag.UserTag
import com.hippo.ehviewer.client.data.userTag.UserTagList
import com.hippo.ehviewer.client.parser.FavoritesParser
import com.hippo.ehviewer.client.parser.GalleryListParser
import com.hippo.ehviewer.client.exception.Image509Exception
import com.hippo.ehviewer.core.CoreSettings
import com.hippo.ehviewer.core.platform.StorageRef
import com.hippo.ehviewer.core.util.Pair
import com.hippo.ehviewer.core.search.AdvanceSearch
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.DownloadLabel
import com.hippo.ehviewer.dao.GalleryTags
import com.hippo.ehviewer.dao.HistoryInfo
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.dao.LocalFavoriteInfo
import com.hippo.ehviewer.dao.QuickSearch
import com.hippo.ehviewer.desktop.DesktopBootstrap
import com.hippo.ehviewer.desktop.TagTranslationStore
import com.hippo.ehviewer.desktop.SevenZipArchiveHandle
import com.hippo.ehviewer.desktop.ZipArchiveHandle
import com.hippo.ehviewer.desktop.archive.ArchiveTask
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStatus
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStore
import com.hippo.ehviewer.desktop.archive.ArchiveTaskController
import com.hippo.ehviewer.desktop.archive.installArchive
import com.hippo.ehviewer.desktop.archive.verifyArchiveDirectory
import com.hippo.ehviewer.desktop.platform.NioStorageRef
import com.hippo.ehviewer.desktop.platform.checkGalleryDirectory
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import com.hippo.ehviewer.spider.DownloadEngine
import com.hippo.ehviewer.spider.DownloadRateLimiter
import com.hippo.ehviewer.spider.SpiderDen
import com.hippo.ehviewer.spider.SpiderInfo
import com.hippo.ehviewer.spider.SpiderQueen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.file.Files
import java.util.ArrayList
import java.util.Locale
import java.io.FileOutputStream
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface Route {
    data object List : Route
    data object Popular : Route
    data object Favorites : Route
    data object History : Route
    data object Downloads : Route
    data object Library : Route
    data object Watched : Route
    data object Settings : Route
    data class LibraryDetail(val gid: Long) : Route
    data class Detail(val info: GalleryInfo) : Route
    data class Reader(val info: GalleryInfo, val backRoute: Route) : Route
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
    val actionMessage: String? = null,
    val revision: Int = 0,
)

data class FavoritesUiState(
    val categories: List<String> = emptyList(),
    val counts: List<Int> = emptyList(),
    val selected: Int = -1,
    val isLocal: Boolean = false,
)

data class FavoriteDialogState(
    val detail: GalleryInfo,
    val categories: List<String>,
    val selectedSlot: Int,
    val note: String,
    val loading: Boolean,
    val favorited: Boolean,
)

data class AdvancedSearchParams(
    val keyword: String = "",
    val uploaderMode: Boolean = false,
    val categories: Set<Int> = emptySet(),
    val minRating: Int = 0,
    val pageFrom: Int? = null,
    val pageTo: Int? = null,
    val searchTitle: Boolean = true,
    val searchTags: Boolean = true,
    val searchDesc: Boolean = false,
)

enum class LabelPickerKind {
    DOWNLOAD,
    TASK,
    LIBRARY,
}

data class LabelPickerRequest(
    val kind: LabelPickerKind,
    val info: GalleryInfo? = null,
    val gid: Long? = null,
    val items: List<LibraryItem> = emptyList(),
    val currentLabel: String? = null,
    val mixed: Boolean = false,
)

data class CommentEditorState(
    val detail: GalleryDetail,
    val commentId: Long,
    val text: String,
)

data class WatchedUiState(
    val loading: Boolean = false,
    val tags: List<UserTag> = emptyList(),
    val galleries: List<GalleryInfo> = emptyList(),
    val nextHref: String? = null,
    val error: String? = null,
)

internal fun searchAdvanceFlags(params: AdvancedSearchParams): Int {
    var flags = 0
    if (params.searchTitle) flags = flags or AdvanceSearch.SNAME
    if (params.searchTags) flags = flags or AdvanceSearch.STAGS
    if (params.searchDesc) flags = flags or AdvanceSearch.SDESC
    return flags
}

internal fun buildAdvancedSearchUrl(params: AdvancedSearchParams): String {
    val builder = ListUrlBuilder()
    builder.mode = if (params.uploaderMode) ListUrlBuilder.MODE_UPLOADER else ListUrlBuilder.MODE_NORMAL
    builder.keyword = params.keyword.trim()
    builder.category = if (params.categories.isEmpty()) {
        EhUtils.NONE
    } else {
        params.categories.fold(0) { acc, value -> acc or value }
    }
    builder.advanceSearch = searchAdvanceFlags(params)
    builder.minRating = if (params.minRating > 0) params.minRating else -1
    builder.pageFrom = params.pageFrom ?: -1
    builder.pageTo = params.pageTo ?: -1
    return builder.build()
}

data class DownloadsUiState(
    val loading: Boolean = false,
    val items: List<DownloadInfo> = emptyList(),
    val error: String? = null,
)

data class LibraryUiState(
    val loading: Boolean = false,
    val items: List<LibraryItem> = emptyList(),
    val error: String? = null,
    val message: String? = null,
    val tags: Map<Long, List<String>> = emptyMap(),
    val missingLocalIds: Set<Long> = emptySet(),
    val tagProgress: TagCompletionProgress? = null,
    val fileScanProgress: FileScanProgress? = null,
)

data class TagCompletionProgress(
    val done: Int,
    val total: Int,
)

data class FileScanProgress(
    val done: Int,
    val total: Int,
)

private data class LibraryLoadResult(
    val items: List<LibraryItem>,
    val tags: Map<Long, List<String>>,
    val labels: List<String>,
    val targets: Int,
    val cachedMissing: Set<Long>,
    val damaged: List<Long>,
)

private data class LibraryLocalScan(
    val fingerprint: String,
    val knownPages: Int,
    val presentPages: Set<Int>,
    val missingPages: Set<Int>,
    val needsCompletion: Boolean,
    val resolvedImageMode: Int?,
)

private data class LibraryCompletionOutcome(
    val queued: Int,
    val upToDate: Int,
    val active: Int,
    val archived: Int,
    val ignored: Int,
    val originImage: Boolean,
)

data class ReaderPage(val index: Int, val file: StorageRef?, val archiveEntry: String? = null)

enum class ReaderFitMode(val label: String) {
    FIT("适应"),
    WIDTH("适宽"),
    HEIGHT("适高"),
    ORIGINAL("原始"),
}

enum class ReaderMode(val label: String) {
    SINGLE("单页"),
    DOUBLE("双页"),
    CONTINUOUS("连续"),
}

enum class ReaderDirection(val label: String) {
    LTR("左→右"),
    RTL("右→左"),
}

internal data class ReaderUiState(
    val session: ReaderSession,
    val info: GalleryInfo,
    val pages: List<ReaderPage>,
    val index: Int = 0,
    val bitmap: ImageBitmap? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val retryOpen: (() -> Unit)? = null,
    val mode: ReaderMode = ReaderMode.SINGLE,
    val direction: ReaderDirection = ReaderDirection.LTR,
    val fitMode: ReaderFitMode = ReaderFitMode.FIT,
    val online: Boolean = false,
    val archive: Boolean = false,
)

/**
 * Compose 状态层：把 EhClient 回调包装为挂起函数，并统一切回 Swing 线程更新 UI。
 */
class MainViewModel {

    private val client = EhClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listRequest = LatestRequest(scope)
    private val detailRequest = LatestRequest(scope)
    private val detailLocalRequest = LatestRequest(scope)
    private val logger = LoggerFactory.getLogger("EhViewer.UI")

    private var currentRoute by mutableStateOf<Route>(Route.List)
    var route: Route
        get() = currentRoute
        private set(value) {
            val previous = currentRoute
            if (previous is Route.Detail) archiveDialog.close()
            if (previous == Route.Watched && value != Route.Watched) subscriptions.leave()
            currentRoute = value
            if (value == Route.Watched) {
                val returning = (previous is Route.Detail && detailBackRoute == Route.Watched) ||
                    (previous is Route.Reader && previous.backRoute == Route.Watched)
                subscriptions.enter(refresh = !returning)
            }
        }

    var listState by mutableStateOf(ListUiState())
        private set

    var detailState by mutableStateOf<DetailUiState?>(null)
        private set

    var darkTheme by mutableStateOf(CoreSettings.getDarkTheme())
        private set

    var gallerySite by mutableStateOf(CoreSettings.getGallerySite())
        private set

    var downloadsState by mutableStateOf(DownloadsUiState())
        private set

    var libraryState by mutableStateOf(LibraryUiState())
        private set

    var detailDownload by mutableStateOf<DownloadInfo?>(null)
        private set

    var detailLocalFavorite by mutableStateOf(false)
        private set

    var favoriteDialog by mutableStateOf<FavoriteDialogState?>(null)
        private set

    var favoritesState by mutableStateOf(FavoritesUiState())
        private set

    var searchDialogOpen by mutableStateOf(false)
        private set

    var quickSearches by mutableStateOf<List<QuickSearch>>(emptyList())
        private set

    var quickSearchMessage by mutableStateOf<String?>(null)
        private set

    var tagDatabaseMessage by mutableStateOf<String?>(null)
        private set

    var tagDatabaseReady by mutableStateOf(false)
        private set

    var tagDatabaseVersion by mutableStateOf(0)
        private set

    private var tagDatabase: EhTagDatabase? = null

    var downloadLabels by mutableStateOf<List<String>>(emptyList())
        private set

    var labelPickerRequest by mutableStateOf<LabelPickerRequest?>(null)
        private set

    var downloadActionError by mutableStateOf<String?>(null)
        private set

    var downloadLabelMessage by mutableStateOf<String?>(null)
        private set

    var commentEditor by mutableStateOf<CommentEditorState?>(null)
        private set

    private val subscriptions = WatchedController(
        scope, CoreSettings::isLogin,
        firstUrl = { ListUrlBuilder().apply { mode = ListUrlBuilder.MODE_SUBSCRIPTION }.build() },
        tags = { request<UserTagList?>(EhClient.METHOD_GET_WATCHED, EhUrl.getMyTag())?.userTags.orEmpty() },
        galleries = { url -> request<GalleryListParser.Result>(EhClient.METHOD_GET_GALLERY_LIST, url, 0) },
    )
    val watchedState get() = subscriptions.state
    val watchedMessage get() = subscriptions.message

    var libraryDetailItem by mutableStateOf<LibraryItem?>(null)
        private set

    var libraryDetailError by mutableStateOf<String?>(null)
        private set
    private var libraryDetailRequestId = 0L

    var libraryDetailBackRoute: Route = Route.Library

    var downloadResolutions by mutableStateOf<Map<Long, String>>(emptyMap())
        private set

    var downloadQueueOrder by mutableStateOf<List<Long>>(emptyList())
        private set

    var archiveTask by mutableStateOf<ArchiveTask?>(null)
        private set

    private val archiveStore = ArchiveTaskStore(
        DesktopBootstrap.get().configDirectory,
        hasPendingInstall = { DesktopBootstrap.get().repositories.pendingInstall() != null },
    )
    private val archiveController = ArchiveTaskController(scope, archiveStore, ::runArchiveTask, ::updateArchiveTask)
    internal val archiveDialog = ArchiveDialogController(
        scope, { DesktopBootstrap.get().http().client() },
        DesktopBootstrap.get().configDirectory.resolve("archive-tmp"),
        fetch = { client, request -> EhEngine.getArchiver(null, client, request.url, request.gid, request.token) },
        submit = archiveController::start,
    )
    internal val archiveStorageIssue = archiveController.storageIssue
    var canStartArchiveDownload by mutableStateOf(false)
        private set

    private fun updateArchiveTask(task: ArchiveTask) {
        archiveTask = task
        canStartArchiveDownload = archiveController.canStart
        if (task.status == ArchiveTaskStatus.DONE) refreshDownloads()
    }

    internal var readerState by mutableStateOf<ReaderUiState?>(null)
        private set

    val readerPageBitmaps = mutableStateMapOf<Int, ImageBitmap>()
    val readerPageErrors = mutableStateMapOf<Int, String>()
    val readerPageDimensions = mutableStateMapOf<Int, IntSize>()
    private var progressSaveJob: Job? = null
    private var lastProgressTime = 0L

    var readerLibraryWarning by mutableStateOf<String?>(null)
        private set

    private fun resetReader() {
        readerLibraryWarning = null
        readerState?.session?.close()
        readerState = null
        readerPageBitmaps.clear()
        readerPageErrors.clear()
        readerPageDimensions.clear()
    }

    private val resolutionCache = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val libraryScanCache = java.util.concurrent.ConcurrentHashMap<Long, LibraryLocalScan>()
    private var resolutionScanJob: Job? = null
    private val libraryRequest = LatestRequest(scope)
    private val labelEdits = Mutex()
    private var labelRevision = 0L
    private var activeDownloadIds: Set<Long> = emptySet()
    private var libraryRefreshDebounceJob: Job? = null
    private val downloadRefreshId = java.util.concurrent.atomic.AtomicLong()
    private var appliedDownloadRefresh = 0L // Swing thread only

    private var currentDetailGid: Long? = null

    private var detailBackRoute: Route = Route.List

    init {
        archiveTask = archiveController.restore()
        scope.launch { archiveStore.retryObsoleteZips() }
        canStartArchiveDownload = archiveController.canStart
        scope.launch { loadTagDatabaseInternal(false) }
        scope.launch {
            val labels = withContext(Dispatchers.IO) {
                DesktopBootstrap.get().repositories.downloads().getLabels().mapNotNull { it.label }
            }
            withContext(Dispatchers.Swing) { downloadLabels = labels }
        }
        when (System.getenv("EHV_START_ROUTE")?.lowercase()) {
            "settings" -> route = Route.Settings
            "search" -> openSearchDialog()
            "favorites" -> loadFavorites()
            "watched" -> loadWatched()
            "local-favorites" -> loadLocalFavorites()
            "history" -> loadHistory()
            "downloads" -> loadDownloads()
            "library" -> loadLibrary()
            "reader" -> scope.launch {
                val wanted = System.getenv("EHV_READER_GID")?.toLongOrNull()
                val item = withContext(Dispatchers.IO) {
                    DesktopBootstrap.get().repositories.downloads().getAll()
                        .firstOrNull {
                            it.state == DownloadInfo.STATE_FINISH &&
                                (wanted == null || it.gid == wanted)
                        }
                }
                withContext(Dispatchers.Swing) { item?.let { openReader(it) } }
            }
            "online" -> scope.launch {
                val gid = System.getenv("EHV_ONLINE_GID")?.toLongOrNull() ?: return@launch
                val token = System.getenv("EHV_ONLINE_TOKEN") ?: return@launch
                val detail = withContext(Dispatchers.IO) {
                    EhEngine.getGalleryDetail(
                        null,
                        DesktopBootstrap.get().http().client(),
                        EhUrl.getGalleryDetailUrl(gid, token),
                    )
                }
                withContext(Dispatchers.Swing) { openReader(detail, detail) }
            }
            "archive" -> System.getenv("EHV_ARCHIVE_PATH")?.let { path ->
                openArchive(java.nio.file.Paths.get(path))
            }
            "detail" -> {
                loadHome()
                scope.launch {
                    repeat(30) {
                        delay(500)
                        val first = listState.items.firstOrNull()
                        if (first != null) {
                            withContext(Dispatchers.Swing) { openDetail(first) }
                            return@launch
                        }
                    }
                }
            }
        }
    }

    fun loadHome() {
        route = Route.List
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

    fun openSearchDialog() {
        searchDialogOpen = true
        quickSearchMessage = null
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                DesktopBootstrap.get().repositories.quickSearch().getAll()
            }
            withContext(Dispatchers.Swing) { quickSearches = list }
        }
    }

    fun loadTagDatabase(force: Boolean = true) {
        scope.launch { loadTagDatabaseInternal(force) }
    }

    private suspend fun loadTagDatabaseInternal(force: Boolean) {
        withContext(Dispatchers.Swing) {
            tagDatabaseMessage = if (force) "正在更新标签翻译…" else "正在加载标签翻译…"
        }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                TagTranslationStore.loadOrUpdate(
                    force,
                    DesktopBootstrap.get().http().client(),
                )
            }
        }
        withContext(Dispatchers.Swing) {
            result.fold(
                onSuccess = { db ->
                    tagDatabase = db
                    tagDatabaseReady = db != null
                    tagDatabaseVersion++
                    logger.info("tag database loaded: entries={}", db?.tagList?.size ?: 0)
                    tagDatabaseMessage = if (db != null) {
                        "标签翻译已就绪：${db.tagList.size} 条"
                    } else {
                        "标签翻译不可用"
                    }
                },
                onFailure = { error ->
                    tagDatabaseReady = tagDatabase != null
                    tagDatabaseMessage = "标签翻译不可用：${error.message ?: error.javaClass.simpleName}"
                },
            )
        }
    }

    fun tagSuggestions(query: String): List<Pair<String, String>> {
        if (query.isBlank()) return emptyList()
        return tagDatabase?.suggest(query).orEmpty()
    }

    fun tagTranslation(namespace: String, tag: String): String? {
        if (!CoreSettings.getShowTagTranslations()) return null
        return tagDatabase?.getTranslation(namespace, tag)
    }

    fun allTags(): List<Tag> = tagDatabase?.tagList.orEmpty()

    fun closeSearchDialog() {
        searchDialogOpen = false
    }

    private fun advanceFlags(params: AdvancedSearchParams): Int = searchAdvanceFlags(params)

    fun advancedSearch(params: AdvancedSearchParams) {
        val title = params.keyword.trim().takeIf { it.isNotEmpty() }?.let { "搜索：$it" } ?: "高级搜索"
        route = Route.List
        loadList(title, buildAdvancedSearchUrl(params), append = false)
        searchDialogOpen = false
    }

    fun saveQuickSearch(name: String, params: AdvancedSearchParams) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            quickSearchMessage = "请输入快捷搜索名称"
            return
        }
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                val repos = DesktopBootstrap.get().repositories
                val item = QuickSearch().apply {
                    this.name = clean
                    mode = if (params.uploaderMode) ListUrlBuilder.MODE_UPLOADER else ListUrlBuilder.MODE_NORMAL
                    category = if (params.categories.isEmpty()) {
                        EhUtils.NONE
                    } else {
                        params.categories.fold(0) { acc, value -> acc or value }
                    }
                    keyword = params.keyword.trim()
                    advanceSearch = advanceFlags(params)
                    minRating = if (params.minRating > 0) params.minRating else -1
                    pageFrom = params.pageFrom ?: -1
                    pageTo = params.pageTo ?: -1
                    time = System.currentTimeMillis()
                }
                repos.quickSearch().upsert(item)
                repos.quickSearch().getAll()
            }
            withContext(Dispatchers.Swing) {
                quickSearches = list
                quickSearchMessage = "已保存快捷搜索：$clean"
            }
        }
    }

    fun applyQuickSearch(q: QuickSearch) {
        val builder = ListUrlBuilder().apply { set(q) }
        route = Route.List
        val title = q.name?.takeIf { it.isNotBlank() } ?: "快捷搜索"
        loadList(title, builder.build(), append = false)
        searchDialogOpen = false
    }

    fun loadMore() {
        if (listState.loading) return
        val href = listState.nextHref ?: return
        if (route == Route.Favorites) {
            if (listState.title.contains("本地")) return
            loadFavoritesUrl(href, append = true)
        } else {
            loadList(listState.title, href, append = true)
        }
    }

    fun loadFavorites() {
        route = Route.Favorites
        favoritesState = FavoritesUiState(selected = -1, isLocal = false)
        logger.info("favorites requested")
        if (!CoreSettings.isLogin()) {
            clearDetail()
            listRequest.cancel()
            listState = ListUiState(title = "收藏（云端）", error = "未登录：请先写入 Cookie")
            return
        }
        loadFavoritesUrl(EhUrl.getFavoritesUrl(), append = false)
    }

    fun loadFavoritesCategory(category: Int) {
        route = Route.Favorites
        favoritesState = favoritesState.copy(selected = category, isLocal = false)
        val base = EhUrl.getFavoritesUrl()
        val url = if (category in 0..9) "$base?favcat=$category" else base
        loadFavoritesUrl(url, append = false)
    }

    fun loadLocalFavorites() {
        route = Route.Favorites
        favoritesState = FavoritesUiState(isLocal = true)
        loadLocalList("收藏（本地）") {
            DesktopBootstrap.get().repositories.localFavorites().getAll()
        }
    }

    fun loadWatched() {
        clearDetail()
        route = Route.Watched
    }

    fun loadMoreWatched() = subscriptions.more()

    fun addWatchedTag(name: String, watched: Boolean, hidden: Boolean) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            subscriptions.message = "标签名不能为空"
            return
        }
        if (!CoreSettings.isLogin()) {
            subscriptions.message = "请先登录"
            return
        }
        val param = TagPushParam().apply {
            tagNameNew = clean
            tagWatchNew = if (watched) "on" else null
            tagHiddenNew = if (hidden) "on" else null
            tagWeightNew = 10
            userTagTarget = 0
        }
        subscriptions.changeTag("已添加标签：$clean", "添加失败") {
            request<UserTagList?>(EhClient.METHOD_ADD_TAG, EhUrl.getMyTag(), param)
        }
    }

    fun updateWatchedTag(tag: UserTag, watched: Boolean, hidden: Boolean) {
        if (!CoreSettings.isLogin()) {
            subscriptions.message = "请先登录"
            return
        }
        val param = TagPushParam().apply {
            tagNameNew = tag.tagName
            tagWatchNew = if (watched) "on" else null
            tagHiddenNew = if (hidden) "on" else null
            tagColorNew = tag.color
            tagWeightNew = tag.tagWeight
            userTagTarget = 0
        }
        subscriptions.changeTag("已更新标签：${tag.tagName}", "更新失败") {
            request<UserTagList?>(EhClient.METHOD_ADD_TAG, EhUrl.getMyTag(), param)
        }
    }

    fun deleteWatchedTag(tag: UserTag) {
        if (!CoreSettings.isLogin()) {
            subscriptions.message = "请先登录"
            return
        }
        subscriptions.changeTag("已删除标签：${tag.tagName}", "删除失败") {
            request<UserTagList?>(
                EhClient.METHOD_DELETE_WATCHED,
                EhUrl.getMyTag(),
                tag,
            )
        }
    }

    fun updateDarkTheme(value: Boolean) {
        CoreSettings.setDarkTheme(value)
        darkTheme = value
    }

    fun updateGallerySite(site: Int) {
        if (gallerySite == site) return
        CoreSettings.setGallerySite(site)
        gallerySite = site
        loadHome()
    }

    fun openDetail(info: GalleryInfo) {
        if (route !is Route.Detail) detailBackRoute = route
        route = Route.Detail(info)
        detailState = DetailUiState(loading = true)
        currentDetailGid = info.gid
        detailDownload = null
        detailLocalFavorite = false
        commentEditor = null
        detailLocalRequest.start({
            val repos = DesktopBootstrap.get().repositories
            repos.downloads().get(info.gid) to repos.localFavorites().contains(info.gid)
        }) { result ->
            result.onSuccess { (download, favorite) ->
                detailDownload = download
                detailLocalFavorite = favorite
            }.onFailure { logger.warn("local detail failed: gid={}", info.gid, it) }
        }
        detailRequest.start({
            request<GalleryDetail>(
                EhClient.METHOD_GET_GALLERY_DETAIL,
                EhUrl.getGalleryDetailUrl(info.gid, info.token),
            )
        }) { result ->
            result.onSuccess { detail ->
                recordHistory(detail)
                recordGalleryTags(detail)
                detailState = DetailUiState(detail = detail)
            }.onFailure { error ->
                logger.error("gallery detail failed: gid={}, error={}", info.gid, error.toString())
                detailState = DetailUiState(error = error.message ?: error.javaClass.simpleName)
            }
        }
    }

    private fun clearDetail() {
        if (currentDetailGid == null) return
        detailRequest.cancel()
        detailLocalRequest.cancel()
        detailState = null
        currentDetailGid = null
        detailDownload = null
        detailLocalFavorite = false
        commentEditor = null
    }

    fun backToList() {
        clearDetail()
        route = detailBackRoute
    }

    fun toggleCloudFavorite(detail: GalleryDetail) {
        openFavoriteDialog(detail)
    }

    fun openFavoriteDialog(
        detail: GalleryInfo,
        favorited: Boolean = detail.favoriteSlot in 0..9 || !detail.favoriteName.isNullOrBlank(),
    ) {
        if (!CoreSettings.isLogin()) {
            detailState = detailState?.copy(actionMessage = "请先在设置中登录")
            return
        }
        val fallback = List(10) { "收藏夹 ${it + 1}" }
        favoriteDialog = FavoriteDialogState(
            detail = detail,
            categories = fallback,
            selectedSlot = detail.favoriteSlot.takeIf { it in 0..9 } ?: 0,
            note = "",
            loading = true,
            favorited = favorited,
        )
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.getFavorites(
                        null,
                        DesktopBootstrap.get().http().client(),
                        EhUrl.getFavoritesUrl(),
                        false,
                    )
                }
            }
            withContext(Dispatchers.Swing) {
                val state = favoriteDialog ?: return@withContext
                if (state.detail !== detail) return@withContext
                val cats = result.getOrNull()?.catArray
                    ?.mapIndexed { index, name -> name.takeIf { it.isNotBlank() } ?: fallback[index] }
                    ?: fallback
                val slot = if (state.detail.favoriteSlot in 0..9) {
                    state.detail.favoriteSlot
                } else {
                    cats.indexOf(state.detail.favoriteName).takeIf { it >= 0 } ?: 0
                }
                favoriteDialog = state.copy(categories = cats, selectedSlot = slot, loading = false)
            }
        }
    }

    fun updateFavoriteSlot(slot: Int) {
        favoriteDialog = favoriteDialog?.copy(selectedSlot = slot)
    }

    fun updateFavoriteNote(note: String) {
        favoriteDialog = favoriteDialog?.copy(note = note.take(250))
    }

    fun closeFavoriteDialog() {
        favoriteDialog = null
    }

    fun saveFavorite() {
        val dialog = favoriteDialog ?: return
        val info = dialog.detail
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.addFavorites(
                        null,
                        DesktopBootstrap.get().http().client(),
                        info.gid,
                        info.token,
                        dialog.selectedSlot,
                        dialog.note,
                    )
                    runCatching {
                        EhEngine.getGalleryDetail(
                            null,
                            DesktopBootstrap.get().http().client(),
                            EhUrl.getGalleryDetailUrl(info.gid, info.token),
                        )
                    }.getOrNull()
                }
            }
            withContext(Dispatchers.Swing) {
                result.fold(
                    onSuccess = { fresh ->
                        if (ticket == detailRequest.generation && fresh != null && detailState?.detail?.gid == info.gid) {
                            detailState = detailState?.copy(
                                detail = fresh,
                                revision = (detailState?.revision ?: 0) + 1,
                                actionMessage = "收藏已保存",
                            )
                        }
                        if (favoriteDialog?.detail === info) favoriteDialog = null
                        refreshFavoritesAfterChange()
                    },
                    onFailure = { error ->
                        if (ticket == detailRequest.generation && detailState?.detail?.gid == info.gid) {
                            detailState = detailState?.copy(
                                actionMessage = "收藏失败：${error.message ?: error.javaClass.simpleName}",
                            )
                        }
                    },
                )
            }
        }
    }

    fun removeFavorite() {
        val dialog = favoriteDialog ?: return
        val info = dialog.detail
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.addFavorites(
                        null,
                        DesktopBootstrap.get().http().client(),
                        info.gid,
                        info.token,
                        -1,
                        "",
                    )
                    runCatching {
                        EhEngine.getGalleryDetail(
                            null,
                            DesktopBootstrap.get().http().client(),
                            EhUrl.getGalleryDetailUrl(info.gid, info.token),
                        )
                    }.getOrNull()
                }
            }
            withContext(Dispatchers.Swing) {
                result.fold(
                    onSuccess = { fresh ->
                        if (ticket == detailRequest.generation && fresh != null && detailState?.detail?.gid == info.gid) {
                            detailState = detailState?.copy(
                                detail = fresh,
                                revision = (detailState?.revision ?: 0) + 1,
                                actionMessage = "已取消收藏",
                            )
                        }
                        if (favoriteDialog?.detail === info) favoriteDialog = null
                        refreshFavoritesAfterChange()
                    },
                    onFailure = { error ->
                        if (ticket == detailRequest.generation && detailState?.detail?.gid == info.gid) {
                            detailState = detailState?.copy(
                                actionMessage = "取消收藏失败：${error.message ?: error.javaClass.simpleName}",
                            )
                        }
                    },
                )
            }
        }
    }

    private fun refreshFavoritesAfterChange() {
        if (route == Route.Favorites && !favoritesState.isLocal) {
            loadFavoritesCategory(favoritesState.selected)
        }
    }

    fun postComment(detail: GalleryDetail, text: String) {
        val comment = text.trim()
        if (comment.isEmpty()) {
            detailState = detailState?.copy(actionMessage = "评论不能为空")
            return
        }
        if (!CoreSettings.isLogin()) {
            detailState = detailState?.copy(actionMessage = "请先登录后发表评论")
            return
        }
        detailState = detailState?.copy(actionMessage = "正在发表评论…")
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.commentGallery(
                        null,
                        DesktopBootstrap.get().http().client(),
                        EhUrl.getGalleryDetailUrl(detail.gid, detail.token),
                        comment,
                        null,
                    )
                }
            }
            withContext(Dispatchers.Swing) {
                if (ticket != detailRequest.generation) return@withContext
                result.fold(
                    onSuccess = { comments ->
                        detail.comments = comments
                        detailState = detailState?.copy(
                            detail = detail,
                            revision = (detailState?.revision ?: 0) + 1,
                            actionMessage = "评论已发表",
                        )
                    },
                    onFailure = { error ->
                        detailState = detailState?.copy(
                            actionMessage = "发表评论失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    },
                )
            }
        }
    }

    fun startEditComment(detail: GalleryDetail, comment: GalleryComment) {
        if (!CoreSettings.isLogin()) {
            detailState = detailState?.copy(actionMessage = "请先登录后编辑评论")
            return
        }
        if (detail.apiUid < 0 || detail.apiKey.isNullOrEmpty()) {
            detailState = detailState?.copy(actionMessage = "缺少 API 密钥，无法编辑评论")
            return
        }
        detailState = detailState?.copy(actionMessage = "正在读取评论…")
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.getEditComment(
                        null,
                        DesktopBootstrap.get().http().client(),
                        detail.apiUid,
                        detail.apiKey,
                        detail.gid,
                        detail.token,
                        comment.id,
                    )
                }
            }
            withContext(Dispatchers.Swing) {
                if (ticket != detailRequest.generation) return@withContext
                result.fold(
                    onSuccess = { edit ->
                        commentEditor = CommentEditorState(detail, edit.id, edit.comment)
                        detailState = detailState?.copy(actionMessage = null)
                    },
                    onFailure = { error ->
                        detailState = detailState?.copy(
                            actionMessage = "读取评论失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    },
                )
            }
        }
    }

    fun updateCommentEditor(text: String) {
        commentEditor = commentEditor?.copy(text = text)
    }

    fun closeCommentEditor() {
        commentEditor = null
    }

    fun saveCommentEditor() {
        val editor = commentEditor ?: return
        val text = editor.text.trim()
        if (text.isEmpty()) {
            detailState = detailState?.copy(actionMessage = "评论不能为空")
            return
        }
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.commentGallery(
                        null,
                        DesktopBootstrap.get().http().client(),
                        EhUrl.getGalleryDetailUrl(editor.detail.gid, editor.detail.token),
                        text,
                        editor.commentId.toString(),
                    )
                }
            }
            withContext(Dispatchers.Swing) {
                if (ticket != detailRequest.generation) return@withContext
                result.fold(
                    onSuccess = { comments ->
                        editor.detail.comments = comments
                        detailState = detailState?.copy(
                            detail = editor.detail,
                            revision = (detailState?.revision ?: 0) + 1,
                            actionMessage = "评论已编辑",
                        )
                        commentEditor = null
                    },
                    onFailure = { error ->
                        detailState = detailState?.copy(
                            actionMessage = "编辑评论失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    },
                )
            }
        }
    }

    fun voteComment(detail: GalleryDetail, comment: GalleryComment, vote: Int) {
        if (!CoreSettings.isLogin()) {
            detailState = detailState?.copy(actionMessage = "请先登录后投票")
            return
        }
        if (detail.apiUid < 0 || detail.apiKey.isNullOrEmpty()) {
            detailState = detailState?.copy(actionMessage = "缺少 API 密钥，无法投票")
            return
        }
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.voteComment(
                        null,
                        DesktopBootstrap.get().http().client(),
                        detail.apiUid,
                        detail.apiKey,
                        detail.gid,
                        detail.token,
                        comment.id,
                        vote,
                    )
                }
            }
            withContext(Dispatchers.Swing) {
                if (ticket != detailRequest.generation) return@withContext
                result.fold(
                    onSuccess = { voted ->
                        comment.score = voted.score
                        if (vote > 0) {
                            comment.voteUpEd = voted.vote != 0
                            comment.voteDownEd = false
                        } else {
                            comment.voteDownEd = voted.vote != 0
                            comment.voteUpEd = false
                        }
                        detailState = detailState?.copy(
                            detail = detail,
                            revision = (detailState?.revision ?: 0) + 1,
                            actionMessage = if (voted.vote != 0) "投票成功" else "已取消投票",
                        )
                    },
                    onFailure = { error ->
                        detailState = detailState?.copy(
                            actionMessage = "投票失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    },
                )
            }
        }
    }

    fun removeCommentLocal(detail: GalleryDetail, comment: GalleryComment) {
        val list = detail.comments?.comments ?: return
        val remaining = list.filter { it.id != comment.id }.toTypedArray()
        detail.comments?.comments = remaining
        detailState = detailState?.copy(
            detail = detail,
            revision = (detailState?.revision ?: 0) + 1,
            actionMessage = "已从当前列表移除（刷新后会恢复）",
        )
    }

    fun loadMoreComments(detail: GalleryDetail) {
        detailState = detailState?.copy(actionMessage = "正在加载全部评论…")
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.getGalleryDetail(
                        null,
                        DesktopBootstrap.get().http().client(),
                        EhUrl.getGalleryDetailUrl(detail.gid, detail.token, 0, true),
                    )
                }
            }
            withContext(Dispatchers.Swing) {
                if (ticket != detailRequest.generation) return@withContext
                result.fold(
                    onSuccess = { fresh ->
                        if (fresh.comments != null) {
                            detail.comments = fresh.comments
                        }
                        detailState = detailState?.copy(
                            detail = detail,
                            revision = (detailState?.revision ?: 0) + 1,
                            actionMessage = "全部评论已加载",
                        )
                    },
                    onFailure = { error ->
                        detailState = detailState?.copy(
                            actionMessage = "加载评论失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    },
                )
            }
        }
    }

    fun toggleLocalFavorite(detail: GalleryDetail) {
        val adding = !detailLocalFavorite
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val favorites = DesktopBootstrap.get().repositories.localFavorites()
                    if (adding) {
                        favorites.add(LocalFavoriteInfo(detail.gid).apply {
                            token = detail.token
                            title = detail.title
                            titleJpn = detail.titleJpn
                            thumb = detail.thumb
                            category = detail.category
                            posted = detail.posted
                            uploader = detail.uploader
                            rating = detail.rating
                            simpleLanguage = detail.simpleLanguage
                            pages = detail.pages
                            time = System.currentTimeMillis()
                        })
                    } else {
                        favorites.remove(detail.gid)
                    }
                }
            }
            withContext(Dispatchers.Swing) {
                if (ticket != detailRequest.generation) return@withContext
                result.fold(
                    onSuccess = {
                        detailLocalFavorite = adding
                        detailState = detailState?.copy(
                            actionMessage = if (adding) "已加入本地收藏" else "已取消本地收藏",
                        )
                    },
                    onFailure = { error ->
                        detailState = detailState?.copy(
                            actionMessage = "本地收藏失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    },
                )
            }
        }
    }

    fun rateGallery(detail: GalleryDetail, stars: Int) {
        if (!CoreSettings.isLogin()) {
            detailState = detailState?.copy(actionMessage = "请先登录后评分")
            return
        }
        if (detail.apiUid < 0 || detail.apiKey.isNullOrEmpty()) {
            detailState = detailState?.copy(actionMessage = "缺少评分密钥，请重新打开详情")
            return
        }
        detailState = detailState?.copy(actionMessage = "提交评分 $stars 星…")
        val ticket = detailRequest.generation
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EhEngine.rateGallery(
                        null,
                        DesktopBootstrap.get().http().client(),
                        detail.apiUid,
                        detail.apiKey,
                        detail.gid,
                        detail.token,
                        stars.toFloat(),
                    )
                }
            }
            withContext(Dispatchers.Swing) {
                if (ticket != detailRequest.generation) return@withContext
                result.fold(
                    onSuccess = { rated ->
                        detail.rating = rated.rating
                        detail.ratingCount = rated.ratingCount
                        detailState = detailState?.copy(
                            detail = detail,
                            revision = (detailState?.revision ?: 0) + 1,
                            actionMessage = "评分成功：${rated.rating}（${rated.ratingCount} 人）",
                        )
                    },
                    onFailure = { error ->
                        detailState = detailState?.copy(
                            actionMessage = "评分失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    },
                )
            }
        }
    }

    fun openArchiveDialog(detail: GalleryDetail) {
        if (detailState?.detail !== detail || route !is Route.Detail) return
        if (archiveTask?.status == ArchiveTaskStatus.DONE || archiveTask?.status == ArchiveTaskStatus.CANCELLED) {
            archiveTask = null
        }
        archiveDialog.open(detail)
    }

    fun retryArchiveStorage() {
        archiveTask = archiveController.retryStorage()
        canStartArchiveDownload = archiveController.canStart
    }

    fun pauseArchiveDownload() = archiveController.pause()

    fun resumeArchiveDownload() = archiveController.resume()

    fun cancelArchiveDownload() = archiveController.cancel()

    private suspend fun runArchiveTask(task: ArchiveTask) {
        val target = withContext(Dispatchers.IO) {
            check(DesktopBootstrap.get().repositories.pendingInstall() == null) {
                "正在重下或替换画廊，请稍后重试。若任务已结束，请从托盘退出并重启以恢复文件。"
            }
            archiveTarget(task).also { verifyArchiveDirectory(it) }
        }
        val zip = requireNotNull(archiveStore.zipPath(task)) { "归档临时路径无效" }
        if (!task.archiveReady || !Files.isRegularFile(zip) || Files.size(zip) != task.downloadedBytes) {
            task.archiveReady = false
            coroutineScope {
                // Cancel this attempt's synchronous requests, including the form POST in EhEngine.
                val calls = ReaderHttpCalls(DesktopBootstrap.get().http().client())
                val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        calls.close()
                    }
                }
                try {
                    downloadArchiveTaskFile(task, target, zip, calls.client)
                } finally {
                    watcher.cancel()
                }
            }
            task.archiveReady = true
        }

        task.status = ArchiveTaskStatus.EXTRACTING
        task.message = "解压归档…"
        archiveController.publish(task)
        archiveController.checkpoint(task)

        val detail = task.toGalleryDetail()
        withContext(Dispatchers.IO) {
            val platform = DesktopBootstrap.get()
            check(archiveTarget(task) == target) { "下载目录已更改，请重新下载归档" }
            val count = installArchive(
                zip, target, task.pages, platform.repositories, task.id, platform.currentDownloadDirectory(), task.gid,
                checkActive = { ensureActive() },
            ) { pages ->
                saveArchiverDownload(detail, pages, task.origin)
                upsertLibraryFromArchiveTask(task, pages, detail)
            }
            task.pages = count
            task.status = ArchiveTaskStatus.DONE
            task.message = "完成：已解压 $count 页"
            task.downloadedBytes = if (task.totalBytes > 0) task.totalBytes else task.downloadedBytes
        }
    }

    private fun archiveTarget(task: ArchiveTask): java.nio.file.Path {
        val storage = DesktopBootstrap.get().storage()
        val dir = SpiderDen.getGalleryDownloadDir(storage, task.toGalleryDetail()) as NioStorageRef
        val root = (storage.downloadDir() as NioStorageRef).path.toAbsolutePath().normalize()
        val target = dir.path.toAbsolutePath().normalize()
        checkGalleryDirectory(root, target)
        return target
    }

    private suspend fun downloadArchiveTaskFile(
        task: ArchiveTask,
        target: java.nio.file.Path,
        temp: java.nio.file.Path,
        client: okhttp3.OkHttpClient,
    ) {
        withContext(Dispatchers.IO) { verifyArchiveDirectory(temp.parent) }
        val dltype = if (task.origin) "org" else "res"
        val dlcheck = if (task.origin) "Download Original Archive" else "Download Resample Archive"
        val directUrl = withContext(Dispatchers.IO) {
            EhEngine.downloadArchiver(null, client, task.formUrl, task.archiveUrl, dltype, dlcheck)
        } ?: throw IllegalStateException("无法获取归档下载地址")

        val resume = withContext(Dispatchers.IO) {
            if (Files.isRegularFile(temp)) Files.size(temp) else 0L
        }
        val base = withContext(Dispatchers.IO) { EhRequestBuilder(directUrl, task.archiveUrl).build() }
        val request = if (resume > 0) {
            base.newBuilder().header("Range", "bytes=$resume-").build()
        } else {
            base
        }

        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                if (response.code() == 416) {
                    Files.deleteIfExists(temp)
                    throw IllegalStateException("归档续传失败（HTTP 416），请重新开始")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("归档下载失败：HTTP ${response.code()}")
                }
                val body = response.body() ?: throw IllegalStateException("归档响应为空")
                val append = resume > 0 && response.code() == 206
                val startBytes = if (append) resume else 0L
                if (!append) {
                    Files.deleteIfExists(temp)
                }
                val length = body.contentLength()
                val total = if (length > 0) startBytes + length else -1L
                if (total > 0) {
                    checkArchiveDiskSpace(target, total, temp)
                }
                task.totalBytes = total
                task.downloadedBytes = startBytes

                FileOutputStream(temp.toFile(), append).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = startBytes
                        var lastUpdate = 0L
                        var lastPersist = 0L
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            DownloadRateLimiter.acquire(read)
                            ensureActive()
                            output.write(buffer, 0, read)
                            copied += read
                            task.downloadedBytes = copied
                            if (total > 0) task.totalBytes = total
                            val now = System.currentTimeMillis()
                            if (now - lastUpdate > 250) {
                                lastUpdate = now
                                archiveController.publish(task)
                            }
                            if (now - lastPersist > 2000) {
                                lastPersist = now
                                archiveController.checkpoint(task)
                            }
                        }
                        task.downloadedBytes = copied
                        if (total <= 0) task.totalBytes = copied
                    }
                }
                archiveController.checkpoint(task)
            }
        }
    }

    private fun checkArchiveDiskSpace(target: java.nio.file.Path, total: Long, temp: java.nio.file.Path) {
        val margin = 100L * 1024 * 1024
        val tempStore = Files.getFileStore(temp.parent)
        val targetStore = Files.getFileStore(target)
        val need = total + margin
        if (tempStore == targetStore) {
            if (tempStore.usableSpace < total * 2 + margin) {
                throw IllegalStateException(
                    "磁盘空间不足：需要约 ${formatBytes(total * 2 + margin)}，" +
                        "剩余 ${formatBytes(tempStore.usableSpace)}",
                )
            }
        } else {
            if (tempStore.usableSpace < need) {
                throw IllegalStateException(
                    "临时目录空间不足：需要约 ${formatBytes(need)}，" +
                        "剩余 ${formatBytes(tempStore.usableSpace)}",
                )
            }
            if (targetStore.usableSpace < need) {
                throw IllegalStateException(
                    "下载目录空间不足：需要约 ${formatBytes(need)}，" +
                        "剩余 ${formatBytes(targetStore.usableSpace)}",
                )
            }
        }
    }

    private fun ArchiveTask.toGalleryDetail(): GalleryDetail = GalleryDetail().apply {
        gid = this@toGalleryDetail.gid
        token = this@toGalleryDetail.token
        title = this@toGalleryDetail.title
        titleJpn = this@toGalleryDetail.titleJpn
        thumb = this@toGalleryDetail.thumb
        category = this@toGalleryDetail.category
        posted = this@toGalleryDetail.posted
        uploader = this@toGalleryDetail.uploader
        rating = this@toGalleryDetail.rating
        simpleLanguage = this@toGalleryDetail.simpleLanguage
        archiveUrl = this@toGalleryDetail.archiveUrl
    }

    private fun upsertLibraryFromArchiveTask(task: ArchiveTask, count: Int, detail: GalleryDetail) {
        val repos = DesktopBootstrap.get().repositories
        val dirname = repos.downloads().getDirname(task.gid)
        val item = repos.library().get(task.gid) ?: LibraryItem(task.gid)
        val now = System.currentTimeMillis()
        item.token = detail.token
        item.title = detail.title
        item.titleJpn = detail.titleJpn
        item.thumb = detail.thumb
        item.category = detail.category
        item.posted = detail.posted
        item.uploader = detail.uploader
        item.rating = detail.rating
        item.simpleLanguage = detail.simpleLanguage
        item.pages = count
        item.total = count
        item.sourceType = LibraryItem.SOURCE_DOWNLOAD
        item.sourcePath = dirname
        item.downloadDirname = dirname
        item.label = "Archiver"
        item.imageMode = if (task.origin) {
            DownloadInfo.IMAGE_MODE_ORIGIN
        } else {
            DownloadInfo.IMAGE_MODE_NORMAL
        }
        if (item.addedTime <= 0) item.addedTime = now
        if (item.lastReadTime <= 0) item.lastReadTime = now
        repos.library().upsert(item)
    }

    private fun saveArchiverDownload(detail: GalleryDetail, count: Int, origin: Boolean) {
        val info = DownloadInfo(detail.gid).apply {
            token = detail.token
            title = detail.title
            titleJpn = detail.titleJpn
            thumb = detail.thumb
            category = detail.category
            posted = detail.posted
            uploader = detail.uploader
            rating = detail.rating
            simpleLanguage = detail.simpleLanguage
            pages = count
            total = count
            downloaded = count
            finished = count
            state = DownloadInfo.STATE_FINISH
            label = "Archiver"
            time = System.currentTimeMillis()
            imageMode = if (origin) DownloadInfo.IMAGE_MODE_ORIGIN else DownloadInfo.IMAGE_MODE_NORMAL
        }
        DesktopBootstrap.get().repositories.downloads().upsert(info)
        DesktopBootstrap.get().repositories.downloads()
            .upsertLabel(DownloadLabel("Archiver", System.currentTimeMillis()))
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "?"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        return String.format(Locale.US, "%.1f MB", kb / 1024.0)
    }

    fun openArchive(path: java.nio.file.Path) {
        val handle = try {
            if (path.fileName?.toString()?.endsWith(".7z", ignoreCase = true) == true) {
                SevenZipArchiveHandle(path)
            } else {
                ZipArchiveHandle(path)
            }
        } catch (e: Throwable) {
            return
        }
        val entries = try {
            handle.entries()
        } catch (e: Throwable) {
            handle.close()
            return
        }
        if (entries.isEmpty()) {
            handle.close()
            return
        }

        val backRoute = route
        val info = GalleryInfo().apply {
            gid = path.toString().hashCode().toLong().let { if (it < 0) -it else it }
            title = path.fileName?.toString() ?: "archive"
            pages = entries.size
        }
        resetReader()
        val archiveProgressKey = "archive_progress_" + Integer.toHexString(path.toString().hashCode())
        val session = ReaderSession(scope, info.gid, false, archive = handle, archiveProgressKey = archiveProgressKey)
        val pages = entries.mapIndexed { index, entry -> ReaderPage(index, null, entry) }
        val saved = DesktopBootstrap.get().settings().getInt(archiveProgressKey, 0).coerceIn(0, pages.lastIndex)
        route = Route.Reader(info, backRoute)
        readerState = ReaderUiState(
            session = session,
            info = info,
            pages = pages,
            index = saved,
            loading = true,
            archive = true,
        )
        val sourceType = if (path.fileName?.toString()?.endsWith(".7z", ignoreCase = true) == true) {
            LibraryItem.SOURCE_SEVEN_ZIP
        } else {
            LibraryItem.SOURCE_ZIP
        }
        val libraryItem = LibraryItem(info.gid).apply {
            this.title = info.title
            this.pages = entries.size
            total = entries.size
            this.sourceType = sourceType
            sourcePath = path.toAbsolutePath().toString()
            archiveUri = path.toUri().toString()
            addedTime = System.currentTimeMillis()
            lastReadTime = System.currentTimeMillis()
            lastPage = saved
        }
        scope.launchLibraryOperation(
            "保存归档到本地库", info.gid,
            isCurrent = { route is Route.Reader && readerState?.session === session },
            onFailure = { readerLibraryWarning = it },
        ) {
            DesktopBootstrap.get().repositories.library().upsert(libraryItem)
        }
        logger.info("archive opened: path={}, pages={}, index={}", path, pages.size, saved)
        loadReaderPage(saved)
    }

    fun openReader(info: GalleryInfo, detail: GalleryDetail? = null) {
        val backRoute = route
        route = Route.Reader(info, backRoute)
        startReader(info, detail)
    }

    private fun startReader(info: GalleryInfo, detail: GalleryDetail?) {
        resetReader()
        val platform = DesktopBootstrap.get()
        val origin = CoreSettings.getDownloadOriginImage()
        val calls = ReaderHttpCalls(platform.http().client())
        val session = ReaderSession(
            scope, info.gid, origin,
            queen = SpiderQueen(platform.storage(), info, calls.client, origin),
            httpCalls = calls,
        )
        readerState = ReaderUiState(
            session = session,
            info = info,
            pages = emptyList(),
            loading = true,
            mode = when (System.getenv("EHV_READER_MODE")?.lowercase()) {
                "double" -> ReaderMode.DOUBLE
                "continuous" -> ReaderMode.CONTINUOUS
                else -> if (System.getenv("EHV_READER_CONTINUOUS") == "1") {
                    ReaderMode.CONTINUOUS
                } else {
                    ReaderMode.SINGLE
                }
            },
            direction = if (System.getenv("EHV_READER_DIRECTION")?.equals("rtl", true) == true) {
                ReaderDirection.RTL
            } else {
                ReaderDirection.LTR
            },
        )
        session.prepare(onFailure = { error ->
            logger.warn("打开画廊失败 gid={}", info.gid, error)
            val current = readerState
            if (current?.session === session) {
                readerState = current.copy(
                    loading = false, error = "打开画廊失败：${error.message ?: error.javaClass.simpleName}",
                    retryOpen = { startReader(info, detail) },
                )
            }
        }) {
            val localPages = loadReaderPages(info)
            ensureActive()
            val localByIndex = localPages.associateBy { it.index }
            val total = if (info.pages > 0) {
                info.pages
            } else if (localPages.isNotEmpty()) {
                localPages.last().index + 1
            } else {
                0
            }
            check(total > 0) { "没有本地图片，且不知道总页数，无法在线阅读" }
            val pages = (0 until total).map { index -> ReaderPage(index, localByIndex[index]?.file) }
            val online = pages.any { it.file == null }
            if (online && detail != null) session.queen?.setDetail(detail)
            val saved = readReaderProgress(info, pages.size)
            val index = saved.coerceIn(0, pages.lastIndex)
            logger.info("reader opened: gid={}, pages={}, index={}", info.gid, pages.size, index)
            withContext(Dispatchers.Swing) {
                if (readerState?.session !== session) return@withContext
                readerState = ReaderUiState(
                    session = session,
                    info = info,
                    pages = pages,
                    index = index,
                    loading = true,
                    mode = readerState?.mode ?: ReaderMode.SINGLE,
                    direction = readerState?.direction ?: ReaderDirection.LTR,
                    fitMode = readerState?.fitMode ?: ReaderFitMode.FIT,
                    online = online,
                )
                loadReaderPage(index)
            }
        }
    }

    fun readerNext() {
        val state = readerState ?: return
        val step = if (state.mode == ReaderMode.DOUBLE) 2 else 1
        if (state.index < state.pages.lastIndex) {
            val target = (state.index + step).coerceAtMost(state.pages.lastIndex)
            loadReaderPage(target)
        }
    }

    fun readerPrev() {
        val state = readerState ?: return
        val step = if (state.mode == ReaderMode.DOUBLE) 2 else 1
        if (state.index > 0) {
            val target = (state.index - step).coerceAtLeast(0)
            loadReaderPage(target)
        }
    }

    fun readerGoTo(index: Int) {
        val state = readerState ?: return
        if (index in state.pages.indices && index != state.index) {
            if (state.mode == ReaderMode.CONTINUOUS) {
                saveReaderProgress(index)
            } else {
                loadReaderPage(index)
            }
        }
    }

    fun saveReaderProgress(index: Int) {
        val state = readerState ?: return
        if (index !in state.pages.indices) return
        val key = state.session.archiveProgressKey ?: progressKey(state.info.gid)
        DesktopBootstrap.get().settings().putInt(key, index)
        if (state.index != index) {
            readerState = state.copy(index = index)
        }
        val gid = state.info.gid
        // Timestamp the navigation event before IO dispatch, including multiple turns in one millisecond.
        val readTime = maxOf(System.currentTimeMillis(), lastProgressTime + 1)
        lastProgressTime = readTime
        scope.launchLibraryOperation(
            "保存本地库阅读进度", gid,
            isCurrent = {
                route is Route.Reader && readerState?.session === state.session && lastProgressTime == readTime
            },
            onFailure = { readerLibraryWarning = it },
            onSuccess = { updated: LibraryItem? ->
                if (updated != null) updateLibraryRows { it.withProgress(updated) }
            },
        ) {
            DesktopBootstrap.get().repositories.saveLibraryProgress(gid, index, readTime, state.archive)
        }
        if (state.session.archiveProgressKey != null) {
            return
        }
        val info = state.info
        progressSaveJob?.cancel()
        progressSaveJob = scope.launch {
            delay(300)
            withContext(Dispatchers.IO) { writeReaderProgress(info, index) }
        }
    }

    private fun readReaderProgress(info: GalleryInfo, total: Int): Int {
        val platform = DesktopBootstrap.get()
        val dir = SpiderDen.getExistingGalleryDownloadDir(platform.storage(), info)
        if (dir != null) {
            // readHeader already handles absent or unreadable metadata. Directory
            // violations must reach the same failure boundary as page enumeration.
            val header = SpiderInfo.readHeader(dir.child(SpiderInfo.SPIDER_INFO_FILENAME))
            if (header != null && header.startPage in 1 until total) return header.startPage
        }
        return platform.settings().getInt(progressKey(info.gid), 0)
    }

    private fun writeReaderProgress(info: GalleryInfo, index: Int) {
        val platform = DesktopBootstrap.get()
        try {
            val dir = SpiderDen.getExistingGalleryDownloadDir(platform.storage(), info) ?: return
            val file = dir.child(SpiderInfo.SPIDER_INFO_FILENAME)
            SpiderInfo.saveProgress(file, info, index)
        } catch (e: Exception) {
            logger.warn("无法保存画廊 {} 的 .ehviewer 阅读进度", info.gid, e)
        }
    }

    fun toggleReaderContinuous() {
        val state = readerState ?: return
        val next = if (state.mode == ReaderMode.CONTINUOUS) ReaderMode.SINGLE else ReaderMode.CONTINUOUS
        logger.info("reader mode={}", next)
        switchReaderMode(state, next)
    }

    fun cycleReaderMode() {
        val state = readerState ?: return
        val modes = ReaderMode.entries
        val next = modes[(state.mode.ordinal + 1) % modes.size]
        logger.info("reader mode={}", next)
        switchReaderMode(state, next)
    }

    private fun switchReaderMode(state: ReaderUiState, next: ReaderMode) {
        state.session.pageJob?.cancel()
        readerState = state.copy(mode = next, bitmap = null, loading = false, error = null)
        if (next == ReaderMode.SINGLE) loadReaderPage(state.index)
    }

    fun toggleReaderDirection() {
        val state = readerState ?: return
        val next = if (state.direction == ReaderDirection.LTR) ReaderDirection.RTL else ReaderDirection.LTR
        logger.info("reader direction={}", next)
        readerState = state.copy(direction = next)
    }

    fun cycleReaderFitMode() {
        val state = readerState ?: return
        val modes = ReaderFitMode.entries
        val next = modes[(state.fitMode.ordinal + 1) % modes.size]
        logger.info("reader fit mode={}", next)
        readerState = state.copy(fitMode = next)
    }

    fun closeReader() {
        val backRoute = (route as? Route.Reader)?.backRoute ?: Route.Downloads
        resetReader()
        route = backRoute
    }

    fun ensureReaderPage(index: Int) {
        val state = readerState ?: return
        if (index !in state.pages.indices || readerPageBitmaps[index] != null) {
            return
        }
        val session = state.session
        if (!session.loading.add(index)) return
        session.scope.launch {
            try {
                val result = decodeReaderPage(session, state.pages[index])
                if (readerState?.session !== session) return@launch
                if (result.bitmap != null) {
                    readerPageBitmaps[index] = result.bitmap
                    readerPageDimensions[index] = IntSize(result.bitmap.width, result.bitmap.height)
                    readerPageErrors.remove(index)
                    trimReaderPages(index)
                } else {
                    readerPageErrors[index] = result.error ?: "加载失败"
                }
            } finally {
                session.loading.remove(index)
            }
        }
    }

    fun retryReaderPage(index: Int) {
        val state = readerState ?: return
        state.retryOpen?.let { return it() }
        if (index !in state.pages.indices) return
        state.session.cache.remove(index)
        readerPageBitmaps.remove(index)
        readerPageErrors.remove(index)
        when (state.mode) {
            ReaderMode.CONTINUOUS -> ensureReaderPage(index)
            ReaderMode.DOUBLE -> {
                ensureReaderPage(index)
                (index + 1).takeIf { it <= state.pages.lastIndex }?.let { ensureReaderPage(it) }
            }
            ReaderMode.SINGLE -> loadReaderPage(index)
        }
    }

    private fun trimReaderPages(center: Int) {
        if (readerPageBitmaps.size <= 12) {
            return
        }
        val farthest = readerPageBitmaps.keys.maxByOrNull { kotlin.math.abs(it - center) } ?: return
        if (farthest != center) {
            readerPageBitmaps.remove(farthest)
        }
    }

    private fun loadReaderPage(index: Int) {
        val state = readerState ?: return
        if (index !in state.pages.indices) return
        val session = state.session
        session.pageJob?.cancel()
        saveReaderProgress(index)
        // Double and continuous layouts request their visible pages via ensureReaderPage.
        if (state.mode != ReaderMode.SINGLE) {
            readerState = state.copy(index = index, bitmap = null, loading = false, error = null)
            return
        }
        val cached = session.cache[index] ?: readerPageBitmaps[index]
        readerState = state.copy(index = index, bitmap = cached, loading = cached == null, error = null)
        if (cached != null) {
            preloadReaderPages(state, index)
            return
        }
        session.pageJob = session.scope.launch {
            val result = decodeReaderPage(session, state.pages[index])
            if (readerState?.session !== session || readerState?.index != index) return@launch
            val bitmap = result.bitmap
            if (bitmap != null) {
                readerPageDimensions[index] = IntSize(bitmap.width, bitmap.height)
            }
            readerState = readerState?.copy(
                bitmap = bitmap,
                loading = false,
                error = if (bitmap == null) result.error ?: "图片加载失败" else null,
            )
            preloadReaderPages(state, index)
        }
    }

    private fun preloadReaderPages(state: ReaderUiState, index: Int) {
        if (state.online) return
        val session = state.session
        for (offset in intArrayOf(1, -1, 2, -2)) {
            val target = index + offset
            if (target !in state.pages.indices || session.cache[target] != null) continue
            session.scope.launch {
                decodeReaderPage(session, state.pages[target])
            }
        }
    }

    private fun loadReaderPages(info: GalleryInfo): List<ReaderPage> {
        val platform = DesktopBootstrap.get()
        val dir = SpiderDen.getExistingGalleryDownloadDir(platform.storage(), info) ?: return emptyList()
        val children = (dir as NioStorageRef).regularFiles()
        val extensions = setOf("jpg", "jpeg", "png", "gif", "webp")
        return children
            .filter { it.name().substringAfterLast('.', "").lowercase() in extensions }
            .mapNotNull { file ->
                val match = PAGE_FILE_PATTERN.find(file.name()) ?: return@mapNotNull null
                val number = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                ReaderPage(number - 1, file)
            }
            .groupBy { it.index }
            .values.map { copies ->
                // A repaired page can have a different extension from the damaged original.
                if (copies.size == 1) copies.first()
                else copies.firstOrNull { it.file?.isCompleteImage == true } ?: copies.first()
            }
            .sortedBy { it.index }
    }

    private suspend fun decodeReaderPage(session: ReaderSession, page: ReaderPage): DecodeResult =
        session.page(page.index) {
            try {
                val bitmap = when {
                    page.archiveEntry != null -> {
                        val archive = checkNotNull(session.archive) { "归档已关闭" }
                        session.decodeLocal({ synchronized(archive) { archive.read(page.archiveEntry) } }, ::decodeSkiaBitmap)
                    }
                    page.file != null -> session.decodeLocal({ page.file.openInputStream().use { it.readBytes() } }, ::decodeSkiaBitmap)
                    else -> session.decodeOnline(page.index, ::decodeSkiaBitmap)
                }
                DecodeResult(bitmap, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                DecodeResult(null, describeReaderError(e))
            }
        }

    private fun decodeSkiaBitmap(bytes: ByteArray): ImageBitmap {
        val source = org.jetbrains.skia.Image.makeFromEncoded(bytes)
        val maxDimension = 2048
        val width = source.width
        val height = source.height
        if (maxOf(width, height) <= maxDimension) {
            return source.toComposeImageBitmap()
        }
        val scale = maxDimension.toFloat() / maxOf(width, height)
        val targetWidth = (width * scale).toInt().coerceAtLeast(1)
        val targetHeight = (height * scale).toInt().coerceAtLeast(1)
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(targetWidth, targetHeight)
        surface.canvas.drawImageRect(
            source,
            org.jetbrains.skia.Rect.makeWH(width.toFloat(), height.toFloat()),
            org.jetbrains.skia.Rect.makeWH(targetWidth.toFloat(), targetHeight.toFloat()),
        )
        return surface.makeImageSnapshot().toComposeImageBitmap()
    }

    private fun describeReaderError(e: Throwable): String = when (e) {
        is Image509Exception -> "图片服务器 509（配额限制），请稍后重试"
        is java.net.SocketTimeoutException -> "网络超时，请重试"
        is java.io.IOException -> e.message ?: "网络错误，请重试"
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun progressKey(gid: Long): String = "reader_progress_$gid"

    private companion object {
        val PAGE_FILE_PATTERN = Regex("""^(\d+)\.\w+$""")
    }

    fun loadHistory() {
        route = Route.History
        loadLocalList("历史") {
            DesktopBootstrap.get().repositories.history().getAll()
        }
    }

    fun clearHistory() {
        val ticket = listRequest.generation
        scope.launch {
            withContext(Dispatchers.IO) {
                DesktopBootstrap.get().repositories.history().clear()
            }
            withContext(Dispatchers.Swing) {
                if (route == Route.History && ticket == listRequest.generation) loadHistory()
            }
        }
    }

    fun downloadDirectoryChanged() {
        resetReader()
        libraryRequest.cancel()
        resolutionScanJob?.cancel()
        resolutionScanJob = null
        libraryScanCache.clear()
        resolutionCache.clear()
        downloadResolutions = emptyMap()
        refreshDownloads()
        refreshLibrary()
    }

    fun loadLibrary() {
        clearDetail()
        route = Route.Library
        refreshLibrary()
    }

    private fun refreshLibrary() {
        libraryRefreshDebounceJob?.cancel()
        libraryRefreshDebounceJob = null
        val initialLabelRevision = labelRevision
        val platform = DesktopBootstrap.get()
        val repos = platform.repositories
        libraryState = libraryState.copy(loading = true, error = null, fileScanProgress = null)
        libraryRequest.start({
            repos.syncFinishedDownloadsToLibrary { gid -> platform.settings().getInt(progressKey(gid), 0) }
            val (items, damaged) = repos.librarySnapshot()
            val tags = repos.tagCache().getAll().associate { it.gid to it.toTagList() }
            val labels = repos.downloads().getLabels().mapNotNull { it.label }
            val targets = items.count { it.sourceType == LibraryItem.SOURCE_DOWNLOAD }
            val cachedMissing = items.asSequence()
                .filter { it.sourceType == LibraryItem.SOURCE_DOWNLOAD && libraryScanCache[it.gid]?.needsCompletion == true }
                .map { it.gid }
                .toSet()
            LibraryLoadResult(items, tags, labels, targets, cachedMissing, damaged)
        }) { result ->
            result.onSuccess { loaded ->
                val generation = libraryRequest.generation
                mergeLibrarySnapshot(
                    loaded.items, libraryState.items, libraryDetailItem,
                    labelsEdited = initialLabelRevision != labelRevision,
                )
                libraryState = libraryState.copy(
                    loading = false,
                    items = loaded.items,
                    tags = loaded.tags,
                    error = loaded.damaged.takeIf { it.isNotEmpty() }?.let { ids ->
                        "已跳过 ${ids.size} 条损坏的本地库记录，原数据已保留。gid ${ids.joinToString(limit = 5)}"
                    },
                    missingLocalIds = loaded.cachedMissing,
                    fileScanProgress = if (loaded.targets > 0) FileScanProgress(0, loaded.targets) else null,
                )
                if (initialLabelRevision == labelRevision) downloadLabels = loaded.labels
                libraryDetailItem?.let { detail ->
                    libraryDetailItem = loaded.items.firstOrNull { it.gid == detail.gid }
                }
                logger.info("library loaded: {} items", loaded.items.size)
                if (loaded.targets > 0) {
                    // This launch is a child of the accepted request, not the view model scope.
                    launch(Dispatchers.IO) {
                        scanLibraryLocalState(repos, loaded.items, generation)
                    }
                }
            }.onFailure { error ->
                logger.error("library load failed", error)
                libraryState = libraryState.copy(
                    loading = false,
                    error = "加载本地库失败：${error.message ?: error.javaClass.simpleName}",
                    fileScanProgress = null,
                )
            }
        }
    }

    /** Scan downloaded pages off the UI thread and publish progress in batches. */
    private suspend fun scanLibraryLocalState(
        repos: SqliteRepositories,
        items: List<LibraryItem>,
        generation: Long,
    ) {
        val targets = items.filter { it.sourceType == LibraryItem.SOURCE_DOWNLOAD }
        val downloadInfos = runCatching {
            repos.downloads().getAll().associateBy { it.gid }
        }.getOrDefault(emptyMap())
        val missing = HashSet<Long>()
        val pendingWrites = ArrayList<LibraryItem>()
        var lastPublish = 0L

        fun flushPending() {
            if (pendingWrites.isEmpty() || generation != libraryRequest.generation) return
            val batch = ArrayList(pendingWrites)
            pendingWrites.clear()
            runCatching {
                repos.inTransaction {
                    for (item in batch) {
                        if (generation != libraryRequest.generation) break
                        // A repair or replacement may have committed since the scan started.
                        val current = repos.library().get(item.gid) ?: continue
                        if (current.imageMode == DownloadInfo.IMAGE_MODE_UNKNOWN) {
                            current.imageMode = item.imageMode
                            repos.library().upsert(current)
                        }
                    }
                }
            }.onFailure { logger.warn("library image-mode persist failed", it) }
        }

        var scanError: String? = null
        try {
            for ((index, item) in targets.withIndex()) {
                coroutineContext.ensureActive()
                if (generation != libraryRequest.generation) return
                val scan = runCatching {
                    scanLocalLibraryItem(item, downloadInfos[item.gid], reuseVerifiedPages = true, generation = generation)
                }.onFailure { e ->
                    if (e is CancellationException) throw e
                    libraryScanCache.remove(item.gid)
                    missing.remove(item.gid)
                    logger.warn("画廊目录检查失败 gid={}", item.gid, e)
                    scanError = "画廊 ${item.gid} 检查失败：${e.message}"
                }.getOrNull()
                coroutineContext.ensureActive()
                if (generation != libraryRequest.generation) return
                if (scan != null) {
                    if (scan.needsCompletion) missing.add(item.gid) else missing.remove(item.gid)
                    scan.resolvedImageMode?.let { mode ->
                        if (item.imageMode == DownloadInfo.IMAGE_MODE_UNKNOWN) {
                            item.imageMode = mode
                            pendingWrites.add(item)
                        }
                    }
                    if (pendingWrites.size >= 64) flushPending()
                }
                val done = index + 1
                val now = System.currentTimeMillis()
                if (done == targets.size || now - lastPublish >= 100L) {
                    lastPublish = now
                    val snapshot = missing.toSet()
                    val progress = if (done == targets.size) null else FileScanProgress(done, targets.size)
                    withContext(Dispatchers.Swing) {
                        if (generation == libraryRequest.generation) {
                            libraryState = libraryState.copy(
                                missingLocalIds = snapshot,
                                fileScanProgress = progress,
                            )
                        }
                    }
                }
            }
            flushPending()
            logger.info(
                "library local scan finished: targets={}, missingOrUnknown={}",
                targets.size,
                missing.size,
            )
            withContext(Dispatchers.Swing) {
                if (generation == libraryRequest.generation) {
                    libraryState = libraryState.copy(
                        missingLocalIds = missing.toSet(),
                        message = scanError ?: libraryState.message,
                        fileScanProgress = null,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("library local scan failed", e)
            withContext(Dispatchers.Swing) {
                if (generation == libraryRequest.generation) {
                    libraryState = libraryState.copy(
                        missingLocalIds = missing.toSet(),
                        fileScanProgress = null,
                    )
                }
            }
        } finally {
            flushPending()
        }
    }

    private fun scanLocalLibraryItem(
        item: LibraryItem,
        downloadInfo: DownloadInfo?,
        reuseVerifiedPages: Boolean = false,
        generation: Long = libraryRequest.generation,
    ): LibraryLocalScan {
        val platform = DesktopBootstrap.get()
        val storage = platform.storage()
        val knownPages = maxOf(item.pages, downloadInfo?.pages ?: 0).coerceAtLeast(0)
        val dir = SpiderDen.getExistingGalleryDownloadDir(storage, item)
        val cached = libraryScanCache[item.gid]
        val (fp, presentPages) = LibraryLocalFiles.scan(dir) { fingerprint ->
            // An explicit repair always reads page headers and tails.
            cached?.takeIf {
                reuseVerifiedPages && it.knownPages == knownPages && it.fingerprint == fingerprint &&
                    (item.ignoreDamagedPages || !it.needsCompletion)
            }?.presentPages
        }
        val missingPages = LibraryLocalFiles.missingPages(knownPages, presentPages)
        val needsCompletion = !item.ignoreDamagedPages &&
            LibraryLocalFiles.needsCompletion(item.sourceType, knownPages, presentPages, missingPages)
        var mode: Int? = when (item.imageMode) {
            DownloadInfo.IMAGE_MODE_MIXED -> DownloadInfo.IMAGE_MODE_MIXED
            DownloadInfo.IMAGE_MODE_ORIGIN -> DownloadInfo.IMAGE_MODE_ORIGIN
            DownloadInfo.IMAGE_MODE_NORMAL -> DownloadInfo.IMAGE_MODE_NORMAL
            else -> null
        }
        if (mode == null && cached?.fingerprint == fp) {
            mode = cached.resolvedImageMode
        }
        if (mode == null && item.sourceType == LibraryItem.SOURCE_DOWNLOAD && presentPages.isNotEmpty()) {
            val resolution = probeResolution(item, presentPages.minOrNull() ?: 0)
            val width = resolution?.substringBefore('×')?.toIntOrNull()
            mode = when {
                width == null -> null
                width > 1280 -> DownloadInfo.IMAGE_MODE_ORIGIN
                else -> DownloadInfo.IMAGE_MODE_NORMAL
            }
        }
        return LibraryLocalScan(
            fingerprint = fp,
            knownPages = knownPages,
            presentPages = presentPages,
            missingPages = missingPages,
            needsCompletion = needsCompletion,
            resolvedImageMode = mode,
        ).also { scan ->
            libraryScanCache.compute(item.gid) { _, previous ->
                if (generation == libraryRequest.generation && storage === platform.storage()) scan else previous
            }
        }
    }

    fun refreshLibraryTags() {
        scope.launch {
            withContext(Dispatchers.Swing) {
                libraryState = libraryState.copy(
                    message = "正在检查需要补全标签的条目…",
                    tagProgress = TagCompletionProgress(0, 0),
                )
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repos = DesktopBootstrap.get().repositories
                    val client = DesktopBootstrap.get().http().client()
                    val candidates = repos.library().getAll().filter {
                        it.sourceType == LibraryItem.SOURCE_DOWNLOAD &&
                            !it.token.isNullOrEmpty() &&
                            repos.tagCache().get(it.gid) == null
                    }
                    var succeeded = 0
                    var skipped = 0
                    if (candidates.isNotEmpty()) {
                        withContext(Dispatchers.Swing) {
                            libraryState = libraryState.copy(
                                message = "正在补全画廊标签：0 / ${candidates.size}",
                                tagProgress = TagCompletionProgress(0, candidates.size),
                            )
                        }
                    }
                    for ((index, item) in candidates.withIndex()) {
                        val detail = runCatching {
                            EhEngine.getGalleryDetail(
                                null,
                                client,
                                EhUrl.getGalleryDetailUrl(item.gid, item.token),
                            )
                        }.getOrNull()
                        if (detail?.tags != null) {
                            repos.tagCache().put(GalleryTags.fromGroups(item.gid, detail.tags))
                            succeeded++
                        } else {
                            skipped++
                        }
                        val done = index + 1
                        withContext(Dispatchers.Swing) {
                            libraryState = libraryState.copy(
                                message = "正在补全画廊标签：$done / ${candidates.size}",
                                tagProgress = TagCompletionProgress(done, candidates.size),
                            )
                        }
                    }
                    Triple(
                        repos.tagCache().getAll().associate { it.gid to it.toTagList() },
                        succeeded,
                        skipped,
                    )
                }
            }
            withContext(Dispatchers.Swing) {
                result.fold(
                    onSuccess = { (tags, succeeded, skipped) ->
                        libraryState = libraryState.copy(
                            tags = tags,
                            tagProgress = null,
                            message = if (succeeded == 0 && skipped == 0) {
                                "没有需要补全标签的条目（现有缓存 ${tags.size} 条）"
                            } else {
                                "画廊标签补全完成：成功 $succeeded 条，跳过 $skipped 条（已下架或无法获取）"
                            },
                        )
                    },
                    onFailure = { error ->
                        libraryState = libraryState.copy(
                            tagProgress = null,
                            message = "标签补全失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    },
                )
            }
        }
    }

    fun openLibraryItem(item: LibraryItem) {
        if (item.sourceType == LibraryItem.SOURCE_DOWNLOAD) {
            openReader(item)
        } else {
            val path = item.sourcePath?.let { java.nio.file.Paths.get(it) }
            if (path != null && java.nio.file.Files.exists(path)) {
                openArchive(path)
            } else {
                libraryState = libraryState.copy(error = "归档文件不存在：${item.sourcePath}")
            }
        }
    }

    fun openLibraryDetail(item: LibraryItem) {
        logger.info("library detail opened: gid={}, title={}", item.gid, item.title)
        libraryDetailBackRoute = route
        libraryDetailItem = item
        route = Route.LibraryDetail(item.gid)
        libraryDetailError = null
        val request = ++libraryDetailRequestId
        scope.launchLibraryOperation(
            "刷新本地库详情", item.gid,
            isCurrent = {
                request == libraryDetailRequestId && route == Route.LibraryDetail(item.gid) && libraryDetailItem === item
            },
            onFailure = { libraryDetailError = it },
            onSuccess = { fresh: LibraryItem? -> if (fresh != null) libraryDetailItem = fresh },
        ) {
            DesktopBootstrap.get().repositories.library().get(item.gid)
        }
    }

    fun backFromLibraryDetail() {
        libraryDetailItem = null
        route = libraryDetailBackRoute
    }

    fun openOnlineDetailFromLibrary(item: LibraryItem) {
        if (item.token.isNullOrBlank()) {
            libraryState = libraryState.copy(message = "该条目没有站点 token，无法打开在线详情")
            return
        }
        openDetail(item)
    }

    fun removeLibraryItem(item: LibraryItem, deleteFiles: Boolean = false) {
        removeLibraryItems(listOf(item), deleteFiles)
    }

    fun removeLibraryItems(items: List<LibraryItem>, deleteFiles: Boolean = false) {
        if (items.isEmpty()) return
        scope.launch(Dispatchers.Swing) {
            val (removed, failed) = withContext(Dispatchers.IO) {
                val engine = engine()
                val removed = HashSet<Long>()
                val failed = ArrayList<String>()
                for (item in items) {
                    coroutineContext.ensureActive()
                    try {
                        if (deleteFiles && !deleteLibraryFiles(item)) {
                            failed.add(item.title ?: item.gid.toString())
                            continue
                        }
                        engine.removeFromLibrary(item.gid)
                        removed.add(item.gid)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        logger.warn("Failed to remove library item gid={}", item.gid, error)
                        failed.add("${item.title ?: item.gid}（${error.message}）")
                    }
                }
                removed to failed
            }
            // A failed follow-up query must not leave successfully removed rows on screen.
            libraryRequest.cancel()
            removed.forEach { libraryScanCache.remove(it) }
            if (libraryDetailItem?.gid in removed) libraryDetailItem = null
            if ((route as? Route.LibraryDetail)?.gid in removed) route = Route.Library
            libraryState = libraryState.copy(
                items = libraryState.items.filterNot { it.gid in removed },
                missingLocalIds = libraryState.missingLocalIds - removed,
                message = buildString {
                    append(if (deleteFiles) "已删除文件并移出库：" else "已移出库：")
                    append(removed.size)
                    append(" 项")
                    if (failed.isNotEmpty()) {
                        append("，失败 ${failed.size} 项：")
                        append(failed.take(3).joinToString("、"))
                    }
                    if (!deleteFiles) append("（文件保留）")
                },
            )
            refreshLibrary()
        }
    }

    private fun deleteLibraryFiles(item: LibraryItem): Boolean {
        val platform = DesktopBootstrap.get()
        if (item.sourceType == LibraryItem.SOURCE_DOWNLOAD) {
            LibraryLocalFiles.deleteDownload(platform.storage(), item)
            return true
        }
        val path = item.sourcePath ?: return true
        return runCatching {
            Files.deleteIfExists(java.nio.file.Paths.get(path))
            true
        }.getOrDefault(false)
    }

    fun redownloadLibraryItem(item: LibraryItem) {
        redownloadLibraryItemsReverse(listOf(item))
    }

    fun isLibraryOrigin(item: LibraryItem): Boolean =
        isCurrentOrigin(item.imageMode)

    private fun hasLocalLibraryImages(item: LibraryItem): Boolean {
        val storage = DesktopBootstrap.get().storage()
        val dir = SpiderDen.getExistingGalleryDownloadDir(storage, item)
            ?: return false
        val (_, pages) = LibraryLocalFiles.scan(dir, verifyImages = false)
        return pages
            .any { item.pages <= 0 || it < item.pages }
    }

    /**
     * 补全下载：按页检查本地文件，只对缺页或页数未知的条目入队。
     * 已有页面由 SpiderQueen 跳过，不会删除或覆盖；新页面使用设置中的默认分辨率。
     */
    fun completeLibraryItem(item: LibraryItem) {
        completeLibraryDownloads(listOf(item))
    }

    fun ignoreDamagedPages(info: DownloadInfo) {
        setIgnoreDamagedPages(info.gid, true)
    }

    /**
     * Persist a user's decision to keep a gallery with damaged pages.
     * While ignored, completion downloads skip it and the missing-page filter
     * does not list it. Existing readable pages remain untouched.
     */
    fun setIgnoreDamagedPages(gid: Long, ignored: Boolean) {
        scope.launch {
            if (ignored) {
                withContext(Dispatchers.Swing) { downloadActionError = null }
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repos = DesktopBootstrap.get().repositories
                    val item = repos.library().get(gid)
                        ?: throw IllegalStateException("本地库中找不到该画本")
                    val download = repos.downloads().get(gid)
                    if (ignored && download != null &&
                        (download.state == DownloadInfo.STATE_WAIT ||
                            download.state == DownloadInfo.STATE_DOWNLOAD ||
                            download.state == DownloadInfo.STATE_PAUSED)
                    ) {
                        throw IllegalStateException("画本正在下载，请先暂停或取消任务")
                    }
                    val wasIgnored = download?.ignoreDamagedPages == true
                    item.ignoreDamagedPages = ignored
                    repos.library().upsert(item)
                    var needsCompletion = false
                    if (!ignored) {
                        needsCompletion = scanLocalLibraryItem(item, download, reuseVerifiedPages = false).needsCompletion
                    } else {
                        libraryScanCache.remove(gid)
                    }
                    if (download != null) {
                        download.ignoreDamagedPages = ignored
                        if (ignored && download.state != DownloadInfo.STATE_FINISH) {
                            download.state = DownloadInfo.STATE_FINISH
                            download.finishTime = System.currentTimeMillis()
                            download.speed = 0
                            download.remaining = 0
                            download.queueOrder = -1
                        } else if (!ignored && wasIgnored && needsCompletion &&
                            download.state == DownloadInfo.STATE_FINISH
                        ) {
                            download.state = DownloadInfo.STATE_FAILED
                            download.finishTime = 0
                            download.speed = 0
                            download.remaining = maxOf(0L, (download.total - download.downloaded).toLong())
                        }
                        repos.downloads().upsert(download)
                    }
                    item to needsCompletion
                }
            }
            result.fold(
                onSuccess = { (item, needsCompletion) ->
                    withContext(Dispatchers.Swing) {
                        libraryState = libraryState.copy(
                            items = libraryState.items.map { if (it.gid == gid) item else it },
                            missingLocalIds = if (ignored) {
                                libraryState.missingLocalIds - gid
                            } else if (needsCompletion) {
                                libraryState.missingLocalIds + gid
                            } else {
                                libraryState.missingLocalIds - gid
                            },
                            message = if (ignored) {
                                "已忽略损坏页：${item.title ?: gid}；补全下载将跳过此画本"
                            } else {
                                "已取消忽略损坏页：${item.title ?: gid}"
                            },
                        )
                        if (libraryDetailItem?.gid == gid) libraryDetailItem = item
                        downloadActionError = null
                    }
                    refreshDownloads()
                },
                onFailure = { error ->
                    val message = "设置忽略损坏页失败：${error.message ?: error.javaClass.simpleName}"
                    withContext(Dispatchers.Swing) {
                        libraryState = libraryState.copy(message = message)
                        downloadActionError = message
                    }
                },
            )
        }
    }

    private fun launchDirectoryAction(library: Boolean, action: suspend () -> Unit) {
        scope.launch(Dispatchers.Swing) {
            if (!library) downloadActionError = null
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("画廊操作失败", e)
                val message = "画廊操作失败：${e.message}"
                if (library) libraryState = libraryState.copy(message = message)
                else {
                    downloadActionError = message
                    downloadLabelMessage = message
                }
                refreshDownloads()
            }
        }
    }

    fun completeLibraryDownloads(items: List<LibraryItem>) {
        if (items.isEmpty()) return
        launchDirectoryAction(library = true) {
            withContext(Dispatchers.Swing) {
                libraryState = libraryState.copy(message = "正在检查本地缺页…")
            }
            val outcome = withContext(Dispatchers.IO) {
                val engine = engine()
                val downloadStates = engine.getAll().associateBy { it.gid }
                var queued = 0
                var upToDate = 0
                var active = 0
                var archived = 0
                var ignored = 0
                for (item in items) {
                    if (item.sourceType != LibraryItem.SOURCE_DOWNLOAD) {
                        archived++
                        continue
                    }
                    if (item.ignoreDamagedPages) {
                        ignored++
                        continue
                    }
                    val scan = scanLocalLibraryItem(item, downloadStates[item.gid])
                    if (!scan.needsCompletion) {
                        upToDate++
                        continue
                    }
                    val state = downloadStates[item.gid]?.state
                    if (state == DownloadInfo.STATE_WAIT ||
                        state == DownloadInfo.STATE_DOWNLOAD ||
                        state == DownloadInfo.STATE_PAUSED
                    ) {
                        active++
                        continue
                    }
                    val origin = CoreSettings.getDownloadOriginImage()
                    if (item.pages <= 0 && scan.knownPages > 0) {
                        item.pages = scan.knownPages
                        item.total = maxOf(item.total, scan.knownPages)
                    }
                    engine.enqueue(item, item.label, origin)
                    queued++
                }
                LibraryCompletionOutcome(
                    queued = queued,
                    upToDate = upToDate,
                    active = active,
                    archived = archived,
                    ignored = ignored,
                    originImage = CoreSettings.getDownloadOriginImage(),
                )
            }
            val resolution = if (outcome.originImage) "原图" else "1280px"
            withContext(Dispatchers.Swing) {
                libraryState = libraryState.copy(
                    message = buildString {
                        append("补全下载（默认 $resolution）：已加入 ${outcome.queued} 项")
                        if (outcome.upToDate > 0) append("，本地页面完整 ${outcome.upToDate} 项")
                        if (outcome.active > 0) append("，已在下载队列 ${outcome.active} 项")
                        if (outcome.archived > 0) append("，跳过归档 ${outcome.archived} 项")
                        if (outcome.ignored > 0) append("，跳过已忽略损坏页 ${outcome.ignored} 项")
                    },
                )
            }
            refreshDownloads()
        }
    }

    fun redownloadLibraryItemsReverse(items: List<LibraryItem>) {
        launchDirectoryAction(library = true) {
            val result = withContext(Dispatchers.IO) {
                val engine = engine()
                var count = 0
                var noLocalImages = 0
                var archived = 0
                for (item in items) {
                    if (item.sourceType != LibraryItem.SOURCE_DOWNLOAD) {
                        archived++
                        continue
                    }
                    if (!hasLocalLibraryImages(item)) {
                        noLocalImages++
                        continue
                    }
                    engine.redownload(item, item.label, !isLibraryOrigin(item))
                    count++
                }
                Triple(count, noLocalImages, archived)
            }
            libraryState = libraryState.copy(
                message = buildString {
                    append("已加入重下队列：${result.first} 项，混合档统一下载原图")
                    if (result.second > 0) append("，跳过无本地图片 ${result.second} 项")
                    if (result.third > 0) append("，跳过归档 ${result.third} 项")
                },
            )
            refreshDownloads()
        }
    }

    fun loadDownloads() {
        clearDetail()
        route = Route.Downloads
        downloadsState = downloadsState.copy(loading = true, error = null)
        reloadDownloads(logLoaded = true)
    }

    fun refreshDownloads() {
        reloadDownloads(logLoaded = false)
    }

    private fun reloadDownloads(logLoaded: Boolean) {
        val refreshId = downloadRefreshId.incrementAndGet()
        scope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    engine().getAll()
                }
                val labels = withContext(Dispatchers.IO) {
                    DesktopBootstrap.get().repositories.downloads().getLabels().mapNotNull { it.label }
                }
                val queue = withContext(Dispatchers.IO) { engine().getQueueOrder() }
                if (logLoaded) logger.info("downloads loaded: {} items", items.size)
                var finishedIds: Set<Long> = emptySet()
                withContext(Dispatchers.Swing) {
                    // An earlier query may still contain a task that was just deleted.
                    if (refreshId < appliedDownloadRefresh) return@withContext
                    appliedDownloadRefresh = refreshId
                    downloadsState = DownloadsUiState(loading = false, items = items)
                    downloadLabels = labels
                    downloadQueueOrder = queue
                    val currentActive = items.asSequence()
                        .filter { it.state == DownloadInfo.STATE_WAIT || it.state == DownloadInfo.STATE_DOWNLOAD }
                        .map { it.gid }
                        .toSet()
                    finishedIds = activeDownloadIds - currentActive
                    for (gid in finishedIds) {
                        resolutionCache.remove(gid)
                        libraryScanCache.remove(gid)
                    }
                    if (finishedIds.isNotEmpty()) downloadResolutions = HashMap(resolutionCache)
                    activeDownloadIds = currentActive
                    currentDetailGid?.let { gid ->
                        detailDownload = items.firstOrNull { it.gid == gid }
                    }
                }
                if (finishedIds.isNotEmpty()) {
                    logger.info("downloads finished; scheduling library refresh: {}", finishedIds)
                    withContext(Dispatchers.Swing) {
                        if (route == Route.Library || route is Route.LibraryDetail) {
                            libraryRefreshDebounceJob?.cancel()
                            libraryRefreshDebounceJob = scope.launch {
                                delay(2_000)
                                withContext(Dispatchers.Swing) {
                                    if (route == Route.Library || route is Route.LibraryDetail) {
                                        refreshLibrary()
                                    }
                                }
                            }
                        }
                    }
                }
                // 已完成的任务不在下载页展示，无需为几千条历史记录逐张解析图片。
                scheduleResolutionScan(items.filter { it.state != DownloadInfo.STATE_FINISH })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("load downloads failed", e)
                withContext(Dispatchers.Swing) {
                    if (refreshId < appliedDownloadRefresh) return@withContext
                    appliedDownloadRefresh = refreshId
                    downloadsState = downloadsState.copy(
                        loading = false,
                        error = "加载下载列表失败：${e.message ?: e.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    private fun scheduleResolutionScan(items: List<DownloadInfo>) {
        if (resolutionScanJob?.isActive == true) return
        val pending = items.filter { !resolutionCache.containsKey(it.gid) }
        if (pending.isEmpty()) return
        resolutionScanJob = scope.launch {
            try {
                var sincePublish = 0
                for (info in pending) {
                    ensureActive()
                    val value = probeResolution(info) ?: continue
                    ensureActive()
                    resolutionCache[info.gid] = value
                    sincePublish++
                    if (sincePublish >= 32) {
                        sincePublish = 0
                        withContext(Dispatchers.Swing) {
                            downloadResolutions = HashMap(resolutionCache)
                        }
                    }
                }
                withContext(Dispatchers.Swing) {
                    downloadResolutions = HashMap(resolutionCache)
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun download(info: GalleryInfo) {
        requestDownloadLabel(info)
    }

    fun requestDownloadLabel(info: GalleryInfo) {
        downloadLabelMessage = null
        labelPickerRequest = LabelPickerRequest(
            kind = LabelPickerKind.DOWNLOAD,
            info = info,
            currentLabel = null,
        )
    }

    fun requestTaskLabel(info: DownloadInfo) {
        downloadLabelMessage = null
        labelPickerRequest = LabelPickerRequest(
            kind = LabelPickerKind.TASK,
            gid = info.gid,
            currentLabel = info.label,
        )
    }

    fun requestLibraryLabel(items: List<LibraryItem>) {
        if (items.isEmpty()) return
        val distinct = items.map { it.label }.distinct()
        downloadLabelMessage = null
        labelPickerRequest = LabelPickerRequest(
            kind = LabelPickerKind.LIBRARY,
            items = items,
            currentLabel = distinct.singleOrNull(),
            mixed = distinct.size > 1,
        )
    }

    fun closeLabelPicker() {
        labelPickerRequest = null
        downloadLabelMessage = null
    }

    fun confirmLabelPicker(label: String?) {
        val request = labelPickerRequest ?: return
        labelPickerRequest = null
        when (request.kind) {
            LabelPickerKind.DOWNLOAD -> request.info?.let { enqueueDownloadWithLabel(it, label) }
            LabelPickerKind.TASK -> request.gid?.let { setDownloadLabel(it, label) }
            LabelPickerKind.LIBRARY -> setLibraryItemsLabel(request.items, label)
        }
    }

    private fun ensureDownloadLabel(label: String?) {
        val clean = label?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val repos = DesktopBootstrap.get().repositories
        if (repos.downloads().getLabels().none { it.label == clean }) {
            repos.downloads().upsertLabel(DownloadLabel(clean, System.currentTimeMillis()))
        }
    }

    private fun enqueueDownloadWithLabel(info: GalleryInfo, label: String?) {
        val clean = label?.trim()?.takeIf { it.isNotEmpty() }
        launchDirectoryAction(library = false) {
            withContext(Dispatchers.IO) {
                ensureDownloadLabel(clean)
                engine().enqueue(info, clean)
            }
            logger.info("download enqueued: gid={} label={}", info.gid, clean)
            downloadLabelMessage = "已加入下载：${clean ?: "默认"}"
            refreshDownloads()
        }
    }

    fun setDownloadLabel(gid: Long, label: String?) {
        val clean = label?.trim()?.takeIf { it.isNotEmpty() }
        editLabels {
            withContext(Dispatchers.IO) {
                ensureDownloadLabel(clean)
                engine().setLabel(gid, clean)
                DesktopBootstrap.get().repositories.updateLibraryLabel(gid, clean)
            }
            downloadLabelMessage = "标签已更新：${clean ?: "默认"}"
            publishLabel(clean) { it.gid == gid }
        }
    }

    fun setLibraryItemsLabel(items: List<LibraryItem>, label: String?) {
        if (items.isEmpty()) return
        val clean = label?.trim()?.takeIf { it.isNotEmpty() }
        editLabels {
            withContext(Dispatchers.IO) {
                ensureDownloadLabel(clean)
                val platform = DesktopBootstrap.get()
                val engine = engine()
                for (item in items) {
                    platform.repositories.updateLibraryLabel(item.gid, clean)
                    engine.setLabel(item.gid, clean)
                }
            }
            downloadLabelMessage = "已更新 ${items.size} 项标签：${clean ?: "默认"}"
            val gids = items.mapTo(HashSet()) { it.gid }
            publishLabel(clean) { it.gid in gids }
        }
    }

    fun createDownloadLabel(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            downloadLabelMessage = "标签名不能为空"
            return
        }
        if (clean.length > 64) {
            downloadLabelMessage = "标签名不能超过 64 个字符"
            return
        }
        editLabels {
            val ok = withContext(Dispatchers.IO) {
                val repos = DesktopBootstrap.get().repositories
                if (repos.downloads().getLabels().any { it.label == clean }) {
                    false
                } else {
                    repos.downloads().upsertLabel(DownloadLabel(clean, System.currentTimeMillis()))
                    true
                }
            }
            downloadLabelMessage = if (ok) "已新建标签：$clean" else "标签已存在：$clean"
            refreshDownloads()
            if (ok) labelRevision++
        }
    }

    fun renameDownloadLabel(oldLabel: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) {
            downloadLabelMessage = "标签名不能为空"
            return
        }
        if (clean.length > 64) {
            downloadLabelMessage = "标签名不能超过 64 个字符"
            return
        }
        if (clean == oldLabel) return
        replaceDownloadLabel(oldLabel, clean)
    }

    fun deleteDownloadLabel(label: String) = replaceDownloadLabel(label, null)

    private fun replaceDownloadLabel(oldLabel: String, replacement: String?) {
        editLabels {
            withContext(Dispatchers.IO) { engine().replaceLabel(oldLabel, replacement) }
            downloadLabelMessage = if (replacement == null) {
                "已删除标签：$oldLabel（条目回到默认）"
            } else {
                "标签已重命名：$oldLabel → $replacement"
            }
            // The engine already issued one download refresh after commit.
            publishLabel(replacement, refresh = false) { it.label == oldLabel }
        }
    }

    private fun editLabels(edit: suspend () -> Unit) {
        scope.launch(Dispatchers.Swing) {
            try {
                labelEdits.withLock { edit() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logger.warn("label update failed", error)
                downloadLabelMessage = "标签更新失败：${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    private fun publishLabel(label: String?, refresh: Boolean = true, matches: (LibraryItem) -> Boolean) {
        labelRevision++
        updateLibraryRows { if (matches(it)) it.withLabel(label) else it }
        if (refresh) refreshDownloads()
    }

    private fun updateLibraryRows(update: (LibraryItem) -> LibraryItem) {
        libraryState = libraryState.updateRows(update)
        libraryDetailItem = libraryDetailItem?.let(update)
    }

    fun pauseDownload(gid: Long) {
        scope.launch {
            withContext(Dispatchers.IO) {
                engine().pause(gid)
            }
            refreshDownloads()
        }
    }

    fun moveDownloadUp(gid: Long) = reorderDownload { engine().moveUp(gid) }

    fun moveDownloadDown(gid: Long) = reorderDownload { engine().moveDown(gid) }

    fun moveDownloadTop(gid: Long) = reorderDownload { engine().moveToTop(gid) }

    fun moveDownloadBottom(gid: Long) = reorderDownload { engine().moveToBottom(gid) }

    private fun reorderDownload(block: () -> Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching(block) }
            refreshDownloads()
        }
    }

    fun resumeDownload(gid: Long) {
        scope.launch {
            withContext(Dispatchers.IO) {
                engine().resume(gid)
            }
            refreshDownloads()
        }
    }

    fun deleteDownload(gid: Long) {
        resolutionCache.remove(gid)
        scope.launch {
            withContext(Dispatchers.IO) {
                engine().delete(gid)
            }
            refreshDownloads()
        }
    }

    fun pauseAllDownloads() {
        scope.launch {
            withContext(Dispatchers.IO) {
                val engine = engine()
                downloadsState.items
                    .filter {
                        it.state == DownloadInfo.STATE_DOWNLOAD ||
                            it.state == DownloadInfo.STATE_WAIT ||
                            it.state == DownloadInfo.STATE_PAUSED
                    }
                    .forEach { engine.pause(it.gid) }
            }
            refreshDownloads()
        }
    }

    fun resumeAllDownloads() {
        scope.launch {
            withContext(Dispatchers.IO) {
                val engine = engine()
                downloadsState.items
                    .filter {
                        it.state == DownloadInfo.STATE_WAIT ||
                            it.state == DownloadInfo.STATE_FAILED ||
                            it.state == DownloadInfo.STATE_PAUSED
                    }
                    .forEach { engine.resume(it.gid) }
            }
            refreshDownloads()
        }
    }

    fun clearFinishedDownloads() {
        scope.launch {
            withContext(Dispatchers.IO) {
                val engine = engine()
                downloadsState.items
                    .filter { it.state == DownloadInfo.STATE_FINISH }
                    .forEach { engine.delete(it.gid) }
            }
            refreshDownloads()
        }
    }

    fun redownload(info: DownloadInfo, origin: Boolean) {
        launchDirectoryAction(library = false) {
            withContext(Dispatchers.IO) {
                engine().redownload(info, info.label, origin)
            }
            refreshDownloads()
        }
    }

    fun openDownloadFolder(info: DownloadInfo) {
        launchDirectoryAction(library = false) {
            withContext(Dispatchers.IO) {
                val platform = DesktopBootstrap.get()
                val ref = SpiderDen.getExistingGalleryDownloadDir(platform.storage(), info)
                val path = (ref as? NioStorageRef)?.path
                val target = path?.takeIf { Files.exists(it) } ?: platform.currentDownloadDirectory()
                java.awt.Desktop.getDesktop().open(target.toFile())
            }
        }
    }

    private suspend fun resolveResolutions(items: List<DownloadInfo>): Map<Long, String> =
        withContext(Dispatchers.IO) {
            val result = HashMap<Long, String>()
            for (info in items) {
                val cached = resolutionCache[info.gid]
                if (cached != null) {
                    result[info.gid] = cached
                    continue
                }
                val value = probeResolution(info)
                if (value != null) {
                    resolutionCache[info.gid] = value
                    result[info.gid] = value
                }
            }
            result
        }

    private fun probeResolution(info: GalleryInfo, firstPage: Int = 0): String? {
        return try {
            val platform = DesktopBootstrap.get()
            val dir = SpiderDen.getExistingGalleryDownloadDir(platform.storage(), info) ?: return null
            val file = SpiderDen.findImageFile(dir, firstPage) ?: findFirstImage(dir) ?: return null
            val bytes = file.openInputStream().use { it.readBytes() }
            val size = platform.imageProbe().probe(bytes) ?: return null
            val value = "${size.width}×${size.height}"
            logger.info("resolution gid={} -> {}", info.gid, value)
            value
        } catch (e: Exception) {
            null
        }
    }

    private fun findFirstImage(dir: StorageRef): StorageRef? {
        val extensions = setOf("jpg", "jpeg", "png", "gif", "webp")
        val children = dir.children() ?: return null
        return children.asSequence()
            .filter { it.name().substringAfterLast('.', "").lowercase() in extensions }
            .sortedBy { it.name() }
            .firstOrNull { !it.isDirectory() }
    }

    private fun engine(): DownloadEngine {
        val created = DesktopBootstrap.get().downloads.get()
        created.setListener { refreshDownloads() }
        return created
    }

    private fun recordHistory(detail: GalleryDetail) {
        scope.launch {
            withContext(Dispatchers.IO) {
                val history = HistoryInfo(detail.gid).apply {
                    token = detail.token
                    title = detail.title
                    titleJpn = detail.titleJpn
                    thumb = detail.thumb
                    category = detail.category
                    posted = detail.posted
                    uploader = detail.uploader
                    rating = detail.rating
                    simpleLanguage = detail.simpleLanguage
                    mode = 0
                    time = System.currentTimeMillis()
                }
                DesktopBootstrap.get().repositories.history().upsert(history)
            }
        }
    }

    private fun recordGalleryTags(detail: GalleryDetail) {
        if (detail.tags == null) return
        scope.launch {
            withContext(Dispatchers.IO) {
                DesktopBootstrap.get().repositories.tagCache()
                    .put(GalleryTags.fromGroups(detail.gid, detail.tags))
            }
        }
    }

    fun showPlaceholder(route: Route) {
        this.route = route
        clearDetail()
        logger.info("route -> {}", route)
    }

    private fun <T> loadPage(
        title: String,
        append: Boolean,
        fetch: suspend () -> T,
        publish: (T) -> Unit,
    ) {
        if (!append) clearDetail()
        listState = listState.beginLoad(title, append)
        listRequest.start(fetch) { result ->
            result.onSuccess(publish).onFailure { error ->
                logger.error("gallery list failed: title={}, error={}", title, error.toString())
                listState = listState.copy(loading = false, error = error.message ?: error.javaClass.simpleName)
            }
        }
    }

    private fun loadLocalList(title: String, fetch: () -> List<GalleryInfo>) {
        loadPage(title, false, { fetch() }) { items ->
            listState = ListUiState(title = title, items = items)
        }
    }

    private fun loadFavoritesUrl(url: String, append: Boolean) {
        loadPage("收藏（云端）", append, {
            request<FavoritesParser.Result>(EhClient.METHOD_GET_FAVORITES, url, false)
        }) { result ->
            val cats = result.catArray?.toList().orEmpty()
            val items = result.galleryInfoList.orEmpty()
            items.forEach { gi ->
                if (gi.favoriteSlot in 0..9 && gi.favoriteName == null && cats.size > gi.favoriteSlot) {
                    gi.favoriteName = cats[gi.favoriteSlot]
                }
            }
            if (!append && cats.isNotEmpty()) {
                favoritesState = favoritesState.copy(
                    categories = cats,
                    counts = result.countArray?.toList().orEmpty(),
                    isLocal = false,
                )
            }
            listState = listState.copy(
                loading = false,
                items = if (append) listState.items + items else items,
                nextHref = result.nextHref?.takeIf { it.isNotBlank() },
                pages = result.pages,
            )
        }
    }

    private fun loadList(title: String, url: String, append: Boolean) {
        loadPage(title, append, {
            request<GalleryListParser.Result>(EhClient.METHOD_GET_GALLERY_LIST, url, 0)
        }) { result ->
            listState = listState.copy(
                loading = false,
                items = if (append) listState.items + result.galleryInfoList else result.galleryInfoList,
                nextHref = result.nextHref?.takeIf { it.isNotBlank() },
                pages = result.pages,
                error = result.customErrorString,
            )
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
        resetReader()
        scope.cancel()
    }
}
