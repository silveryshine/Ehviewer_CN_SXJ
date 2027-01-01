package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.core.platform.StorageRef
import com.hippo.ehviewer.core.platform.Storage
import com.hippo.ehviewer.desktop.platform.NioStorageRef
import com.hippo.ehviewer.spider.SpiderDen

/**
 * 本地库下载目录访问和页号识别。
 * 文件名规则与 SpiderDen.generateImageFilename/findImageFile 保持一致。
 */
internal object LibraryLocalFiles {
    fun scan(
        dir: StorageRef?,
        verifyImages: Boolean = true,
        reuse: (String) -> Set<Int>? = { null },
    ): Pair<String, Set<Int>> {
        if (dir == null) return "unmapped" to emptySet()
        return (dir as NioStorageRef).scanImages(::pageIndex, verifyImages, reuse)
    }

    fun deleteDownload(storage: Storage, item: LibraryItem) {
        require(item.sourceType == LibraryItem.SOURCE_DOWNLOAD)
        val dir = SpiderDen.getExistingGalleryDownloadDir(storage, item) ?: return
        (dir as NioStorageRef).deleteGallery()
    }

    private val PAGE_FILE_PATTERN = Regex(
        """^(\d{8})\.(jpe?g|png|gif|webp)$""",
        RegexOption.IGNORE_CASE,
    )

    private fun pageIndex(name: String): Int? =
        PAGE_FILE_PATTERN.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it > 0 }?.minus(1)

    fun pageNumbers(names: Iterable<String>): Set<Int> = names.mapNotNullTo(HashSet(), ::pageIndex)

    fun completePages(files: Iterable<StorageRef>): Set<Int> = files.mapNotNullTo(HashSet()) { file ->
        pageIndex(file.name())?.takeIf { file.isCompleteImage }
    }

    fun missingPages(knownPages: Int, presentPages: Set<Int>): Set<Int> {
        if (knownPages <= 0) return emptySet()
        return (0 until knownPages).filterTo(LinkedHashSet()) { it !in presentPages }
    }

    fun needsCompletion(
        sourceType: String,
        knownPages: Int,
        presentPages: Set<Int>,
        missingPages: Set<Int>,
    ): Boolean = sourceType == LibraryItem.SOURCE_DOWNLOAD &&
        (presentPages.isEmpty() || (knownPages > 0 && missingPages.isNotEmpty()))
}
