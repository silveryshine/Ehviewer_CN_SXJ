package com.hippo.ehviewer.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import com.hippo.ehviewer.desktop.ArchiveHandle
import com.hippo.ehviewer.desktop.ReadPageCache
import com.hippo.ehviewer.desktop.ReaderPageStore
import com.hippo.ehviewer.spider.SpiderQueen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.swing.Swing

/** One opening of a gallery, including a reopen of the same gid. */
internal class ReaderSession(
    parent: CoroutineScope,
    val gid: Long,
    private val origin: Boolean,
    val queen: SpiderQueen? = null,
    val archive: ArchiveHandle? = null,
    val archiveProgressKey: String? = null,
    private val store: ReaderPageStore = ReadPageCache,
) : AutoCloseable {
    private val job = SupervisorJob(parent.coroutineContext[Job])
    val scope = CoroutineScope(job + Dispatchers.Swing)
    var pageJob: Job? = null
    val loading = mutableSetOf<Int>()
    val cache = object : LinkedHashMap<Int, ImageBitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ImageBitmap>?): Boolean = size > 5
    }

    init {
        // Archive reads may still be in progress when the view disappears.
        job.invokeOnCompletion { archive?.close() }
    }

    suspend fun <T> decodeOnline(index: Int, decode: (ByteArray) -> T): T {
        val caller = currentCoroutineContext()
        fun checkActive() {
            job.ensureActive()
            caller.ensureActive()
        }
        checkActive()
        val cached = store.get(gid, index, origin)
        checkActive()
        val bytes = cached ?: checkNotNull(queen) { "没有可用的图片来源" }.fetchPageBytes(index)
        // Synchronous network calls can return after cancellation.
        checkActive()
        val result = try {
            decode(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            checkActive()
            if (cached != null) store.remove(gid, index, origin)
            throw e
        }
        checkActive()
        if (cached == null) store.put(gid, index, origin, bytes)
        return result
    }

    override fun close() {
        job.cancel()
        queen?.close()
    }
}
