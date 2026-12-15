package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.desktop.DesktopBootstrap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

@Composable
fun App(viewModel: MainViewModel = remember { MainViewModel() }) {
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (viewModel.route == Route.List && viewModel.listState.items.isEmpty()) {
            viewModel.loadHome()
        }
    }

    MaterialTheme(colorScheme = if (viewModel.darkTheme) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                Sidebar(
                    route = viewModel.route,
                    onHome = viewModel::loadHome,
                    onPopular = viewModel::loadPopular,
                    onFavorites = viewModel::loadFavorites,
                    onHistory = viewModel::loadHistory,
                    onDownloads = viewModel::loadDownloads,
                    onSettings = { viewModel.showPlaceholder(Route.Settings) },
                )
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    TopBar(
                        query = query,
                        onQueryChange = { query = it },
                        onSearch = { viewModel.search(query) },
                        onRefresh = viewModel::loadHome,
                    )
                    when (val route = viewModel.route) {
                        Route.List, Route.Popular, Route.Favorites, Route.History -> GalleryListPane(viewModel)
                        Route.Downloads -> DownloadsPane(viewModel)
                        Route.Settings -> SettingsPane(viewModel)
                        is Route.Detail -> GalleryDetailPane(viewModel, route.info)
                    }
                }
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
    onHome: () -> Unit,
    onPopular: () -> Unit,
    onFavorites: () -> Unit,
    onHistory: () -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        Modifier
            .width(190.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(vertical = 12.dp),
    ) {
        Text(
            "EhViewer",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        SidebarItem("首页", route == Route.List, onHome)
        SidebarItem("热门", route == Route.Popular, onPopular)
        SidebarItem("收藏", route == Route.Favorites, onFavorites)
        SidebarItem("历史", route == Route.History, onHistory)
        SidebarItem("下载", route == Route.Downloads, onDownloads)
        SidebarItem("设置", route == Route.Settings, onSettings)
        Spacer(Modifier.weight(1f))
        Text(
            "Phase 3 · 只读浏览",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun SidebarItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clickable(onClick = onClick),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun TopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            label = { Text("搜索 / 标签 / 上传者") },
            modifier = Modifier.weight(1f),
        )
        Button(onClick = onSearch) { Text("搜索") }
        Button(onClick = onRefresh) { Text("刷新") }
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
                    GalleryCard(info) { viewModel.openDetail(info) }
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
private fun GalleryCard(info: GalleryInfo, onClick: () -> Unit) {
    Card(Modifier.clickable(onClick = onClick)) {
        Column {
            Thumbnail(
                info.thumb,
                Modifier.fillMaxWidth().height(170.dp),
            )
            Text(
                info.title ?: "(untitled)",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            Text(
                "${info.pages} 页 · ${info.uploader ?: "unknown"}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun Thumbnail(url: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, url) {
        value = url?.let { ThumbnailLoader.load(it) }
    }
    Box(modifier.background(Color(0xFF303030)), contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun GalleryDetailPane(viewModel: MainViewModel, info: GalleryInfo) {
    val state = viewModel.detailState
    Column(Modifier.fillMaxSize().padding(16.dp)) {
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
                Text("${detail.pages} 页 · ${detail.uploader ?: "unknown"} · 评分 ${detail.rating}")
                Spacer(Modifier.height(8.dp))
                Text("收藏数 ${detail.favoriteCount} · 评论 ${detail.comments?.comments?.size ?: 0}")
                Spacer(Modifier.height(12.dp))
                val tags = detail.tags
                if (tags != null) {
                    tags.forEach { group ->
                        val text = buildString {
                            append(group.groupName)
                            append(": ")
                            for (i in 0 until group.size()) {
                                if (i > 0) append(", ")
                                append(group.getTagAt(i))
                            }
                        }
                        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {}, enabled = false) { Text("阅读（Phase 4）") }
                    Button(onClick = { viewModel.download(detail) }) { Text("下载") }
                }
            }
        }
    }
}

@Composable
private fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

private object ThumbnailLoader {
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    suspend fun load(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        cache[url]?.let { return@withContext it }
        try {
            val request = Request.Builder()
                .url(url)
                .header("Referer", "https://e-hentai.org/")
                .build()
            DesktopBootstrap.get().http().imageClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val bytes = response.body()?.bytes() ?: return@withContext null
                val bitmap = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
                cache[url] = bitmap
                bitmap
            }
        } catch (e: Exception) {
            null
        }
    }
}
