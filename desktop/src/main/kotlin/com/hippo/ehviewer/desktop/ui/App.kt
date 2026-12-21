package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowState
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.core.CoreSettings
import com.hippo.ehviewer.dao.DownloadInfo
import org.jsoup.Jsoup

@Composable
fun App(
    viewModel: MainViewModel = remember { MainViewModel() },
    windowScope: WindowScope? = null,
    windowState: WindowState? = null,
    onCloseRequest: (() -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var showTagSelector by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (viewModel.route == Route.List && viewModel.listState.items.isEmpty()) {
            viewModel.loadHome()
        }
    }

    EhViewerTheme(darkTheme = viewModel.darkTheme) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                if (windowScope != null && windowState != null && onCloseRequest != null) {
                    AppTitleBar(
                        darkTheme = viewModel.darkTheme,
                        windowScope = windowScope,
                        windowState = windowState,
                        onCloseRequest = onCloseRequest,
                    )
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                Sidebar(
                    route = viewModel.route,
                    darkTheme = viewModel.darkTheme,
                    onToggleTheme = { viewModel.updateDarkTheme(!viewModel.darkTheme) },
                    onHome = viewModel::loadHome,
                    onPopular = viewModel::loadPopular,
                    onFavorites = viewModel::loadFavorites,
                    onWatched = viewModel::loadWatched,
                    onHistory = viewModel::loadHistory,
                    onDownloads = viewModel::loadDownloads,
                    onLibrary = viewModel::loadLibrary,
                    onSettings = { viewModel.showPlaceholder(Route.Settings) },
                )
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (viewModel.route !is Route.Reader) {
                        TopBar(
                            viewModel = viewModel,
                            query = query,
                            onQueryChange = { query = it },
                            onSearch = { viewModel.search(query) },
                            onRefresh = viewModel::loadHome,
                            onAdvanced = viewModel::openSearchDialog,
                            onTagSelector = { showTagSelector = true },
                        )
                    }
                    when (val route = viewModel.route) {
                        Route.List, Route.Popular, Route.Favorites, Route.History -> GalleryListPane(viewModel)
                        Route.Downloads -> DownloadsPane(viewModel)
                        Route.Library -> LibraryPane(viewModel)
                        is Route.LibraryDetail -> LibraryDetailPane(viewModel, route.gid)
                        Route.Watched -> WatchedPane(viewModel)
                        Route.Settings -> SettingsPane(viewModel)
                        is Route.Detail -> GalleryDetailPane(viewModel, route.info)
                        is Route.Reader -> key(viewModel.readerState?.session) { ReaderPane(viewModel) }
                    }
                }
                }
            }
            ArchiveDownloadDialog(viewModel)
            FavoriteDialog(viewModel)
            SearchDialog(viewModel)
            DownloadLabelPickerDialog(viewModel)
            CommentEditorDialog(viewModel)
            if (showTagSelector) {
                TagSelectorDialog(
                    viewModel = viewModel,
                    onDismiss = { showTagSelector = false },
                    onSelect = { query = appendTagToken(query, it) },
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.close() }
    }
}

@Composable
private fun Sidebar(
    route: Route,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onHome: () -> Unit,
    onPopular: () -> Unit,
    onFavorites: () -> Unit,
    onWatched: () -> Unit,
    onHistory: () -> Unit,
    onDownloads: () -> Unit,
    onLibrary: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        Modifier
            .width(220.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .background(Brush.verticalGradient(listOf(EhTeal, EhTealDark)))
                .padding(16.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column {
                Box(
                    Modifier
                        .size(46.dp)
                        .background(Color.White.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("E", color = Color.White, style = MaterialTheme.typography.titleLarge)
                }
                Spacer(Modifier.height(10.dp))
                Text("EhViewer", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text("CN SXJ", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
            }
        }
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            SidebarItem("首页", "⌂", route == Route.List, onHome)
            SidebarItem("热门", "✦", route == Route.Popular, onPopular)
            SidebarItem("收藏", "♥", route == Route.Favorites, onFavorites)
            SidebarItem("订阅", "◉", route == Route.Watched, onWatched)
            SidebarItem("历史", "↺", route == Route.History, onHistory)
            SidebarItem("下载", "↓", route == Route.Downloads, onDownloads)
            SidebarItem("本地库", "▤", route == Route.Library, onLibrary)
            SidebarItem("设置", "⚙", route == Route.Settings, onSettings)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "v0.2.0",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onToggleTheme) {
                Text(if (darkTheme) "浅色" else "深色")
            }
        }
    }
}

@Composable
private fun SidebarItem(label: String, icon: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                icon,
                modifier = Modifier.width(24.dp),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun TopBar(
    viewModel: MainViewModel,
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    onAdvanced: () -> Unit,
    onTagSelector: () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "EhViewer",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(4.dp))
                TagSearchField(
                    viewModel = viewModel,
                    value = query,
                    onValueChange = onQueryChange,
                    label = "搜索 / 标签 / 上传者",
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                )
                Button(onClick = onSearch) { Text("搜索") }
                TextButton(onClick = onAdvanced) { Text("高级") }
                TextButton(onClick = onTagSelector) { Text("标签") }
                TextButton(onClick = onRefresh) { Text("刷新") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
    }
}

@Composable
private fun GalleryListPane(viewModel: MainViewModel) {
    val state = viewModel.listState
    Column(Modifier.fillMaxSize()) {
        if (viewModel.route == Route.Favorites) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = viewModel::loadFavorites) { Text("云端收藏") }
                Button(onClick = viewModel::loadLocalFavorites) { Text("本地收藏") }
            }
            val favState = viewModel.favoritesState
            if (!favState.isLocal && favState.categories.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(onClick = { viewModel.loadFavoritesCategory(-1) }) {
                        Text(if (favState.selected == -1) "● 全部" else "全部")
                    }
                    favState.categories.forEachIndexed { index, name ->
                        TextButton(onClick = { viewModel.loadFavoritesCategory(index) }) {
                            Text(
                                (if (favState.selected == index) "● " else "") +
                                    "$name (${favState.counts.getOrElse(index) { 0 }})",
                            )
                        }
                    }
                }
            }
        }
        if (viewModel.route == Route.History) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = viewModel::loadHistory) { Text("刷新") }
                Button(onClick = viewModel::clearHistory) { Text("清空历史") }
            }
        }
        val pageInfo = if (state.pages > 0) "  ·  ${state.pages} 页" else ""
        Text(
            state.title + pageInfo,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        when {
            state.loading && state.items.isEmpty() -> CenterBox {
                CircularProgressIndicator()
            }

            state.error != null && state.items.isEmpty() -> CenterBox {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败：${state.error}")
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = viewModel::loadHome) { Text("重试") }
                }
            }

            state.items.isEmpty() -> CenterBox { Text("没有结果") }

            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(190.dp),
                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.items, key = { it.gid }) { info ->
                    val manage: (() -> Unit)? =
                        if (viewModel.route == Route.Favorites && !viewModel.favoritesState.isLocal) {
                            { viewModel.openFavoriteDialog(info, true) }
                        } else {
                            null
                        }
                    GalleryCard(info, onManage = manage) { viewModel.openDetail(info) }
                }
                if (state.nextHref != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            if (state.loading) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                            } else {
                                Button(onClick = viewModel::loadMore) { Text("加载更多") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GalleryCard(info: GalleryInfo, onManage: (() -> Unit)? = null, onClick: () -> Unit) {
    ElevatedCard(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
    ) {
        Column {
            Box {
                Thumbnail(
                    info.thumb,
                    Modifier.fillMaxWidth().height(170.dp),
                )
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        "${info.pages} 页",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                info.title ?: "(untitled)",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
            Text(
                info.uploader ?: "unknown",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
            )
            if (onManage != null) {
                TextButton(onClick = onManage) { Text("收藏管理") }
            }
        }
    }
}

@Composable
private fun GalleryDetailPane(viewModel: MainViewModel, info: GalleryInfo) {
    val state = viewModel.detailState
    val tagDbReady = viewModel.tagDatabaseReady
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = viewModel::backToList) { Text("返回") }
            Spacer(Modifier.width(12.dp))
            Text(
                state?.detail?.title ?: info.title ?: "(untitled)",
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        when {
            state == null || state.loading -> CircularProgressIndicator()
            state.error != null -> Text("加载失败：${state.error}")
            state.detail != null -> {
                val detail = state.detail
                Text("${detail.pages} 页 · ${detail.uploader ?: "unknown"} · 评分 ${detail.rating}（${detail.ratingCount}）")
                Spacer(Modifier.height(8.dp))
                Text("收藏数 ${detail.favoriteCount} · 评论 ${detail.comments?.comments?.size ?: 0}")
                state.actionMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.openFavoriteDialog(detail, detail.isFavorited) },
                        enabled = detail.isFavorited || CoreSettings.isLogin(),
                    ) { Text(if (detail.isFavorited) "收藏夹" else "收藏") }
                    Button(onClick = { viewModel.toggleLocalFavorite(detail) }) {
                        Text(if (viewModel.detailLocalFavorite) "取消本地收藏" else "本地收藏")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("评分", style = MaterialTheme.typography.bodySmall)
                    for (stars in 1..5) {
                        TextButton(onClick = { viewModel.rateGallery(detail, stars) }) {
                            Text("${stars}★")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val comments = detail.comments?.comments?.toList().orEmpty()
                Text("评论（${comments.size}）", style = MaterialTheme.typography.titleSmall)
                if (comments.isEmpty()) {
                    Text("暂无评论", style = MaterialTheme.typography.bodySmall)
                } else {
                    for (comment in comments) {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(
                                "${comment.user.orEmpty()} · ${comment.score} 分",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Text(
                                Jsoup.parse(comment.comment.orEmpty()).text(),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (comment.voteUpAble) {
                                    TextButton({ viewModel.voteComment(detail, comment, 1) }) {
                                        Text(if (comment.voteUpEd) "取消赞" else "赞")
                                    }
                                }
                                if (comment.voteDownAble) {
                                    TextButton({ viewModel.voteComment(detail, comment, -1) }) {
                                        Text(if (comment.voteDownEd) "取消踩" else "踩")
                                    }
                                }
                                if (comment.editable) {
                                    TextButton({ viewModel.startEditComment(detail, comment) }) { Text("编辑") }
                                    TextButton({ viewModel.removeCommentLocal(detail, comment) }) { Text("删除") }
                                }
                            }
                        }
                    }
                }
                if (detail.comments?.hasMore == true) {
                    Button(onClick = { viewModel.loadMoreComments(detail) }) { Text("加载更多评论") }
                }
                var commentText by remember(detail.gid) { mutableStateOf("") }
                LaunchedEffect(state.actionMessage) {
                    if (state.actionMessage == "评论已发表") {
                        commentText = ""
                    }
                }
                OutlinedTextField(
                    value = commentText,
                    onValueChange = { commentText = it },
                    label = { Text("写评论") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { viewModel.postComment(detail, commentText) },
                    enabled = commentText.isNotBlank(),
                ) { Text("发表评论") }
                Spacer(Modifier.height(8.dp))
                val tags = detail.tags
                if (tags != null) {
                    tags.forEach { group ->
                        val text = buildString {
                            append(group.groupName)
                            append(": ")
                            for (i in 0 until group.size()) {
                                if (i > 0) append(", ")
                                val tag = group.getTagAt(i)
                                append(tag)
                                if (tagDbReady) {
                                    val translated = viewModel.tagTranslation(group.groupName, tag)
                                    if (!translated.isNullOrBlank() && translated != tag) {
                                        append("（")
                                        append(translated)
                                        append("）")
                                    }
                                }
                            }
                        }
                        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                val download = viewModel.detailDownload
                val downloadState = download?.state
                val downloadLabel = when {
                    downloadState == DownloadInfo.STATE_DOWNLOAD && (download?.total ?: 0) > 0 ->
                        "下载中 ${download?.downloaded ?: 0}/${download?.total ?: 0}"
                    downloadState == DownloadInfo.STATE_DOWNLOAD -> "下载中"
                    downloadState == DownloadInfo.STATE_WAIT -> "等待中"
                    downloadState == DownloadInfo.STATE_PAUSED -> "已暂停"
                    downloadState == DownloadInfo.STATE_FINISH -> "已下载"
                    downloadState == DownloadInfo.STATE_FAILED -> "重试下载"
                    downloadState == DownloadInfo.STATE_UPDATE -> "更新"
                    downloadState == DownloadInfo.GOTO_NEW -> "下载新版本"
                    else -> "下载"
                }
                val downloadEnabled = downloadState == null
                        || downloadState == DownloadInfo.STATE_INVALID
                        || downloadState == DownloadInfo.STATE_FAILED
                        || downloadState == DownloadInfo.STATE_UPDATE
                        || downloadState == DownloadInfo.GOTO_NEW
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.openReader(detail, detail) },
                        enabled = detail.pages > 0,
                    ) { Text("阅读") }
                    Button(onClick = { viewModel.download(detail) }, enabled = downloadEnabled) {
                        Text(downloadLabel)
                    }
                    Button(
                        onClick = { viewModel.openArchiveDialog(detail) },
                        enabled = !detail.archiveUrl.isNullOrEmpty(),
                    ) { Text("归档下载") }
                }
            }
        }
    }
}
