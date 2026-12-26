package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.spider.SpiderDen
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** The configured root may be on a mounted volume. Pin its identity for the lifetime of a handle. */
internal fun checkGalleryDirectory(root: Path, target: Path, expectedRealRoot: Path? = null) {
    val parent = root.toAbsolutePath().normalize()
    val child = target.toAbsolutePath().normalize()
    check(target.toAbsolutePath() == child && child.parent == parent && SpiderDen.isValidDirectoryName(child.fileName.toString())) {
        "画廊目录无效：$target"
    }
    if (expectedRealRoot != null) check(parent.toRealPath() == expectedRealRoot) { "下载根目录已改变：$parent" }
    if (!Files.notExists(child, NOFOLLOW_LINKS)) checkChild(parent, child, true)
}

internal fun checkChild(
    parent: Path, child: Path, directory: Boolean?, realParent: Path = parent.toRealPath(),
): BasicFileAttributes {
    check(child.parent == parent && child == child.normalize()) { "路径越界：$child" }
    val attrs = Files.readAttributes(child, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    val expected = when (directory) {
        true -> attrs.isDirectory
        false -> attrs.isRegularFile
        null -> attrs.isDirectory || attrs.isRegularFile
    }
    check(!attrs.isSymbolicLink && !attrs.isOther && expected) {
        "拒绝链接或异常文件：$child"
    }
    // Also reject junctions and short-name aliases. On Windows Path.equals ignores case.
    check(child.toRealPath() == realParent.resolve(child.fileName)) { "路径已重定向：$child" }
    return attrs
}

/** Inspect the entire tree before removing anything. Unknown links are preserved for manual review. */
internal fun deleteCheckedTree(dir: Path, verify: () -> Unit) {
    val order = ArrayList<Path>()
    fun collect(parent: Path) {
        Files.list(parent).use { stream ->
            for (child in stream.toList()) {
                val directory = Files.isDirectory(child, NOFOLLOW_LINKS)
                checkChild(parent, child, directory)
                if (directory) collect(child) else order.add(child)
            }
        }
        order.add(parent)
    }
    verify()
    if (Files.notExists(dir, NOFOLLOW_LINKS)) return
    checkChild(dir.parent, dir, true)
    collect(dir)
    verify()
    val real = dir.toRealPath()
    for (path in order) {
        check(path.toRealPath() == real.resolve(dir.relativize(path))) { "清理目录已改变：$path" }
        Files.delete(path)
    }
}
