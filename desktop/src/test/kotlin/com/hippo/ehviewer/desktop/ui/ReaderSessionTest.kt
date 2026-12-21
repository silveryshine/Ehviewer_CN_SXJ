package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.desktop.ReaderPageStore
import com.hippo.ehviewer.spider.SpiderQueen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ReaderSessionTest {
    private data class Key(val gid: Long, val page: Int, val origin: Boolean)
    private val files = ConcurrentHashMap<Key, ByteArray>()
    private val store = object : ReaderPageStore {
        override fun get(gid: Long, index: Int, originImage: Boolean) = files[Key(gid, index, originImage)]
        override fun put(gid: Long, index: Int, originImage: Boolean, bytes: ByteArray) {
            files[Key(gid, index, originImage)] = bytes
        }
        override fun remove(gid: Long, index: Int, originImage: Boolean) {
            files.remove(Key(gid, index, originImage))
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
        session(11, false) { error("expected cache hit") }.use { reader ->
            assertTrue(runCatching { reader.decodeOnline(4) { error("invalid image") } }.isFailure)
            assertEquals(setOf(Key(11, 4, true), Key(22, 4, false)), files.keys)
        }
    }
}
