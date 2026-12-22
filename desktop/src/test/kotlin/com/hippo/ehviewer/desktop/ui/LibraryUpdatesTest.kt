package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.dao.LibraryItem
import org.junit.Assert.*
import org.junit.Test

class LibraryUpdatesTest {
    @Test
    fun staleRefreshKeepsNewestProgressWithoutResurrectingDeletedRows() {
        val rows = listOf(
            LibraryItem(1).apply { title = "fresh metadata"; label = "old"; lastReadTime = 10 },
            LibraryItem(2).apply { lastPage = 5; lastReadTime = 50 },
            LibraryItem(3).apply { lastPage = 8; lastReadTime = 10 },
        )
        val displayed = listOf(
            LibraryItem(1).apply { lastPage = 4; lastReadTime = 20; label = "new" },
            LibraryItem(2).apply { lastPage = 11; lastReadTime = 40 },
            LibraryItem(3).apply { lastPage = 2; lastReadTime = 30 },
            LibraryItem(4).apply { lastReadTime = 60 },
        )
        val detail = LibraryItem(1).apply { lastPage = 1; lastReadTime = 25 }
        mergeLibrarySnapshot(rows, displayed, detail, labelsEdited = true)
        assertEquals(listOf(1L, 2L, 3L), rows.map { it.gid })
        assertEquals(listOf(1, 5, 2), rows.map { it.lastPage })
        assertEquals(listOf(25L, 50L, 30L), rows.map { it.lastReadTime })
        assertEquals("new", rows.first().label)
        assertEquals("fresh metadata", rows.first().title)
        assertEquals(4, displayed.first().lastPage)
    }

    @Test
    fun progressMergeDoesNotReplaceNewDatabaseLabels() {
        val row = LibraryItem(1).apply { label = "from database" }
        val current = LibraryItem(1).apply { label = "stale"; lastPage = 7; lastReadTime = 9 }
        mergeLibrarySnapshot(listOf(row), listOf(current), null, labelsEdited = false)
        assertEquals("from database", row.label)
        assertEquals(7, row.lastPage)
    }

    @Test
    fun lateProgressPreservesListAndDetailEditsAndDoesNotMutatePreviousRows() {
        val saved = LibraryItem(8).apply {
            label = "old"
            lastPage = 9
            lastReadTime = 42
            title = "stale"
        }
        val list = LibraryItem(8).apply { title = "list"; label = "old"; imageMode = 1 }
        val detail = LibraryItem(8).apply { title = "detail"; label = "old"; imageMode = 2 }
        for (row in listOf(list, detail)) {
            val renamed = row.withLabel("new")
            val result = renamed.withProgress(saved)
            assertEquals("new", result.label)
            assertEquals(row.title, result.title)
            assertEquals(row.imageMode, result.imageMode)
            assertEquals(9, result.lastPage)
            assertEquals(42L, result.lastReadTime)
            assertEquals("old", row.label)
            assertEquals(0, renamed.lastPage)
            assertEquals(9, result.withLabel(null).lastPage)
            assertNull(result.withLabel(null).label)
        }
        assertEquals("old", saved.label)
    }

    @Test
    fun batchLabelUpdatesOnlyReplaceMatchingRowsAndKeepProgress() {
        val row = LibraryItem(1).apply { label = "old"; lastPage = 8 }
        val other = LibraryItem(2)
        val original = LibraryUiState(items = listOf(row, other))
        val changed = original.updateRows { if (it.gid == 1L) it.withLabel("new") else it }
        assertSame(other, changed.items[1])
        assertEquals("old", original.items[0].label)
        assertEquals("new", changed.items[0].label)
        assertEquals(8, changed.items[0].lastPage)
        assertSame(changed, changed.updateRows { it.withProgress(LibraryItem(3)) })
    }

    @Test
    fun unrelatedOrOlderProgressLeavesRowUntouched() {
        val row = LibraryItem(1).apply { lastReadTime = 25; lastPage = 4 }
        assertSame(row, row.withProgress(LibraryItem(2).apply { lastReadTime = 26 }))
        assertSame(row, row.withProgress(LibraryItem(1).apply { lastReadTime = 24 }))
        assertSame(row, row.withLabel(null))
    }
}
