package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.dao.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryLocalFilesTest {
    @Test
    fun parsesSupportedPageFilesOnly() {
        val present = LibraryLocalFiles.pageNumbers(
            listOf(
                "00000001.jpg",
                "00000003.PNG",
                "00000004.webp",
                "00000005.jpeg",
                "00000006.gif",
                "00000007.bmp",
                "thumb.jpg",
                "00000010.jpg.bak",
            )
        )
        assertEquals(setOf(0, 2, 3, 4, 5), present)
    }

    @Test
    fun detectsPartiallyMissingPages() {
        val present = LibraryLocalFiles.pageNumbers(listOf("00000001.jpg", "00000003.png"))
        val missing = LibraryLocalFiles.missingPages(5, present)

        assertEquals(setOf(1, 3, 4), missing)
        assertTrue(
            LibraryLocalFiles.needsCompletion(
                LibraryItem.SOURCE_DOWNLOAD,
                5,
                present,
                missing,
            )
        )
    }

    @Test
    fun completeDownloadDoesNotNeedCompletion() {
        val present = LibraryLocalFiles.pageNumbers(
            listOf("00000001.jpg", "00000002.jpg", "00000003.jpg")
        )
        val missing = LibraryLocalFiles.missingPages(3, present)

        assertTrue(missing.isEmpty())
        assertFalse(
            LibraryLocalFiles.needsCompletion(
                LibraryItem.SOURCE_DOWNLOAD,
                3,
                present,
                missing,
            )
        )
    }

    @Test
    fun unknownPageCountWithoutImagesNeedsCompletion() {
        assertTrue(
            LibraryLocalFiles.needsCompletion(
                LibraryItem.SOURCE_DOWNLOAD,
                0,
                emptySet(),
                emptySet(),
            )
        )
    }

    @Test
    fun unknownPageCountWithLocalImagesIsNotMissing() {
        assertFalse(
            LibraryLocalFiles.needsCompletion(
                LibraryItem.SOURCE_DOWNLOAD,
                0,
                setOf(0, 1),
                emptySet(),
            )
        )
        assertFalse(
            LibraryLocalFiles.needsCompletion(
                LibraryItem.SOURCE_ZIP,
                0,
                emptySet(),
                emptySet(),
            )
        )
    }
}
