package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.client.data.ArchiverData
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.desktop.archive.ArchiveTask
import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ArchiveDialogControllerTest {
    private fun gallery(id: Long, key: String) = GalleryDetail().apply {
        gid = id
        token = key
        title = "gallery-$key"
        pages = 2
        archiveUrl = "https://example.test/$id/$key"
    }

    @Test fun lateSuccessAndFailureCannotChangeSubmission() = runBlocking {
        for (id in listOf(1L, 2L)) for (fail in listOf(false, true)) {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val submitted = mutableListOf<ArchiveTask>()
            val form = ArchiverData().apply { originalUrl = "B-original"; resampleUrl = "B-small" }
            val controller = ArchiveDialogController(this, { OkHttpClient() }, Path.of("tmp"),
                fetch = { _, request ->
                    if (request.token == "A") {
                        entered.countDown()
                        check(release.await(5, TimeUnit.SECONDS))
                        if (fail) error("old error")
                        ArchiverData().apply { originalUrl = "A" }
                    } else form
                }, submit = { submitted.add(it) })
            withContext(Dispatchers.Swing) { controller.open(gallery(1, "A")) }
            val old = coroutineContext.job.children.single()
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                val detail = gallery(id, "B")
                withContext(Dispatchers.Swing) {
                    controller.close()
                    controller.open(detail)
                    detail.gid = 999
                    detail.token = "changed"
                    detail.pages = 9
                }
                coroutineContext.job.children.filter { it !== old }.toList().joinAll()
                form.originalUrl = "changed"
            } finally { release.countDown() }
            old.join()
            withContext(Dispatchers.Swing) {
                val state = controller.state!!
                assertNull(state.error)
                assertFalse(state.request.matches(ArchiveTask(gid = 1, token = "A", archiveUrl = "https://example.test/1/A")))
                controller.start(state, !fail)
                val task = submitted.single()
                assertEquals(id, task.gid)
                assertEquals("B", task.token)
                assertEquals("gallery-B", task.title)
                assertEquals(2, task.pages)
                assertEquals("https://example.test/$id/B", task.archiveUrl)
                assertEquals(if (fail) "B-small" else "B-original", task.formUrl)
                assertEquals(Path.of("tmp", "$id-${task.id}.zip"), Path.of(task.tempPath))
                assertTrue(state.request.matches(task))
            }
        }
    }

    @Test fun staleButtonsAndDismissCannotActOnIdenticalReopen() = runBlocking {
        var submissions = 0
        val controller = ArchiveDialogController(this, { OkHttpClient() }, Path.of("tmp"),
            fetch = { _, _ -> ArchiverData().apply { originalUrl = "form" } },
            submit = { submissions++; true })
        val detail = gallery(1, "A")
        suspend fun open(): ArchiveUiState {
            withContext(Dispatchers.Swing) { controller.open(detail) }
            coroutineContext.job.children.toList().joinAll()
            return controller.state!!
        }
        val old = open()
        val current = open()
        withContext(Dispatchers.Swing) {
            controller.close(old.request)
            controller.start(old, true)
            assertSame(current, controller.state)
            assertEquals(0, submissions)
            controller.close()
            controller.start(current, true)
            assertEquals(0, submissions)
        }
    }

    @Test fun closeCancelsRealCallAndIgnoresLateResult() = runBlocking {
        val entered = CompletableDeferred<okhttp3.Call>()
        val release = CountDownLatch(1)
        val base = OkHttpClient.Builder().addInterceptor { chain ->
            entered.complete(chain.call())
            check(release.await(5, TimeUnit.SECONDS))
            throw java.io.IOException("late")
        }.build()
        val controller = ArchiveDialogController(this, { base }, Path.of("tmp"),
            fetch = { client, request ->
                try {
                    client.newCall(Request.Builder().url(request.url).build()).execute().close()
                } catch (_: java.io.IOException) { }
                ArchiverData().apply { originalUrl = "late" }
            }, submit = { error("unexpected task") })
        withContext(Dispatchers.Swing) { controller.open(gallery(1, "A")) }
        val old = coroutineContext.job.children.single()
        try {
            val call = withTimeout(5000) { entered.await() }
            withContext(Dispatchers.Swing) { controller.close() }
            assertTrue(call.isCanceled())
        } finally { release.countDown() }
        old.join()
        assertNull(controller.state)
    }
}
