package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.dao.LibraryItem

internal fun LibraryItem.withProgress(saved: LibraryItem): LibraryItem {
    if (gid != saved.gid || saved.lastReadTime < lastReadTime) return this
    if (lastReadTime == saved.lastReadTime && lastPage == saved.lastPage) return this
    return shallowCopy().apply {
        lastReadTime = saved.lastReadTime
        lastPage = saved.lastPage
    }
}

internal fun LibraryItem.withLabel(value: String?): LibraryItem =
    if (label == value) this else shallowCopy().apply { label = value }

/** Most online page turns have no matching library row. Allocate only on a change. */
internal fun LibraryUiState.updateRows(update: (LibraryItem) -> LibraryItem): LibraryUiState {
    var changed: MutableList<LibraryItem>? = null
    items.forEachIndexed { index, item ->
        val replacement = update(item)
        if (replacement !== item) {
            val rows = changed ?: items.toMutableList().also { changed = it }
            rows[index] = replacement
        }
    }
    return changed?.let { copy(items = it) } ?: this
}
