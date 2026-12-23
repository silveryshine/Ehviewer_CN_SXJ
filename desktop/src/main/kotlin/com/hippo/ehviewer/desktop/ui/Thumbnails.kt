package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.desktop.DesktopBootstrap
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal sealed interface ThumbnailState {
    data object Loading : ThumbnailState
    class Ready(val bitmap: ImageBitmap) : ThumbnailState
    class Failed(val retry: () -> Unit) : ThumbnailState
}

@Composable
internal fun rememberThumbnail(url: String, load: suspend (String) -> ImageBitmap?): ThumbnailState {
    var attempt by remember(url) { mutableIntStateOf(0) }
    // Replace the state holder immediately when a grid cell is reused for another URL.
    var state by remember(url, attempt) { mutableStateOf<ThumbnailState>(ThumbnailState.Loading) }
    LaunchedEffect(url, attempt) {
        state = load(url)?.let { ThumbnailState.Ready(it) } ?: ThumbnailState.Failed { attempt++ }
    }
    return state
}

@Composable
fun Thumbnail(url: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(Color(0xFF303030)), contentAlignment = Alignment.Center) {
        if (url.isNullOrBlank()) return@Box
        when (val state = rememberThumbnail(url, ThumbnailLoader::load)) {
            ThumbnailState.Loading -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            is ThumbnailState.Ready -> Image(
                bitmap = state.bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            is ThumbnailState.Failed -> Text(
                "重试",
                modifier = Modifier.clickable(
                    role = Role.Button,
                    onClickLabel = "重新加载缩略图",
                    onClick = state.retry,
                ).padding(12.dp),
                color = Color.White,
            )
        }
    }
}

object ThumbnailLoader {
    private val cache by lazy {
        val platform = DesktopBootstrap.get()
        ThumbnailCache(platform.configDirectory.resolve("thumbnails")) { url ->
            download(platform.http().imageClient(), url)
        }
    }

    suspend fun load(url: String) = cache.load(url)
    suspend fun clear() = cache.clear()
    suspend fun cacheSizeBytes() = cache.diskSizeBytes()

    internal suspend fun download(client: OkHttpClient, url: String): ByteArray? = suspendCancellableCoroutine { waiter ->
        val request = Request.Builder().url(url).header("Referer", "https://e-hentai.org/").build()
        val call = client.newCall(request)
        waiter.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = waiter.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val bytes = try {
                    response.use { if (it.isSuccessful) it.body()?.bytes() else null }
                } catch (error: Exception) {
                    waiter.resumeWithException(error)
                    return
                }
                waiter.resume(bytes)
            }
        })
    }
}
