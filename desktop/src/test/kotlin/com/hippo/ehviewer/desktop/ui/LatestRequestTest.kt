package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.dao.LibraryItem
import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LatestRequestTest {
    @Test
    fun lateLibraryLoadCannotRestoreDeletedRowsFailNewViewOrReplaceItsScan() = runBlocking {
        for (fail in listOf(false, true)) {
            val request = LatestRequest(this)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val scanning = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val deleted = LibraryItem(1)
            val kept = LibraryItem(2)
            var state = LibraryUiState(loading = true, items = listOf(deleted, kept))
            var detail: LibraryItem? = deleted
            var scans = 0
            withContext(Dispatchers.Swing) {
                request.start({
                    val stale = listOf(deleted, kept)
                    entered.complete(Unit)
                    withContext(NonCancellable) { release.await() }
                    if (fail) error("stale failure")
                    stale
                }) {
                    state = LibraryUiState(items = it.getOrDefault(emptyList()), error = it.exceptionOrNull()?.message)
                    detail = deleted
                    scans++
                }
            }
            val old = coroutineContext.job.children.single()
            try {
                withTimeout(5000) { entered.await() }
                withContext(Dispatchers.Swing) {
                    request.start({ listOf(kept) }) { result ->
                        state = LibraryUiState(items = result.getOrThrow())
                        detail = state.items.firstOrNull { it.gid == deleted.gid }
                        scans++
                        launch(Dispatchers.IO) {
                            try {
                                scanning.complete(Unit)
                                awaitCancellation()
                            } finally {
                                stopped.complete(Unit)
                            }
                        }
                    }
                }
                withTimeout(5000) { scanning.await() }
                release.complete(Unit)
                withTimeout(5000) { old.join() }
                assertEquals(LibraryUiState(items = listOf(kept)), state)
                assertNull(detail)
                assertEquals(1, scans)
                assertFalse(stopped.isCompleted)
                withContext(Dispatchers.Swing) { request.start({ Unit }) {} }
                withTimeout(5000) { stopped.await() }
            } finally {
                release.complete(Unit)
                withContext(Dispatchers.Swing) { request.cancel() }
            }
            coroutineContext.job.children.toList().joinAll()
        }
    }

    @Test
    fun oldAppendCannotPublishSuccessOrErrorIntoNewSearch() = runBlocking {
        for (fail in listOf(false, true)) {
            val slot = LatestRequest(this)
            val entered = CompletableDeferred<Unit>()
            val published = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val first = GalleryInfo().apply { gid = 1 }
            val second = GalleryInfo().apply { gid = 2 }
            var state = ListUiState(items = listOf(first), pages = 7, nextHref = "A2")
            withContext(Dispatchers.Swing) {
                state = state.beginLoad("A", true)
                assertEquals(listOf(first), state.items)
                slot.start({
                    entered.complete(Unit)
                    check(release.await(5, TimeUnit.SECONDS))
                    if (fail) error("A failed")
                    first
                }) { result ->
                    state = state.copy(items = state.items + result.getOrDefault(first), error = "stale", nextHref = "A3")
                }
            }
            try {
                withTimeout(5000) { entered.await() }
                withContext(Dispatchers.Swing) {
                    state = state.beginLoad("B", false)
                    assertEquals(ListUiState(title = "B", loading = true), state)
                    slot.start({ second }) {
                        state = state.copy(items = listOf(it.getOrThrow()), loading = false, nextHref = "B2")
                        published.complete(Unit)
                    }
                }
                withTimeout(5000) { published.await() }
            } finally {
                release.countDown()
            }
            coroutineContext.job.children.toList().joinAll()
            assertEquals(ListUiState(title = "B", items = listOf(second), nextHref = "B2"), state)
        }
    }

    @Test
    fun detailRefreshAndBackDiscardLateResultsEvenForSameGid() = runBlocking {
        for (gid in listOf(1L, 2L, null)) {
            val slot = LatestRequest(this)
            val entered = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            var state: DetailUiState? = DetailUiState(loading = true)
            val published = CompletableDeferred<Unit>()
            val old = GalleryDetail().apply { this.gid = 1 }
            val detail = GalleryDetail().apply { this.gid = gid ?: 0 }
            withContext(Dispatchers.Swing) {
                slot.start({
                    entered.complete(Unit)
                    check(release.await(5, TimeUnit.SECONDS))
                    if (gid == old.gid) error("late failure")
                    old
                }) { state = DetailUiState(detail = it.getOrNull(), error = it.exceptionOrNull()?.message) }
            }
            try {
                withTimeout(5000) { entered.await() }
                withContext(Dispatchers.Swing) {
                    if (gid == null) {
                        slot.cancel()
                        state = null
                    } else {
                        slot.start({ detail }) {
                            state = DetailUiState(detail = it.getOrThrow())
                            published.complete(Unit)
                        }
                    }
                }
                if (gid != null) withTimeout(5000) { published.await() }
            } finally {
                release.countDown()
            }
            coroutineContext.job.children.toList().joinAll()
            assertEquals(if (gid == null) null else DetailUiState(detail = detail), state)
        }
    }
}
