package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.data.userTag.UserTag
import com.hippo.ehviewer.client.parser.GalleryListParser
import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.*
import org.junit.Test

class WatchedControllerTest {
    private fun page(id: Long, next: String?) = GalleryListParser.Result().apply {
        galleryInfoList.add(GalleryInfo().apply { gid = id })
        nextHref = next
    }

    private suspend fun CoroutineScope.drain() {
        val parent = coroutineContext.job
        // Snapshot before entering withTimeout so the timeout itself isn't joined.
        repeat(2) {
            val jobs = parent.children.toList()
            withTimeout(5000) { jobs.joinAll() }
        }
    }

    @Test
    fun returningRetriesFailedOrPartialFirstPageButKeepsSuccessfulPage() = runBlocking {
        for (failure in listOf("tags", "page", "site")) {
            var calls = 0
            val tag = UserTag()
            val controller = WatchedController(this, { true }, { "first" }, {
                if (calls == 0 && failure == "tags") error("tags unavailable")
                listOf(tag)
            }) {
                calls++
                if (calls == 1 && failure == "page") error("page unavailable")
                page(calls.toLong(), null).apply {
                    if (calls == 1 && failure == "site") customErrorString = "Igneous wrong"
                }
            }
            withContext(Dispatchers.Swing) { controller.enter(true) }
            drain()
            if (failure == "tags") assertEquals(1L, controller.state.galleries.single().gid)
            repeat(2) {
                withContext(Dispatchers.Swing) {
                    controller.leave()
                    controller.enter(false)
                }
                drain()
            }
            assertEquals(2, calls)
            assertEquals(listOf(tag), controller.state.tags)
            assertEquals(2L, controller.state.galleries.single().gid)
            assertNull(controller.state.error)
        }
    }

    @Test
    fun overlappingEditsRefreshOnceAfterBothFinishAndKeepNewestMessage() = runBlocking {
        var loads = 0
        val release = CompletableDeferred<Unit>()
        val controller = WatchedController(this, { true }, { "home" }, { emptyList() }) {
            page((++loads).toLong(), null)
        }
        withContext(Dispatchers.Swing) { controller.enter(true) }
        drain()
        try {
            withContext(Dispatchers.Swing) {
                controller.changeTag("older", "failed") { release.await() }
                controller.changeTag("newer", "failed") {}
            }
            withTimeout(5000) {
                while (withContext(Dispatchers.Swing) { controller.message != "newer" }) delay(5)
            }
            withContext(Dispatchers.Swing) {
                assertFalse(controller.state.loading)
                assertEquals(1L, controller.state.galleries.single().gid)
            }
        } finally {
            release.complete(Unit)
        }
        drain()
        assertEquals(2, loads)
        assertEquals("newer", controller.message)
        assertEquals(2L, controller.state.galleries.single().gid)
    }

    @Test
    fun newerVisitWinsAgainstLateAppendSuccessAndFailure() = runBlocking {
        for (fail in listOf(false, true)) {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var url = "A"
            val first = UserTag()
            val second = UserTag()
            val controller = WatchedController(this, { true }, { url }, {
                listOf(if (url == "A") first else second)
            }) { href ->
                when (href) {
                    "A" -> page(1, "A2")
                    "B" -> page(2, "B2")
                    "A2" -> {
                        entered.complete(Unit)
                        withContext(NonCancellable) { release.await() }
                        if (fail) error("stale")
                        page(3, "A3")
                    }
                    else -> error(href)
                }
            }
            withContext(Dispatchers.Swing) { controller.enter(true) }
            drain()
            withContext(Dispatchers.Swing) {
                controller.more()
                controller.more()
            }
            try {
                withTimeout(5000) { entered.await() }
                withContext(Dispatchers.Swing) {
                    controller.leave()
                    url = "B"
                    controller.enter(true)
                }
                withTimeout(5000) {
                    while (withContext(Dispatchers.Swing) { controller.state.loading }) delay(5)
                }
            } finally {
                release.complete(Unit)
            }
            drain()
            assertEquals(listOf(second), controller.state.tags)
            assertEquals(listOf(2L), controller.state.galleries.map { it.gid })
            assertEquals("B2", controller.state.nextHref)
            assertNull(controller.state.error)
            assertFalse(controller.state.loading)
        }
    }

    @Test
    fun returningBeforeAnEditFinishesWaitsForSuccessFailureOrCancellation() = runBlocking {
        for (outcome in listOf("success", "failure", "cancel")) {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var calls = 0
            val controller = WatchedController(this, { true }, { "home" }, { emptyList() }) {
                page((++calls).toLong(), null)
            }
            withContext(Dispatchers.Swing) { controller.enter(true) }
            drain()
            try {
                withContext(Dispatchers.Swing) {
                    controller.changeTag("old success", "old failure") {
                        entered.complete(Unit)
                        release.await()
                        if (outcome == "cancel") throw CancellationException()
                        if (outcome == "failure") error("failed")
                    }
                }
                withTimeout(5000) { entered.await() }
                withContext(Dispatchers.Swing) {
                    controller.leave()
                    controller.enter(false)
                    controller.enter(true)
                    assertFalse(controller.state.loading)
                    assertEquals(1L, controller.state.galleries.single().gid)
                }
            } finally {
                release.complete(Unit)
            }
            drain()
            assertEquals(2, calls)
            assertEquals(2L, controller.state.galleries.single().gid)
            assertNull(controller.message)
        }
    }

    @Test
    fun editsAcrossVisitsShareOneRefreshAndOnlyCurrentMessage() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val controller = WatchedController(this, { true }, { "home" }, { emptyList() }) {
            page((++calls).toLong(), null)
        }
        withContext(Dispatchers.Swing) { controller.enter(true) }
        drain()
        try {
            withContext(Dispatchers.Swing) {
                controller.changeTag("old", "failed") { release.await() }
                controller.leave()
                controller.enter(false)
                controller.changeTag("current", "failed") {}
            }
            withTimeout(5000) {
                while (withContext(Dispatchers.Swing) { controller.message != "current" }) delay(5)
            }
            withContext(Dispatchers.Swing) {
                assertFalse(controller.state.loading)
                assertEquals(1L, controller.state.galleries.single().gid)
            }
        } finally {
            release.complete(Unit)
        }
        drain()
        assertEquals("current", controller.message)
        assertEquals(2, calls)
    }

    @Test
    fun lateTagChangeCannotRefreshOrPostMessageAfterLeaving() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val controller = WatchedController(this, { true }, { "home" }, { emptyList() }) {
            page((++calls).toLong(), null)
        }
        withContext(Dispatchers.Swing) { controller.enter(true) }
        drain()
        withContext(Dispatchers.Swing) {
            controller.changeTag("saved", "failed") {
                entered.complete(Unit)
                release.await()
            }
        }
        try {
            withTimeout(5000) { entered.await() }
            withContext(Dispatchers.Swing) { controller.leave() }
        } finally {
            release.complete(Unit)
        }
        drain()
        assertEquals(1, calls)
        assertNull(controller.message)
        withContext(Dispatchers.Swing) { controller.enter(false) }
        drain()
        assertEquals(2, calls)
        withContext(Dispatchers.Swing) { controller.changeTag("saved", "failed") {} }
        drain()
        assertEquals("saved", controller.message)
        assertEquals(3, calls)
    }

    @Test
    fun failedAppendCanRetryWithOriginalLinkAndTags() = runBlocking {
        val tag = UserTag()
        val calls = mutableListOf<String>()
        val controller = WatchedController(this, { true }, { "first" }, { listOf(tag) }) {
            calls.add(it)
            when (calls.size) {
                1 -> page(1, "next")
                2 -> error("timeout")
                else -> page(2, null)
            }
        }
        withContext(Dispatchers.Swing) { controller.enter(true) }
        drain()
        withContext(Dispatchers.Swing) { controller.more() }
        drain()
        assertEquals("timeout", controller.state.error)
        withContext(Dispatchers.Swing) { controller.more() }
        drain()
        assertEquals(listOf("first", "next", "next"), calls)
        assertEquals(listOf(tag), controller.state.tags)
        assertEquals(listOf(1L, 2L), controller.state.galleries.map { it.gid })
        assertNull(controller.state.error)
    }
}
