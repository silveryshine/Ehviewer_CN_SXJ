package com.hippo.ehviewer.desktop.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchiveTaskTest {

    @Test
    fun taskJsonRoundTripKeepsResumeState() {
        val task = ArchiveTask(
            id = 1L,
            gid = 4404342L,
            token = "token",
            title = "archive",
            archiveUrl = "https://example/archiver.php",
            formUrl = "https://example/archive.zip",
            origin = true,
            tempPath = "C:/temp/archive.zip",
            downloadedBytes = 50L,
            totalBytes = 100L,
            status = ArchiveTaskStatus.PAUSED,
            message = "已暂停",
        )
        val restored = ArchiveTaskCodec.fromJson(ArchiveTaskCodec.toJson(task))
        assertEquals(task.gid, restored.gid)
        assertEquals(task.tempPath, restored.tempPath)
        assertEquals(task.downloadedBytes, restored.downloadedBytes)
        assertEquals(task.totalBytes, restored.totalBytes)
        assertEquals(ArchiveTaskStatus.PAUSED, restored.status)
        assertEquals(0.5f, restored.progress)
    }

    @Test
    fun unknownTotalHasNoProgress() {
        assertNull(ArchiveTask(totalBytes = -1L).progress)
        assertEquals(-1L, ArchiveTaskCodec.fromJson("{}").totalBytes)
        assertEquals(0L, ArchiveTaskCodec.fromJson("""{"totalBytes":0}""").totalBytes)
    }
}
