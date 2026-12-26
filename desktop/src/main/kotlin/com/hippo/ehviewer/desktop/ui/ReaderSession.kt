package com.hippo.ehviewer.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import com.hippo.ehviewer.desktop.ArchiveHandle
import com.hippo.ehviewer.desktop.ReadPageCache
import com.hippo.ehviewer.desktop.ReaderPageStore
import com.hippo.ehviewer.spider.SpiderQueen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal data class DecodeResult(val bitmap: ImageBitmap?, val error: String?)

/** One opening of a gallery, including a reopen of the same gid. */
internal class ReaderSession(
    parent: CoroutineScope,
    val gid: Long,
    private val origin: Boolean,
    val queen: SpiderQueen? = null,
    val archive: ArchiveHandle? = null,
    val archiveProgressKey: String? = null,
    private val store: ReaderPageStore = ReadPageCache,
    private val httpCalls: ReaderHttpCalls? = null,
) : AutoCloseable {
    private companion object {
        val decodeSlots = Semaphore(3)
    }

    private val fetchSlots = Semaphore(3)
    private val diskSlots = Semaphore(3)
    private val inFlight = mutableMapOf<Int, Deferred<DecodeResult>>()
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

    /** All preparation, including online metadata and progress, shares one failure boundary. */
    fun prepare(onFailure: (Exception) -> Unit, block: suspend CoroutineScope.() -> Unit): Job =
        scope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                try {
                    withContext(Dispatchers.Swing) { onFailure(error) }
                } finally {
                    close()
                }
            }
        }

    // Cache and inFlight are confined to Swing. A cancelled waiter does not own the shared load.
    suspend fun page(index: Int, load: suspend () -> DecodeResult): DecodeResult = withContext(Dispatchers.Swing) {
        job.ensureActive()
        cache[index]?.let { return@withContext DecodeResult(it, null) }
        val request = inFlight.getOrPut(index) {
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    val result = withContext(Dispatchers.IO) { load() }
                    result.bitmap?.let { cache[index] = it }
                    result
                } finally {
                    inFlight.remove(index)
                }
            }
        }
        request.await()
    }

    suspend fun <T> decodeLocal(read: () -> ByteArray, decode: (ByteArray) -> T): T =
        diskSlots.withPermit {
            val bytes = read()
            currentCoroutineContext().ensureActive()
            decodeSlots.withPermit { decode(bytes) }
        }

    suspend fun <T> decodeOnline(index: Int, decode: (ByteArray) -> T): T {
        val caller = currentCoroutineContext()
        val generation = store.generation
        fun checkActive() {
            job.ensureActive()
            caller.ensureActive()
        }
        checkActive()
        diskSlots.withPermit {
            var candidate = store.get(gid, index, origin)
            checkActive()
            // Try a concurrent replacement once, then fall back to the network.
            repeat(2) {
                val cached = candidate ?: return@withPermit
                try {
                    val result = decodeSlots.withPermit {
                        checkActive()
                        decode(cached)
                    }
                    checkActive()
                    return result
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    checkActive()
                    candidate = store.discardFailedPage(gid, index, origin, cached, generation)
                }
            }
        }
        val page = fetchSlots.withPermit {
            checkActive()
            checkNotNull(queen) { "没有可用的图片来源" }.fetchPage(index)
        }
        val bytes = page.bytes()
        // Synchronous network calls can return after cancellation.
        checkActive()
        val result = decodeSlots.withPermit {
            checkActive()
            decode(bytes)
        }
        checkActive()
        // A fallback URL can serve the opposite mode. Never poison the requested cache key.
        store.putIfAbsent(gid, index, page.origin(), bytes, generation)
        return result
    }

    override fun close() {
        job.cancel()
        queen?.close()
        httpCalls?.close()
    }
}
