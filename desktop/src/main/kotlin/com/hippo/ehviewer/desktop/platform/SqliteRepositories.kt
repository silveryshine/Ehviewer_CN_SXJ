package com.hippo.ehviewer.desktop.platform

import com.alibaba.fastjson.JSON
import com.hippo.ehviewer.desktop.archive.ArchiveJournal
import com.hippo.ehviewer.desktop.archive.InstallPhase
import com.hippo.ehviewer.core.repo.BlackListRepository
import com.hippo.ehviewer.core.repo.BookmarkRepository
import com.hippo.ehviewer.core.repo.DownloadRepository
import com.hippo.ehviewer.core.repo.FavoriteRepository
import com.hippo.ehviewer.core.repo.FilterRepository
import com.hippo.ehviewer.core.repo.HistoryRepository
import com.hippo.ehviewer.core.repo.LibraryRepository
import com.hippo.ehviewer.core.repo.QuickSearchRepository
import com.hippo.ehviewer.core.repo.Repositories
import com.hippo.ehviewer.core.repo.TagCacheRepository
import com.hippo.ehviewer.dao.BlackList
import com.hippo.ehviewer.dao.BookmarkInfo
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.DownloadLabel
import com.hippo.ehviewer.dao.Filter
import com.hippo.ehviewer.dao.GalleryTags
import com.hippo.ehviewer.dao.HistoryInfo
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.dao.LocalFavoriteInfo
import com.hippo.ehviewer.dao.QuickSearch
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Statement

/**
 * 桌面端仓储实现：单文件 SQLite。
 * 实体以 JSON 存在 data 列，gid/name/time 作为索引列；Android 导出库的导入会单独做字段映射。
 */
class SqliteRepositories(file: Path) : Repositories, Closeable {

    val databaseFile: Path = file
    private val connection: Connection
    private val owners: GalleryOwners
    private val lock = Any()

    init {
        file.parent?.let { Files.createDirectories(it) }
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite:$file")
        owners = GalleryOwners(connection)
        connection.initializeResource {
            inTransaction {
                createSchema()
                owners.migrate()
            }
        }
    }

    private fun createSchema() {
        connection.createStatement().use { statement ->
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS downloads (gid INTEGER PRIMARY KEY, time INTEGER, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS download_labels (id INTEGER PRIMARY KEY AUTOINCREMENT, label TEXT UNIQUE, time INTEGER, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS download_dirname (gid INTEGER PRIMARY KEY, dirname TEXT)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS history (gid INTEGER PRIMARY KEY, time INTEGER, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS black_list (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_black_list_name ON black_list(name)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS filters (id INTEGER PRIMARY KEY AUTOINCREMENT, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS quick_search (id INTEGER PRIMARY KEY AUTOINCREMENT, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS local_favorites (gid INTEGER PRIMARY KEY, time INTEGER, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS bookmarks (gid INTEGER, page INTEGER, time INTEGER, data TEXT NOT NULL, PRIMARY KEY (gid, page))")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS gallery_tags (gid INTEGER PRIMARY KEY, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS library (gid INTEGER PRIMARY KEY, time INTEGER, data TEXT NOT NULL)")
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS archive_install (slot INTEGER PRIMARY KEY CHECK(slot=1), work TEXT NOT NULL, task INTEGER NOT NULL, phase TEXT NOT NULL)")
        }
    }

    override fun downloads(): DownloadRepository = DownloadRepo()
    override fun history(): HistoryRepository = HistoryRepo()
    override fun blackList(): BlackListRepository = BlackListRepo()
    override fun localFavorites(): FavoriteRepository = FavoriteRepo()
    override fun filters(): FilterRepository = FilterRepo()
    override fun quickSearch(): QuickSearchRepository = QuickSearchRepo()
    override fun bookmarks(): BookmarkRepository = BookmarkRepo()
    override fun tagCache(): TagCacheRepository = TagCacheRepo()
    override fun library(): LibraryRepository = LibraryRepo()

    override fun close() {
        synchronized(lock) { connection.close() }
    }

    /** 在线备份（SQLite VACUUM INTO），导入前调用。 */
    fun backupTo(target: Path) {
        target.parent?.let { Files.createDirectories(it) }
        val escaped = target.toAbsolutePath().toString().replace("'", "''")
        synchronized(lock) {
            check(pendingInstall() == null) { "归档替换尚未结束，暂时无法备份数据库" }
            connection.createStatement().use { it.execute("VACUUM INTO '$escaped'") }
        }
    }

    // The desktop supports one archive at a time. Never overwrite an unresolved install.
    internal fun beginInstall(journal: ArchiveJournal) {
        execute("INSERT INTO archive_install(slot,work,task,phase,real_root,gallery_gid) VALUES(1, ?, ?, ?, ?, ?)",
            journal.work.toString(), journal.taskId, journal.phase.name,
            (journal.realRoot ?: journal.target.parent.toRealPath()).toString(), journal.gid)
    }

    internal fun pendingInstall(): ArchiveJournal? = synchronized(lock) {
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT work, task, phase, real_root, gallery_gid FROM archive_install WHERE slot=1").use { rows ->
                if (!rows.next()) null else ArchiveJournal(
                    Path.of(rows.getString(1)), rows.getLong(2), InstallPhase.valueOf(rows.getString(3)),
                    rows.getString(4)?.let { Path.of(it) }, rows.getLong(5).takeUnless { rows.wasNull() },
                )
            }
        }
    }

    internal fun advanceInstall(work: Path, phase: InstallPhase) = synchronized(lock) {
        connection.prepareStatement("UPDATE archive_install SET phase=? WHERE work=?").use { ps ->
            ps.setString(1, phase.name)
            ps.setString(2, work.toString())
            check(ps.executeUpdate() == 1) { "归档事务记录已丢失：$work" }
        }
    }

    internal fun finishInstall(work: Path) = execute("DELETE FROM archive_install WHERE work=?", work.toString())

    /** 单连接事务。拒绝嵌套，避免内层提交外层尚未完成的写入。 */
    fun <T> inTransaction(block: () -> T): T = synchronized(lock) {
        check(connection.autoCommit) { "不支持嵌套数据库事务" }
        connection.autoCommit = false
        val result = try {
            block().also { connection.commit() }
        } catch (t: Throwable) {
            try {
                connection.rollback()
                connection.autoCommit = true
            } catch (cleanup: Throwable) {
                // Restoring auto-commit after a failed rollback can commit partial writes.
                t.addSuppressed(cleanup)
                runCatching { connection.close() }.onFailure { t.addSuppressed(it) }
            }
            throw t
        }
        connection.autoCommit = true
        result
    }

    private fun <T> queryAll(
        sql: String,
        type: Class<T>,
        setId: ((T, Long) -> Unit)? = null,
    ): List<T> = synchronized(lock) {
        val result = ArrayList<T>()
        connection.prepareStatement(sql).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val item = JSON.parseObject(rs.getString(1), type)
                    // The JSON may predate assignment of the SQLite row ID.
                    setId?.invoke(item, rs.getLong("id"))
                    result.add(item)
                }
            }
        }
        return result
    }

    private fun <T> queryOne(sql: String, param: Any, type: Class<T>): T? = synchronized(lock) {
        connection.prepareStatement(sql).use { ps ->
            ps.setObject(1, param)
            ps.executeQuery().use { rs ->
                if (rs.next()) JSON.parseObject(rs.getString(1), type) else null
            }
        }
    }

    private fun execute(sql: String, vararg params: Any?) {
        synchronized(lock) {
            connection.prepareStatement(sql).use { ps ->
                params.forEachIndexed { index, value -> ps.setObject(index + 1, value) }
                ps.executeUpdate()
            }
        }
    }

    private fun insertReturningId(sql: String, vararg params: Any?): Long = synchronized(lock) {
        connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS).use { ps ->
            params.forEachIndexed { index, value -> ps.setObject(index + 1, value) }
            ps.executeUpdate()
            ps.generatedKeys.use { keys -> if (keys.next()) keys.getLong(1) else -1L }
        }
    }

    private inner class DownloadRepo : DownloadRepository {
        override fun getAll(): List<DownloadInfo> =
            queryAll("SELECT data FROM downloads ORDER BY time DESC, gid DESC", DownloadInfo::class.java)

        override fun get(gid: Long): DownloadInfo? =
            queryOne("SELECT data FROM downloads WHERE gid = ?", gid, DownloadInfo::class.java)

        override fun upsert(info: DownloadInfo) {
            execute(
                "INSERT INTO downloads(gid, time, data) VALUES(?, ?, ?) " +
                    "ON CONFLICT(gid) DO UPDATE SET time = excluded.time, data = excluded.data",
                info.gid, info.time, JSON.toJSONString(info)
            )
        }

        override fun delete(gid: Long) = execute("DELETE FROM downloads WHERE gid = ?", gid)

        override fun deleteWithLibrary(gid: Long) = inTransaction {
            delete(gid)
            library().delete(gid)
        }

        override fun getLabels(): List<DownloadLabel> =
            queryAll("SELECT data FROM download_labels ORDER BY time ASC, id ASC", DownloadLabel::class.java)

        override fun upsertLabel(label: DownloadLabel) {
            execute(
                "INSERT INTO download_labels(label, time, data) VALUES(?, ?, ?) " +
                    "ON CONFLICT(label) DO UPDATE SET time = excluded.time, data = excluded.data",
                label.label, label.time, JSON.toJSONString(label)
            )
        }

        override fun deleteLabel(label: String) = execute("DELETE FROM download_labels WHERE label = ?", label)

        override fun replaceLabel(oldLabel: String, newLabel: String?) = inTransaction {
            if (newLabel != null) {
                check(getLabels().none { it.label == newLabel }) { "标签已存在：$newLabel" }
                upsertLabel(DownloadLabel(newLabel, System.currentTimeMillis()))
            }
            execute(
                "UPDATE downloads SET data = json_set(data, '$.label', ?) WHERE json_extract(data, '$.label') = ?",
                newLabel, oldLabel
            )
            replaceLibraryLabel(oldLabel, newLabel)
            deleteLabel(oldLabel)
        }

        override fun getDirname(gid: Long): String? = synchronized(lock) {
            connection.prepareStatement("SELECT coalesce(dirname, '') FROM download_dirname WHERE gid = ?").use { ps ->
                ps.setLong(1, gid)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
            }
        }

        override fun getDirnames(): Map<Long, String> = synchronized(lock) {
            val result = HashMap<Long, String>()
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT gid, coalesce(dirname, '') FROM download_dirname").use { rs ->
                    while (rs.next()) {
                        result[rs.getLong(1)] = rs.getString(2)
                    }
                }
            }
            result
        }

        override fun resolveDirname(gid: Long, fallback: String?): String? = synchronized(lock) {
            owners.resolve(gid, getDirname(gid), library().get(gid), fallback)
        }

        override fun putDirname(gid: Long, dirname: String) = withWriteTransaction {
            owners.validateChange(gid, getDirname(gid), library().get(gid), mapping = dirname)
            execute(
                "INSERT INTO download_dirname(gid, dirname, dir_key) VALUES(?, ?, ?) " +
                    "ON CONFLICT(gid) DO UPDATE SET dirname = excluded.dirname, dir_key = excluded.dir_key",
                gid, dirname, owners.key(dirname)
            )
        }
    }

    private inner class HistoryRepo : HistoryRepository {
        override fun getAll(): List<HistoryInfo> =
            queryAll("SELECT data FROM history ORDER BY time DESC", HistoryInfo::class.java)

        override fun upsert(info: HistoryInfo) {
            execute(
                "INSERT INTO history(gid, time, data) VALUES(?, ?, ?) " +
                    "ON CONFLICT(gid) DO UPDATE SET time = excluded.time, data = excluded.data",
                info.gid, info.time, JSON.toJSONString(info)
            )
        }

        override fun delete(gid: Long) = execute("DELETE FROM history WHERE gid = ?", gid)

        override fun clear() = execute("DELETE FROM history")
    }

    private inner class BlackListRepo : BlackListRepository {
        override fun getAll(): List<BlackList> =
            queryAll("SELECT data, id FROM black_list ORDER BY id ASC", BlackList::class.java) { item, id -> item.id = id }

        override fun contains(uploader: String): Boolean = synchronized(lock) {
            connection.prepareStatement("SELECT 1 FROM black_list WHERE name = ? LIMIT 1").use { ps ->
                ps.setString(1, uploader)
                ps.executeQuery().use { rs -> rs.next() }
            }
        }

        override fun add(item: BlackList) {
            if (item.id == null) {
                item.id = insertReturningId(
                    "INSERT INTO black_list(name, data) VALUES(?, ?)",
                    item.badgayname, JSON.toJSONString(item)
                )
            } else {
                execute("UPDATE black_list SET name = ?, data = ? WHERE id = ?",
                    item.badgayname, JSON.toJSONString(item), item.id)
            }
        }

        override fun remove(id: Long) = execute("DELETE FROM black_list WHERE id = ?", id)
    }

    private inner class FavoriteRepo : FavoriteRepository {
        override fun getAll(): List<LocalFavoriteInfo> =
            queryAll("SELECT data FROM local_favorites ORDER BY time DESC", LocalFavoriteInfo::class.java)

        override fun contains(gid: Long): Boolean = synchronized(lock) {
            connection.prepareStatement("SELECT 1 FROM local_favorites WHERE gid = ? LIMIT 1").use { ps ->
                ps.setLong(1, gid)
                ps.executeQuery().use { rs -> rs.next() }
            }
        }

        override fun add(info: LocalFavoriteInfo) {
            execute(
                "INSERT INTO local_favorites(gid, time, data) VALUES(?, ?, ?) " +
                    "ON CONFLICT(gid) DO UPDATE SET time = excluded.time, data = excluded.data",
                info.gid, info.time, JSON.toJSONString(info)
            )
        }

        override fun remove(gid: Long) = execute("DELETE FROM local_favorites WHERE gid = ?", gid)

        override fun clear() = execute("DELETE FROM local_favorites")
    }

    private inner class FilterRepo : FilterRepository {
        override fun getAll(): List<Filter> =
            queryAll("SELECT data, id FROM filters ORDER BY id ASC", Filter::class.java) { item, id -> item.id = id }

        override fun upsert(filter: Filter) {
            if (filter.id == null) {
                filter.id = insertReturningId("INSERT INTO filters(data) VALUES(?)", JSON.toJSONString(filter))
            } else {
                execute("UPDATE filters SET data = ? WHERE id = ?", JSON.toJSONString(filter), filter.id)
            }
        }

        override fun delete(id: Long) = execute("DELETE FROM filters WHERE id = ?", id)
    }

    private inner class QuickSearchRepo : QuickSearchRepository {
        override fun getAll(): List<QuickSearch> =
            queryAll("SELECT data, id FROM quick_search ORDER BY id ASC", QuickSearch::class.java) { item, id -> item.id = id }

        override fun upsert(quickSearch: QuickSearch) {
            if (quickSearch.id == null) {
                quickSearch.id = insertReturningId(
                    "INSERT INTO quick_search(data) VALUES(?)", JSON.toJSONString(quickSearch)
                )
            } else {
                execute("UPDATE quick_search SET data = ? WHERE id = ?",
                    JSON.toJSONString(quickSearch), quickSearch.id)
            }
        }

        override fun delete(id: Long) = execute("DELETE FROM quick_search WHERE id = ?", id)
    }

    private inner class BookmarkRepo : BookmarkRepository {        override fun getAll(): List<BookmarkInfo> =
            queryAll("SELECT data FROM bookmarks ORDER BY time DESC", BookmarkInfo::class.java)

        override fun upsert(info: BookmarkInfo) {
            execute(
                "INSERT INTO bookmarks(gid, page, time, data) VALUES(?, ?, ?, ?) " +
                    "ON CONFLICT(gid, page) DO UPDATE SET time = excluded.time, data = excluded.data",
                info.gid, info.page, info.time, JSON.toJSONString(info)
            )
        }

        override fun delete(gid: Long, page: Int) =
            execute("DELETE FROM bookmarks WHERE gid = ? AND page = ?", gid, page)
    }

    private inner class TagCacheRepo : TagCacheRepository {
        override fun getAll(): List<GalleryTags> =
            queryAll("SELECT data FROM gallery_tags", GalleryTags::class.java)

        override fun get(gid: Long): GalleryTags? =
            queryOne("SELECT data FROM gallery_tags WHERE gid = ?", gid, GalleryTags::class.java)

        override fun put(tags: GalleryTags) {
            execute(
                "INSERT INTO gallery_tags(gid, data) VALUES(?, ?) " +
                    "ON CONFLICT(gid) DO UPDATE SET data = excluded.data",
                tags.gid, JSON.toJSONString(tags)
            )
        }

        override fun delete(gid: Long) = execute("DELETE FROM gallery_tags WHERE gid = ?", gid)
    }

    // Import and removeFromLibrary use the same transaction lock, including the initial read.
    internal fun syncFinishedDownloadsToLibrary(progress: (Long) -> Int) = inTransaction {
        val dirnames = downloads().getDirnames()
        for (info in downloads().getAll()) {
            if (info.state != DownloadInfo.STATE_FINISH) {
                continue
            }
            val existing: LibraryItem?
            val resolved = try {
                existing = library().get(info.gid)
                owners.resolve(info.gid, dirnames[info.gid], existing)
            } catch (e: GalleryDirectoryException) {
                org.slf4j.LoggerFactory.getLogger(javaClass).warn("跳过画廊 {} 同步，{}", info.gid, e.message)
                continue
            }
            if (existing != null) {
                var changed = false
                if (existing.sourceType == LibraryItem.SOURCE_DOWNLOAD && existing.sourcePath == null && resolved != null) {
                    existing.sourcePath = resolved
                    existing.downloadDirname = existing.sourcePath
                    changed = true
                }
                if (existing.imageMode != info.imageMode) {
                    existing.imageMode = info.imageMode
                    changed = true
                }
                if (info.ignoreDamagedPages && !existing.ignoreDamagedPages) {
                    existing.ignoreDamagedPages = true
                    changed = true
                }
                val knownPages = if (info.pages > 0) info.pages else info.downloaded
                if (knownPages > 0 && existing.pages <= 0) {
                    existing.pages = knownPages
                    existing.total = maxOf(existing.total, knownPages)
                    changed = true
                }
                if (changed) {
                    library().upsert(existing)
                }
                continue
            }
            val item = LibraryItem(info.gid).apply {
                token = info.token
                title = info.title
                titleJpn = info.titleJpn
                thumb = info.thumb
                category = info.category
                posted = info.posted
                uploader = info.uploader
                rating = info.rating
                simpleLanguage = info.simpleLanguage
                val knownPages = if (info.pages > 0) info.pages else info.downloaded
                pages = knownPages
                total = knownPages
                sourceType = LibraryItem.SOURCE_DOWNLOAD
                sourcePath = resolved
                downloadDirname = sourcePath
                label = info.label
                addedTime = info.time
                lastPage = progress(info.gid)
                imageMode = info.imageMode
                ignoreDamagedPages = info.ignoreDamagedPages
            }
            library().upsert(item)
        }
    }

    /** Check the original row and apply the conditional write in the same transaction.
     * The core API supplies only a gid. The reader also knows the expected source.
     */
    internal fun saveLibraryProgress(gid: Long, page: Int, time: Long, archive: Boolean?): LibraryItem? =
        withWriteTransaction {
            val repo = library()
            val current = repo.get(gid) ?: return@withWriteTransaction null
            val isArchive = current.sourceType == LibraryItem.SOURCE_ZIP ||
                current.sourceType == LibraryItem.SOURCE_SEVEN_ZIP
            if (archive != null && archive != isArchive) {
                throw GalleryDirectoryException("画廊 $gid 的本地库来源不符")
            }
            execute(
                "UPDATE library SET data = json_set(data, '$.lastPage', ?, '$.lastReadTime', ?) " +
                    "WHERE gid = ? AND COALESCE(json_extract(data, '$.lastReadTime'), 0) <= ?",
                page, time, gid, time
            )
            repo.get(gid)
        }

    internal fun updateLibraryLabel(gid: Long, label: String?) =
        execute("UPDATE library SET data = json_set(data, '$.label', ?) WHERE gid = ?", label, gid)

    internal fun replaceLibraryLabel(old: String, label: String?) =
        execute("UPDATE library SET data = json_set(data, '$.label', ?) WHERE CASE WHEN json_valid(data) THEN json_extract(data, '$.label') END = ?", label, old)

    // Import and archive commits already hold the transaction and the same reentrant lock.
    private fun <T> withWriteTransaction(write: () -> T): T = synchronized(lock) {
        if (connection.autoCommit) inTransaction(write) else write()
    }

    internal data class LibrarySnapshot(val items: List<LibraryItem>, val damaged: List<Long>)

    internal fun librarySnapshot(): LibrarySnapshot = synchronized(lock) {
        val items = ArrayList<LibraryItem>()
        val damaged = ArrayList<Long>()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT gid, data FROM library").use { rows ->
                while (rows.next()) {
                    val gid = rows.getLong(1)
                    val item = decodeLibraryRow(gid, rows.getString(2))
                    if (item == null) damaged.add(gid) else items.add(item)
                }
            }
        }
        items.sortByDescending { it.lastReadTime }
        LibrarySnapshot(items, damaged)
    }

    private inner class LibraryRepo : LibraryRepository {
        override fun getAll(): List<LibraryItem> = librarySnapshot().items

        override fun get(gid: Long): LibraryItem? = synchronized(lock) {
            connection.prepareStatement("SELECT data FROM library WHERE gid = ?").use { query ->
                query.setLong(1, gid)
                query.executeQuery().use { rows ->
                    if (!rows.next()) return@synchronized null
                    decodeLibraryRow(gid, rows.getString(1))
                        ?: throw GalleryDirectoryException("本地库记录损坏，无法确认画廊 $gid 的目录")
                }
            }
        }

        override fun upsert(item: LibraryItem) = withWriteTransaction {
            val keys = owners.validateChange(
                item.gid, downloads().getDirname(item.gid), get(item.gid), item = item,
            )
            execute(
                "INSERT INTO library(gid, time, data, dir_key, source_key) VALUES(?, ?, ?, ?, ?) " +
                    "ON CONFLICT(gid) DO UPDATE SET time = excluded.time, data = excluded.data, " +
                    "dir_key = excluded.dir_key, source_key = excluded.source_key",
                item.gid, item.addedTime, JSON.toJSONString(item), keys.getOrNull(0), keys.getOrNull(1)
            )
        }

        override fun delete(gid: Long) = execute("DELETE FROM library WHERE gid = ?", gid)

        override fun clear() = execute("DELETE FROM library")

        override fun updateProgress(gid: Long, page: Int, time: Long) {
            saveLibraryProgress(gid, page, time, archive = null)
        }
    }
}
