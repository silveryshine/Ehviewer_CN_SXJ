package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.client.data.ArchiverData
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.desktop.archive.ArchiveTask
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import javax.swing.SwingUtilities

class ArchiveDialogControllerTest {

    private fun detail(gid: Long, token: String, pages: Int = 10) = GalleryDetail().apply {
        this.gid = gid
        this.token = token
        this.pages = pages
        this.title = "Gallery $gid"
        this.archiveUrl = "https://e-hentai.org/archiver.php?gid=$gid&token=$token"
    }

    private fun archiverData(formUrl: String) = ArchiverData().apply {
        originalUrl = formUrl
        resampleUrl = "$formUrl&res=1"
    }

    private fun drainSwing() {
        SwingUtilities.invokeAndWait {}
    }

    @Test
    fun closedDialogIgnoresLateResponse() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val gate = CompletableDeferred<ArchiverData?>()
            val controller = ArchiveDialogController(scope, ::OkHttpClient, fetch = { _, _ -> gate.await() })
            val a = detail(1001L, "tokA")

            SwingUtilities.invokeAndWait { controller.open(a) }
            SwingUtilities.invokeAndWait { controller.close() }
            gate.complete(archiverData("https://e-hentai.org/form/A"))
            Thread.sleep(50)
            drainSwing()

            assertNull(controller.state)
            assertNull(controller.resolveSubmission(true))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun supersededGalleryResponseNeverOverwritesOrCrossesSubmission() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val gateA = CompletableDeferred<ArchiverData?>()
            val gateB = CompletableDeferred<ArchiverData?>()
            val controller = ArchiveDialogController(scope, ::OkHttpClient, fetch = { _, d ->
                if (d.gid == 1001L) gateA.await() else gateB.await()
            })
            val a = detail(1001L, "tokA", pages = 20)
            val b = detail(1002L, "tokB", pages = 20)

            SwingUtilities.invokeAndWait { controller.open(a) }
            SwingUtilities.invokeAndWait { controller.open(b) }
            gateB.complete(archiverData("https://e-hentai.org/form/B"))
            Thread.sleep(50)
            drainSwing()

            // Late response for A arrives after B has already loaded.
            gateA.complete(archiverData("https://e-hentai.org/form/A"))
            Thread.sleep(50)
            drainSwing()

            val submission = controller.resolveSubmission(true)
            assertNotNull(submission)
            assertEquals(1002L, submission!!.detail.gid)
            assertEquals("tokB", submission.detail.token)
            assertEquals("https://e-hentai.org/form/B", submission.formUrl)

            // Unrelated task progress must not overwrite current dialog state.
            val unrelatedTask = ArchiveTask(
                id = 99L, gid = 9999L, token = "tokX", title = "Other",
                archiveUrl = "", formUrl = "", origin = true, tempPath = "",
                status = ArchiveTaskStatus.FAILED, error = "other failed",
            )
            SwingUtilities.invokeAndWait { controller.syncTask(unrelatedTask) }
            assertNull(controller.state?.error)
        } finally {
            scope.cancel()
        }
    }
}
