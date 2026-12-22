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

/** Merge into unpublished database rows only. The snapshot owns membership and metadata. */
internal fun mergeLibrarySnapshot(
    snapshot: List<LibraryItem>,
    displayed: List<LibraryItem>,
    detail: LibraryItem?,
    labelsEdited: Boolean,
) {
    if (displayed.isEmpty() && detail == null) return
    val byId = displayed.associateBy { it.gid }
    for (row in snapshot) {
        val current = byId[row.gid]
        val open = detail?.takeIf { it.gid == row.gid }
        val latest = if (open != null && (current == null || open.lastReadTime > current.lastReadTime)) open else current
        if (latest != null && latest.lastReadTime > row.lastReadTime) {
            row.lastPage = latest.lastPage
            row.lastReadTime = latest.lastReadTime
        }
        if (labelsEdited) (current ?: open)?.let { row.label = it.label }
    }
}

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
