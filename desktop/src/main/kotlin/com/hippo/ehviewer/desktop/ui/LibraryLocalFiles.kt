package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.core.platform.StorageRef

/**
 * 本地下载页号的纯逻辑部分，便于单元测试。
 * 文件名规则与 SpiderDen.generateImageFilename/findImageFile 保持一致。
 */
internal object LibraryLocalFiles {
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
        missingPages: Set<Int>,
    ): Boolean = sourceType == LibraryItem.SOURCE_DOWNLOAD &&
        (knownPages <= 0 || missingPages.isNotEmpty())
}
