package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.desktop.ReaderPageStore
import com.hippo.ehviewer.spider.SpiderQueen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Surface
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ReaderSessionTest {
    private data class Key(val gid: Long, val page: Int, val origin: Boolean)
    private val files = ConcurrentHashMap<Key, ByteArray>()
    private val store = object : ReaderPageStore {
        override fun get(gid: Long, index: Int, originImage: Boolean) = files[Key(gid, index, originImage)]
        override fun putIfAbsent(gid: Long, index: Int, originImage: Boolean, bytes: ByteArray, expectedGeneration: Long) {
            files.putIfAbsent(Key(gid, index, originImage), bytes)
        }
        override fun discardFailedPage(gid: Long, index: Int, originImage: Boolean, failed: ByteArray, expectedGeneration: Long) =
            files.computeIfPresent(Key(gid, index, originImage)) { _, current ->
                current.takeUnless { it.contentEquals(failed) }
            }
    }

    private fun CoroutineScope.session(id: Long, origin: Boolean, fetch: () -> ByteArray): ReaderSession {
        val info = GalleryInfo().apply { gid = id; pages = 10 }
        val queen = SpiderQueen(null, info, null, 1, origin) { gid, page, original ->
            assertEquals(Key(id, 4, origin), Key(gid, page, original))
            fetch()
        }
        return ReaderSession(this, id, origin, queen, store = store)
    }

    @Test fun cancelledPreparationCannotPublishLateAccessError() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val errors = AtomicInteger()
        val old = session(11, false) { error("unexpected fetch") }
        val preparation = old.prepare(onFailure = { errors.incrementAndGet() }) {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            throw java.nio.file.AccessDeniedException("old")
        }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            old.close()
            release.countDown()
            preparation.join()
            assertTrue(preparation.isCancelled)
            assertEquals(0, errors.get())
        } finally {
            release.countDown()
            old.close()
        }
    }

    @Test fun lateNetworkResponseCannotPopulateNextGallery() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val old = session(11, false) {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            byteArrayOf(11)
        }
        // Model blocking HTTP that ignores cancellation until the response arrives.
        val response = async(Dispatchers.IO) { old.decodeOnline(4) { fail("stale page decoded") } }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            old.close()
            session(22, true) { byteArrayOf(22) }.use { current ->
                current.loading.add(4)
                assertEquals(22, current.decodeOnline(4) { it.single().toInt() })
                release.countDown()
                response.join()
                assertTrue(response.isCancelled)
                assertTrue(4 in current.loading)
                assertEquals(setOf(Key(22, 4, true)), files.keys)
                assertArrayEquals(byteArrayOf(22), files[Key(22, 4, true)])
            }
        } finally {
            release.countDown()
            old.close()
        }
    }

    @Test fun delayedDecodeFailureCannotEvictReopenedGallery() = runBlocking {
        val key = Key(11, 4, true)
        files[key] = byteArrayOf(1)
        val old = session(11, true) { error("expected cache hit") }
        val result = runCatching {
            old.decodeOnline(4) {
                old.close()
                files[key] = byteArrayOf(2)
                error("old decoder failed")
            }
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertArrayEquals(byteArrayOf(2), files[key])
    }

    @Test fun activeDecoderUsesConcurrentReplacementWithoutFetching() = runBlocking {
        val key = Key(11, 4, false)
        files[key] = byteArrayOf(1)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        session(11, false) { error("must reuse replacement") }.use { reader ->
            val result = async(Dispatchers.IO) {
                reader.decodeOnline(4) { bytes ->
                    if (bytes.single().toInt() == 1) {
                        started.countDown()
                        check(release.await(5, TimeUnit.SECONDS))
                        error("old bytes failed")
                    }
                    bytes.single().toInt()
                }
            }
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS))
                files[key] = byteArrayOf(2)
            } finally {
                release.countDown()
            }
            assertEquals(2, result.await())
            assertArrayEquals(byteArrayOf(2), files[key])
        }
    }

    @Test fun lateFallbackCannotOverwriteConcurrentSuccess() = runBlocking {
        val key = Key(11, 4, false)
        files[key] = byteArrayOf(1)
        session(11, false) {
            files[key] = byteArrayOf(2)
            byteArrayOf(3)
        }.use { reader ->
            reader.decodeOnline(4) { check(it.single().toInt() != 1) }
            assertArrayEquals(byteArrayOf(2), files[key])
        }
    }

    @Test fun failedFetchDoesNotEvictConcurrentSuccess() = runBlocking {
        val key = Key(11, 4, false)
        session(11, false) {
            files[key] = byteArrayOf(42)
            error("connection failed")
        }.use { reader ->
            assertTrue(runCatching { reader.decodeOnline(4) { it } }.isFailure)
            assertArrayEquals(byteArrayOf(42), files[key])
        }
    }

    @Test fun cachedDecodeFailureEvictsOnlyMatchingResolution() = runBlocking {
        files[Key(11, 4, false)] = byteArrayOf(1)
        files[Key(11, 4, true)] = byteArrayOf(2)
        files[Key(22, 4, false)] = byteArrayOf(3)
        var retries = 0
        session(11, false) {
            retries++
            assertFalse(files.containsKey(Key(11, 4, false)))
            byteArrayOf(9)
        }.use { reader ->
            val result = reader.decodeOnline(4) {
                if (it.single().toInt() == 1) error("invalid image")
                it.single().toInt()
            }
            assertEquals(9, result)
            assertEquals(1, retries)
            assertArrayEquals(byteArrayOf(9), files[Key(11, 4, false)])
            assertArrayEquals(byteArrayOf(2), files[Key(11, 4, true)])
            assertArrayEquals(byteArrayOf(3), files[Key(22, 4, false)])
        }
    }

    @Test fun validCacheHitDecodesOnceWithoutFetching() = runBlocking {
        files[Key(11, 4, true)] = byteArrayOf(7)
        var decodes = 0
        session(11, true) { error("unexpected network") }.use { reader ->
            val result = reader.decodeOnline(4) {
                decodes++
                it.single().toInt()
            }
            assertEquals(7, result)
            assertEquals(1, decodes)
        }
    }

    @Test fun threeBlockedRequestsDoNotHoldDecodeSlotsOrBlockNextSession() = runBlocking {
        val started = CountDownLatch(3)
        val release = CountDownLatch(1)
        val old = session(11, false) {
            started.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            byteArrayOf(1)
        }
        val blocked = List(3) { async(Dispatchers.IO) { old.decodeOnline(4) { it } } }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            old.close()
            session(22, true) { byteArrayOf(2) }.use { current ->
                withTimeout(3000) {
                    assertEquals(3, current.decodeLocal({ byteArrayOf(3) }) { it.single().toInt() })
                    assertEquals(2, current.decodeOnline(4) { it.single().toInt() })
                }
            }
        } finally {
            release.countDown()
            old.close()
        }
        blocked.forEach { it.join() }
    }

    @Test fun concurrentPageConsumersShareOneFetchAndBitmap() = runBlocking {
        val calls = AtomicInteger()
        val decodes = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        session(11, true) { byteArrayOf(7) }.use { reader ->
            suspend fun load() = reader.page(4) {
                calls.incrementAndGet()
                started.complete(Unit)
                release.await()
                val bitmap = reader.decodeOnline(4) {
                    decodes.incrementAndGet()
                    Surface.makeRasterN32Premul(1, 1).use { it.makeImageSnapshot().toComposeImageBitmap() }
                }
                DecodeResult(bitmap, null)
            }
            withTimeout(5000) {
                val first = async { load() }
                started.await()
                val other = List(3) { async { load() } }
                first.cancel()
                release.complete(Unit)
                val result = other.first().await().bitmap
                assertNotNull(result)
                other.forEach { assertSame(result, it.await().bitmap) }
                assertSame(result, load().bitmap)
                assertEquals(1, calls.get())
                assertEquals(1, decodes.get())
            }
        }
    }

    @Test fun failedPageCanBeRetried() = runBlocking {
        session(11, true) { error("unused") }.use { reader ->
            assertEquals("first", reader.page(4) { DecodeResult(null, "first") }.error)
            assertEquals("retry", reader.page(4) { DecodeResult(null, "retry") }.error)
        }
    }
}
