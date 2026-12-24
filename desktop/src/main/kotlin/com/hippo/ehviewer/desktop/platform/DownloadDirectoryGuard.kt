package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.spider.SpiderDen
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal fun validateGalleryLeafName(name: String?): String? =
    name?.takeIf { SpiderDen.isValidDirectoryName(it) }

/**
 * Resolve a single gallery directory directly under [root], rejecting path traversal,
 * invalid Windows leaf names, symbolic links and Windows directory junctions.
 */
internal fun resolveGalleryDirectory(root: Path, leafName: String, createIfMissing: Boolean = false): Path {
    require(SpiderDen.isValidDirectoryName(leafName)) { "下载目录名无效：$leafName" }
    val normalizedRoot = root.toAbsolutePath().normalize()
    val target = normalizedRoot.resolve(leafName).normalize()
    require(target.parent == normalizedRoot && target != normalizedRoot && target.fileName.toString() == leafName) {
        "下载目录越界：$target"
    }
    if (createIfMissing) {
        Files.createDirectories(normalizedRoot)
        if (Files.notExists(target, NOFOLLOW_LINKS)) {
            Files.createDirectory(target)
        }
    }
    if (!Files.notExists(target, NOFOLLOW_LINKS)) {
        verifyChildDirectory(normalizedRoot, target, "画廊目录")
    }
    return target
}

/**
 * Verify that an existing [child] is a real directory directly inside [parent],
 * without being a symbolic link or Windows junction/reparse point.
 */
internal fun verifyChildDirectory(parent: Path, child: Path, label: String = "目录"): Path {
    val normalizedParent = parent.toAbsolutePath().normalize()
    val normalizedChild = child.toAbsolutePath().normalize()
    require(normalizedChild.parent == normalizedParent && normalizedChild != normalizedParent) {
        "${label}越界：$normalizedChild"
    }
    check(!Files.isSymbolicLink(normalizedChild)) { "${label}不能是符号链接：$normalizedChild" }
    check(Files.isDirectory(normalizedChild, NOFOLLOW_LINKS)) { "${label}不是有效目录：$normalizedChild" }
    val realParent = normalizedParent.toRealPath()
    val realChild = normalizedChild.toRealPath()
    check(realChild.parent == realParent && realChild.fileName == normalizedChild.fileName) {
        "${label}已重定向：$normalizedChild"
    }
    return normalizedChild
}

/**
 * Recursively delete a gallery directory under [root] without ever following
 * symbolic links or Windows directory junctions.
 */
internal fun deleteGalleryTreeSafely(root: Path, leafName: String): Boolean {
    if (!SpiderDen.isValidDirectoryName(leafName)) return false
    val normalizedRoot = root.toAbsolutePath().normalize()
    val target = normalizedRoot.resolve(leafName).normalize()
    if (target.parent != normalizedRoot || target == normalizedRoot) return false
    if (Files.notExists(target, NOFOLLOW_LINKS)) return true
    return try {
        verifyChildDirectory(normalizedRoot, target, "画廊目录")
        deleteDirectoryTreeNoFollow(target)
        true
    } catch (_: Exception) {
        false
    }
}

/**
 * Delete a directory and its contents without following symbolic links or Windows junctions.
 * Links and junctions inside [dir] are unlinked themselves without touching their targets.
 */
internal fun deleteDirectoryTreeNoFollow(dir: Path) {
    val normalized = dir.toAbsolutePath().normalize()
    if (Files.notExists(normalized, NOFOLLOW_LINKS)) return
    check(!Files.isSymbolicLink(normalized)) { "拒绝递归删除符号链接：$normalized" }
    val realDir = normalized.toRealPath()
    Files.list(normalized).use { stream ->
        val children = stream.toList()
        for (child in children) {
            if (Files.isSymbolicLink(child)) {
                Files.deleteIfExists(child)
            } else if (Files.isDirectory(child, NOFOLLOW_LINKS)) {
                val childReal = try {
                    child.toRealPath()
                } catch (_: IOException) {
                    // Broken junction or reparse point: remove the link entry only.
                    null
                }
                if (childReal == null || childReal.parent != realDir) {
                    // Windows junction pointing outside: unlink only, never recurse.
                    Files.deleteIfExists(child)
                } else {
                    deleteDirectoryTreeNoFollow(child)
                }
            } else {
                Files.deleteIfExists(child)
            }
        }
    }
    Files.deleteIfExists(normalized)
}
