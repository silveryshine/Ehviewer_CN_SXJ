package com.hippo.ehviewer.desktop.importer

import com.hippo.ehviewer.core.repo.Repositories
import com.hippo.ehviewer.dao.BookmarkInfo
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.LibraryItem
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement

/**
 * 导出 Android 可导入的 eh.export.db。
 *
 * 表结构、表名和 user_version 与 Android DaoMaster.SCHEMA_VERSION=8 对齐；
 * 本地库条目写入 DOWNLOADS（STATE_FINISH），归档条目写 ARCHIVE_URI。
 */
class AndroidDbExporter(
    private val repositories: Repositories,
    private val target: Path,
) {

    data class ExportResult(val rows: Int, val mergedBookmarks: Int)

    fun export(): Int = exportWithSummary().rows

    fun exportWithSummary(): ExportResult {
        val destination = target.toAbsolutePath()
        Files.createDirectories(destination.parent)
        if (repositories is SqliteRepositories && Files.exists(destination)) {
            require(!Files.isSameFile(destination, repositories.databaseFile)) { "不能覆盖正在使用的桌面数据库" }
        }
        val temp = Files.createTempFile(destination.parent, ".eh-export-", ".db")
        try {
            val result = writeDatabase(temp)
            // Never truncate the previous export, even when atomic replacement is unsupported.
            Files.move(temp, destination, ATOMIC_MOVE, REPLACE_EXISTING)
            return result
        } catch (failure: Throwable) {
            runCatching { Files.deleteIfExists(temp) }.onFailure { failure.addSuppressed(it) }
            throw failure
        }
    }

    private fun writeDatabase(file: Path): ExportResult {
        DriverManager.getConnection("jdbc:sqlite:$file").use { conn ->
            conn.autoCommit = false
            createTables(conn)
            var rows = 0
            rows += exportDownloads(conn)
            rows += exportLabels(conn)
            rows += exportDirnames(conn)
            rows += exportHistory(conn)
            rows += exportQuickSearch(conn)
            rows += exportFavorites(conn)
            val bookmarks = repositories.bookmarks().getAll()
            // Android has one row per gallery. Break timestamp ties by larger page number.
            val newest = bookmarks.sortedWith(
                compareByDescending<BookmarkInfo> { it.time }.thenByDescending { it.page }
            ).distinctBy { it.gid }
            rows += exportBookmarks(conn, newest)
            rows += exportFilters(conn)
            rows += exportBlackList(conn)
            rows += exportTags(conn)
            conn.createStatement().use { it.execute("PRAGMA user_version = 8") }
            conn.commit()
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA quick_check").use { rs ->
                    check(rs.next() && rs.getString(1) == "ok") { "导出数据库完整性检查失败" }
                }
            }
            return ExportResult(rows, bookmarks.size - newest.size)
        }
    }

    private fun createTables(conn: Connection) {
        conn.createStatement().use { st ->
            st.executeUpdate(
                """CREATE TABLE "DOWNLOADS" ("GID" INTEGER PRIMARY KEY NOT NULL, "TOKEN" TEXT, "TITLE" TEXT,
                   "TITLE_JPN" TEXT, "THUMB" TEXT, "CATEGORY" INTEGER NOT NULL, "POSTED" TEXT, "UPLOADER" TEXT,
                   "RATING" REAL NOT NULL, "SIMPLE_LANGUAGE" TEXT, "STATE" INTEGER NOT NULL, "LEGACY" INTEGER NOT NULL,
                   "TIME" INTEGER NOT NULL, "LABEL" TEXT, "ARCHIVE_URI" TEXT)"""
            )
            st.executeUpdate(
                """CREATE TABLE "DOWNLOAD_LABELS" ("_id" INTEGER PRIMARY KEY, "LABEL" TEXT, "TIME" INTEGER NOT NULL)"""
            )
            st.executeUpdate(
                """CREATE TABLE "DOWNLOAD_DIRNAME" ("GID" INTEGER PRIMARY KEY NOT NULL, "DIRNAME" TEXT)"""
            )
            st.executeUpdate(
                """CREATE TABLE "HISTORY" ("GID" INTEGER PRIMARY KEY NOT NULL, "TOKEN" TEXT, "TITLE" TEXT,
                   "TITLE_JPN" TEXT, "THUMB" TEXT, "CATEGORY" INTEGER NOT NULL, "POSTED" TEXT, "UPLOADER" TEXT,
                   "RATING" REAL NOT NULL, "SIMPLE_LANGUAGE" TEXT, "MODE" INTEGER NOT NULL, "TIME" INTEGER NOT NULL)"""
            )
            st.executeUpdate(
                """CREATE TABLE "QUICK_SEARCH" ("_id" INTEGER PRIMARY KEY, "NAME" TEXT, "MODE" INTEGER NOT NULL,
                   "CATEGORY" INTEGER NOT NULL, "KEYWORD" TEXT, "ADVANCE_SEARCH" INTEGER NOT NULL,
                   "MIN_RATING" INTEGER NOT NULL, "PAGE_FROM" INTEGER NOT NULL, "PAGE_TO" INTEGER NOT NULL,
                   "TIME" INTEGER NOT NULL)"""
            )
            st.executeUpdate(
                """CREATE TABLE "LOCAL_FAVORITES" ("GID" INTEGER PRIMARY KEY NOT NULL, "TOKEN" TEXT, "TITLE" TEXT,
                   "TITLE_JPN" TEXT, "THUMB" TEXT, "CATEGORY" INTEGER NOT NULL, "POSTED" TEXT, "UPLOADER" TEXT,
                   "RATING" REAL NOT NULL, "SIMPLE_LANGUAGE" TEXT, "TIME" INTEGER NOT NULL)"""
            )
            st.executeUpdate(
                """CREATE TABLE "BOOKMARKS" ("GID" INTEGER PRIMARY KEY NOT NULL, "TOKEN" TEXT, "TITLE" TEXT,
                   "TITLE_JPN" TEXT, "THUMB" TEXT, "CATEGORY" INTEGER NOT NULL, "POSTED" TEXT, "UPLOADER" TEXT,
                   "RATING" REAL NOT NULL, "SIMPLE_LANGUAGE" TEXT, "PAGE" INTEGER NOT NULL, "TIME" INTEGER NOT NULL)"""
            )
            st.executeUpdate(
                """CREATE TABLE "FILTER" ("_id" INTEGER PRIMARY KEY, "MODE" INTEGER NOT NULL, "TEXT" TEXT,
                   "ENABLE" INTEGER)"""
            )
            st.executeUpdate(
                """CREATE TABLE "Black_List" ("_id" INTEGER PRIMARY KEY AUTOINCREMENT, "BADGAYNAME" TEXT,
                   "REASON" TEXT, "ANGRYWITH" TEXT, "ADD_TIME" TEXT, "MODE" INTEGER)"""
            )
            st.executeUpdate(
                """CREATE TABLE "Gallery_Tags" ("GID" INTEGER PRIMARY KEY NOT NULL, "ROWS" TEXT, "ARTIST" TEXT,
                   "COSPLAYER" TEXT, "CHARACTER" TEXT, "FEMALE" TEXT, "GROUP" TEXT, "LANGUAGE" TEXT, "MALE" TEXT,
                   "MISC" TEXT, "MIXED" TEXT, "OTHER" TEXT, "PARODY" TEXT, "RECLASS" TEXT, "CREATE_TIME" INTEGER,
                   "UPDATE_TIME" INTEGER, "LOCATION" TEXT)"""
            )
        }
    }

    private data class Row(
        val gid: Long,
        val token: String?,
        val title: String?,
        val titleJpn: String?,
        val thumb: String?,
        val category: Int,
        val posted: String?,
        val uploader: String?,
        val rating: Float,
        val simpleLanguage: String?,
        val time: Long,
        val label: String?,
        val archiveUri: String?,
        val dirname: String?,
    )

    private fun rows(): List<Row> {
        val result = LinkedHashMap<Long, Row>()
        for (info in repositories.downloads().getAll()) {
            if (info.state != DownloadInfo.STATE_FINISH) continue
            result[info.gid] = Row(
                info.gid, info.token, info.title, info.titleJpn, info.thumb, info.category, info.posted,
                info.uploader, info.rating, info.simpleLanguage, info.time, info.label, info.archiveUri,
                repositories.downloads().getDirname(info.gid),
            )
        }
        for (item in repositories.library().getAll()) {
            result[item.gid] = Row(
                item.gid, item.token, item.title, item.titleJpn, item.thumb, item.category, item.posted,
                item.uploader, item.rating, item.simpleLanguage, item.addedTime, item.label, item.archiveUri,
                item.downloadDirname,
            )
        }
        return result.values.toList()
    }

    private fun exportDownloads(conn: Connection): Int {
        val sql = """INSERT INTO DOWNLOADS(GID, TOKEN, TITLE, TITLE_JPN, THUMB, CATEGORY, POSTED, UPLOADER,
                     RATING, SIMPLE_LANGUAGE, STATE, LEGACY, TIME, LABEL, ARCHIVE_URI)
                     VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"""
        conn.prepareStatement(sql).use { ps ->
            var count = 0
            for (row in rows()) {
                ps.setLong(1, row.gid)
                ps.setNullableString(2, row.token)
                ps.setNullableString(3, row.title)
                ps.setNullableString(4, row.titleJpn)
                ps.setNullableString(5, row.thumb)
                ps.setInt(6, row.category)
                ps.setNullableString(7, row.posted)
                ps.setNullableString(8, row.uploader)
                ps.setFloat(9, row.rating)
                ps.setNullableString(10, row.simpleLanguage)
                ps.setInt(11, DownloadInfo.STATE_FINISH)
                ps.setInt(12, 0)
                ps.setLong(13, row.time)
                ps.setNullableString(14, row.label)
                ps.setNullableString(15, row.archiveUri)
                ps.executeUpdate()
                count++
            }
            return count
        }
    }

    private fun exportLabels(conn: Connection): Int {
        val labels = LinkedHashMap<String, Long>()
        for (label in repositories.downloads().getLabels()) {
            label.label?.let { labels[it] = label.time }
        }
        for (row in rows()) {
            row.label?.let { labels.putIfAbsent(it, row.time) }
        }
        conn.prepareStatement("INSERT INTO DOWNLOAD_LABELS(LABEL, TIME) VALUES(?,?)").use { ps ->
            for ((label, time) in labels) {
                ps.setString(1, label)
                ps.setLong(2, time)
                ps.executeUpdate()
            }
            return labels.size
        }
    }

    private fun exportDirnames(conn: Connection): Int {
        val dirnames = LinkedHashMap<Long, String>()
        dirnames.putAll(repositories.downloads().getDirnames())
        for (row in rows()) {
            row.dirname?.let { dirnames.putIfAbsent(row.gid, it) }
        }
        conn.prepareStatement("INSERT INTO DOWNLOAD_DIRNAME(GID, DIRNAME) VALUES(?,?)").use { ps ->
            for ((gid, dirname) in dirnames) {
                ps.setLong(1, gid)
                ps.setString(2, dirname)
                ps.executeUpdate()
            }
            return dirnames.size
        }
    }

    private fun exportHistory(conn: Connection): Int {
        val sql = """INSERT INTO HISTORY(GID,TOKEN,TITLE,TITLE_JPN,THUMB,CATEGORY,POSTED,UPLOADER,RATING,
                     SIMPLE_LANGUAGE,MODE,TIME) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)"""
        conn.prepareStatement(sql).use { ps ->
            var count = 0
            for (info in repositories.history().getAll()) {
                ps.setLong(1, info.gid)
                ps.setNullableString(2, info.token)
                ps.setNullableString(3, info.title)
                ps.setNullableString(4, info.titleJpn)
                ps.setNullableString(5, info.thumb)
                ps.setInt(6, info.category)
                ps.setNullableString(7, info.posted)
                ps.setNullableString(8, info.uploader)
                ps.setFloat(9, info.rating)
                ps.setNullableString(10, info.simpleLanguage)
                ps.setInt(11, info.mode)
                ps.setLong(12, info.time)
                ps.executeUpdate()
                count++
            }
            return count
        }
    }

    private fun exportQuickSearch(conn: Connection): Int {
        val sql = """INSERT INTO QUICK_SEARCH(NAME,MODE,CATEGORY,KEYWORD,ADVANCE_SEARCH,MIN_RATING,
                     PAGE_FROM,PAGE_TO,TIME) VALUES(?,?,?,?,?,?,?,?,?)"""
        conn.prepareStatement(sql).use { ps ->
            var count = 0
            for (q in repositories.quickSearch().getAll()) {
                ps.setNullableString(1, q.name)
                ps.setInt(2, q.mode)
                ps.setInt(3, q.category)
                ps.setNullableString(4, q.keyword)
                ps.setInt(5, q.advanceSearch)
                ps.setInt(6, q.minRating)
                ps.setInt(7, q.pageFrom)
                ps.setInt(8, q.pageTo)
                ps.setLong(9, q.time)
                ps.executeUpdate()
                count++
            }
            return count
        }
    }

    private fun exportFavorites(conn: Connection): Int {
        val sql = """INSERT INTO LOCAL_FAVORITES(GID,TOKEN,TITLE,TITLE_JPN,THUMB,CATEGORY,POSTED,UPLOADER,
                     RATING,SIMPLE_LANGUAGE,TIME) VALUES(?,?,?,?,?,?,?,?,?,?,?)"""
        conn.prepareStatement(sql).use { ps ->
            var count = 0
            for (info in repositories.localFavorites().getAll()) {
                ps.setLong(1, info.gid)
                ps.setNullableString(2, info.token)
                ps.setNullableString(3, info.title)
                ps.setNullableString(4, info.titleJpn)
                ps.setNullableString(5, info.thumb)
                ps.setInt(6, info.category)
                ps.setNullableString(7, info.posted)
                ps.setNullableString(8, info.uploader)
                ps.setFloat(9, info.rating)
                ps.setNullableString(10, info.simpleLanguage)
                ps.setLong(11, info.time)
                ps.executeUpdate()
                count++
            }
            return count
        }
    }

    private fun exportBookmarks(conn: Connection, bookmarks: List<BookmarkInfo>): Int {
        val sql = """INSERT INTO BOOKMARKS(GID,TOKEN,TITLE,TITLE_JPN,THUMB,CATEGORY,POSTED,UPLOADER,RATING,
                     SIMPLE_LANGUAGE,PAGE,TIME) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)"""
        conn.prepareStatement(sql).use { ps ->
            var count = 0
            for (info in bookmarks) {
                ps.setLong(1, info.gid)
                ps.setNullableString(2, info.token)
                ps.setNullableString(3, info.title)
                ps.setNullableString(4, info.titleJpn)
                ps.setNullableString(5, info.thumb)
                ps.setInt(6, info.category)
                ps.setNullableString(7, info.posted)
                ps.setNullableString(8, info.uploader)
                ps.setFloat(9, info.rating)
                ps.setNullableString(10, info.simpleLanguage)
                ps.setInt(11, info.page)
                ps.setLong(12, info.time)
                ps.executeUpdate()
                count++
            }
            return count
        }
    }

    private fun exportFilters(conn: Connection): Int {
        conn.prepareStatement("""INSERT INTO FILTER(MODE,"TEXT",ENABLE) VALUES(?,?,?)""").use { ps ->
            var count = 0
            for (filter in repositories.filters().getAll()) {
                ps.setInt(1, filter.mode)
                ps.setNullableString(2, filter.text)
                if (filter.enable == null) ps.setNull(3, java.sql.Types.INTEGER) else ps.setInt(3, if (filter.enable) 1 else 0)
                ps.executeUpdate()
                count++
            }
            return count
        }
    }

    private fun exportBlackList(conn: Connection): Int {
        conn.prepareStatement("INSERT INTO Black_List(BADGAYNAME,REASON,ANGRYWITH,ADD_TIME,MODE) VALUES(?,?,?,?,?)").use { ps ->
            var count = 0
            for (item in repositories.blackList().getAll()) {
                ps.setNullableString(1, item.badgayname)
                ps.setNullableString(2, item.reason)
                ps.setNullableString(3, item.angrywith)
                ps.setNullableString(4, item.add_time)
                if (item.mode == null) ps.setNull(5, java.sql.Types.INTEGER) else ps.setInt(5, item.mode)
                ps.executeUpdate()
                count++
            }
            return count
        }
    }

    private fun exportTags(conn: Connection): Int {
        val sql = """INSERT INTO Gallery_Tags(GID,"ROWS",ARTIST,COSPLAYER,CHARACTER,FEMALE,"GROUP",LANGUAGE,MALE,
                     MISC,MIXED,OTHER,PARODY,RECLASS,CREATE_TIME,UPDATE_TIME,LOCATION)
                     VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"""
        conn.prepareStatement(sql).use { ps ->
            var count = 0
            for (tags in repositories.tagCache().getAll()) {
                ps.setLong(1, tags.gid)
                ps.setNullableString(2, tags.rows)
                ps.setNullableString(3, tags.artist)
                ps.setNullableString(4, tags.cosplayer)
                ps.setNullableString(5, tags.character)
                ps.setNullableString(6, tags.female)
                ps.setNullableString(7, tags.group)
                ps.setNullableString(8, tags.language)
                ps.setNullableString(9, tags.male)
                ps.setNullableString(10, tags.misc)
                ps.setNullableString(11, tags.mixed)
                ps.setNullableString(12, tags.other)
                ps.setNullableString(13, tags.parody)
                ps.setNullableString(14, tags.reclass)
                ps.setNull(15, java.sql.Types.INTEGER)
                ps.setNull(16, java.sql.Types.INTEGER)
                ps.setNullableString(17, tags.location)
                ps.executeUpdate()
                count++
            }
            return count
        }
    }

    private fun PreparedStatement.setNullableString(index: Int, value: String?) {
        if (value == null) setNull(index, java.sql.Types.VARCHAR) else setString(index, value)
    }
}
