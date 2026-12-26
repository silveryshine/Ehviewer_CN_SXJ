package com.hippo.ehviewer.desktop.platform

import com.alibaba.fastjson.JSON
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.spider.SpiderDen
import java.sql.Connection
import org.slf4j.LoggerFactory

internal class GalleryDirectoryException(message: String) : IllegalStateException(message)

/** A malformed row must not take down schema upgrades or hide healthy galleries. */
internal fun decodeLibraryRow(gid: Long, data: String?): LibraryItem? {
    val item = try {
        JSON.parseObject(data, LibraryItem::class.java)
    } catch (error: RuntimeException) {
        LoggerFactory.getLogger(GalleryOwners::class.java).warn("本地库记录解析失败 gid={}", gid, error)
        return null
    }
    if (item == null || item.gid != gid) {
        LoggerFactory.getLogger(GalleryOwners::class.java).warn("本地库记录为空或编号不符 gid={}", gid)
        return null
    }
    return item
}

/** Only called under the repository lock. Existing duplicate owners must remain readable for repair. */
internal class GalleryOwners(private val db: Connection) {
    companion object {
        const val OWNER_LOOKUP = "SELECT gid FROM download_dirname WHERE dir_key=? AND gid<>? UNION ALL " +
            "SELECT gid FROM library WHERE dir_key=? AND gid<>? UNION ALL " +
            "SELECT gid FROM library WHERE source_key=? AND gid<>? LIMIT 1"
    }

    fun key(name: String) = name.uppercase()

    private fun keys(item: LibraryItem): List<String> =
        if (item.sourceType == LibraryItem.SOURCE_DOWNLOAD) listOfNotNull(item.downloadDirname, item.sourcePath)
        else emptyList()

    // Backfill only during schema upgrade, without rewriting any legacy paths or JSON.
    fun migrate() {
        db.createStatement().use { st ->
            fun missing(table: String, column: String) = st.executeQuery("PRAGMA table_info($table)").use {
                while (it.next()) if (it.getString("name") == column) return@use false
                true
            }
            if (missing("download_dirname", "dir_key")) {
                st.execute("ALTER TABLE download_dirname ADD COLUMN dir_key TEXT")
                db.prepareStatement("UPDATE download_dirname SET dir_key=? WHERE gid=?").use { update ->
                    st.executeQuery("SELECT gid,dirname FROM download_dirname").use { rows ->
                        while (rows.next()) {
                            update.setString(1, rows.getString(2)?.let(::key))
                            update.setLong(2, rows.getLong(1))
                            update.executeUpdate()
                        }
                    }
                }
            }
            val addDir = missing("library", "dir_key")
            val addSource = missing("library", "source_key")
            if (addDir || addSource) {
                if (addDir) st.execute("ALTER TABLE library ADD COLUMN dir_key TEXT")
                if (addSource) st.execute("ALTER TABLE library ADD COLUMN source_key TEXT")
                db.prepareStatement("UPDATE library SET dir_key=?,source_key=? WHERE gid=?").use { update ->
                    st.executeQuery("SELECT gid,data FROM library").use { rows ->
                        while (rows.next()) {
                            val names = decodeLibraryRow(rows.getLong(1), rows.getString(2))?.let(::keys).orEmpty()
                            update.setString(1, names.getOrNull(0)?.let(::key))
                            update.setString(2, names.getOrNull(1)?.let(::key))
                            update.setLong(3, rows.getLong(1))
                            update.executeUpdate()
                        }
                    }
                }
            }
            st.execute("CREATE INDEX IF NOT EXISTS dirname_owner ON download_dirname(dir_key)")
            st.execute("CREATE INDEX IF NOT EXISTS library_owner ON library(dir_key)")
            st.execute("CREATE INDEX IF NOT EXISTS library_source ON library(source_key)")
            if (missing("archive_install", "real_root")) {
                st.execute("ALTER TABLE archive_install ADD COLUMN real_root TEXT")
            }
            if (missing("archive_install", "gallery_gid")) {
                st.execute("ALTER TABLE archive_install ADD COLUMN gallery_gid INTEGER")
            }
        }
    }

    private inline fun requireOwner(valid: Boolean, message: () -> String) {
        if (!valid) throw GalleryDirectoryException(message())
    }

    private fun checkAvailable(gid: Long, name: String) {
        requireOwner(SpiderDen.isValidDirectoryName(name)) { "画廊目录名无效：$name" }
        db.prepareStatement(OWNER_LOOKUP).use { query ->
            val folded = key(name)
            for (i in 1..5 step 2) {
                query.setString(i, folded)
                query.setLong(i + 1, gid)
            }
            query.executeQuery().use { rows ->
                requireOwner(!rows.next()) { "目录 $name 与画廊 ${rows.getLong(1)} 冲突" }
            }
        }
    }

    fun resolve(gid: Long, mapping: String?, item: LibraryItem?, fallback: String? = null): String? {
        val candidates = listOfNotNull(mapping, fallback) + item?.let(::keys).orEmpty()
        val name = candidates.firstOrNull() ?: return null
        requireOwner(candidates.all { it.equals(name, ignoreCase = true) }) { "画廊 $gid 的目录记录不一致" }
        checkAvailable(gid, name)
        return name
    }

    /** Ordinary writes can fill a missing alias, but cannot migrate or abandon an owned directory. */
    fun validateChange(
        gid: Long,
        previousMapping: String?,
        previousItem: LibraryItem?,
        mapping: String? = previousMapping,
        item: LibraryItem? = previousItem,
    ): List<String> {
        val oldNames = listOfNotNull(previousMapping) + previousItem?.let(::keys).orEmpty()
        val current = resolve(gid, mapping, item)
        requireOwner(oldNames.all { it.equals(current, ignoreCase = true) }) {
            "画廊 $gid 已登记目录，不能通过普通写入更换或清空目录"
        }
        requireOwner(current == null || item == null || item.sourceType == LibraryItem.SOURCE_DOWNLOAD) {
            "画廊 $gid 的下载目录与本地归档冲突"
        }
        return item?.let(::keys).orEmpty().map(::key)
    }
}
