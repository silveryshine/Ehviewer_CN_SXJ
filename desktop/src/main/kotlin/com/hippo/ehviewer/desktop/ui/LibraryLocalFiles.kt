package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.dao.LibraryItem

/**
 * 本地下载页号的纯逻辑部分，便于单元测试。
 * 文件名规则与 SpiderDen.generateImageFilename/findImageFile 保持一致。
 */
internal object LibraryLocalFiles {
    private val PAGE_FILE_PATTERN = Regex(
        """^(\d{8})\.(jpe?g|png|gif|webp)$""",
        RegexOption.IGNORE_CASE,
    )

    fun pageNumbers(names: Iterable<String>): Set<Int> {
        val result = HashSet<Int>()
        for (name in names) {
            val match = PAGE_FILE_PATTERN.matchEntire(name) ?: continue
            val number = match.groupValues[1].toIntOrNull() ?: continue
            if (number > 0) result.add(number - 1)
        }
        return result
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
