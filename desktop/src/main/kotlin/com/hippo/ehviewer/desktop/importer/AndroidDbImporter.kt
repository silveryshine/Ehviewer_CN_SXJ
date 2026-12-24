package com.hippo.ehviewer.desktop.importer

import com.hippo.ehviewer.core.importer.AndroidImportResult
import com.hippo.ehviewer.dao.BlackList
import com.hippo.ehviewer.dao.BookmarkInfo
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.DownloadLabel
import com.hippo.ehviewer.dao.Filter
import com.hippo.ehviewer.dao.GalleryTags
import com.hippo.ehviewer.dao.HistoryInfo
import com.hippo.ehviewer.dao.LocalFavoriteInfo
import com.hippo.ehviewer.dao.QuickSearch
import com.hippo.ehviewer.desktop.platform.SqliteRepositories
import com.hippo.ehviewer.spider.SpiderDen
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 把 Android 端“设置-高级-导出数据”生成的 eh.export.db 导入桌面仓储。
 *
 * - 默认冲突策略：桌面已有记录优先（DESKTOP_WINS）；
 * - 导入前用 SQLite VACUUM INTO 备份桌面库；
 * - 整个导入在一个事务里，失败回滚。
 */
class AndroidDbImporter @JvmOverloads constructor(
    private val repositories: SqliteRepositories,
    private val androidDatabase: Path,
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    enum class ConflictPolicy {
        DESKTOP_WINS,
        FILE_WINS,
    }

    fun importFromAndroid(policy: ConflictPolicy = ConflictPolicy.DESKTOP_WINS): AndroidImportResult {
        require(Files.exists(androidDatabase)) { "Android database not found: $androidDatabase" }

        val result = AndroidImportResult()
        result.androidDatabasePath = androidDatabase.toAbsolutePath().toString()

        result.backupPath = backupBeforeImport().toAbsolutePath().toString()

        DriverManager.getConnection("jdbc:sqlite:${androidDatabase.toAbsolutePath()}").use { conn ->
            repositories.inTransaction {
                if (tableExists(conn, "DOWNLOADS")) importDownloads(conn, policy, result)
                if (tableExists(conn, "DOWNLOAD_LABELS")) importLabels(conn, policy, result)
                if (tableExists(conn, "DOWNLOAD_DIRNAME")) importDirnames(conn, policy, result)
                if (tableExists(conn, "HISTORY")) importHistory(conn, policy, result)
                if (tableExists(conn, "FILTER")) importFilters(conn, policy, result)
                if (tableExists(conn, "QUICK_SEARCH")) importQuickSearch(conn, policy, result)
                if (tableExists(conn, "Black_List")) importBlackList(conn, policy, result)
                if (tableExists(conn, "LOCAL_FAVORITES")) importFavorites(conn, policy, result)
                if (tableExists(conn, "BOOKMARKS")) importBookmarks(conn, policy, result)
                if (tableExists(conn, "Gallery_Tags")) importTags(conn, policy, result)
            }
        }
        return result
    }

    private fun backupBeforeImport(): Path {
        val stamp = LocalDateTime.now(clock).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
        var sequence = 0
        while (true) {
            val suffix = if (sequence == 0) "" else "-$sequence"
            val backup = repositories.databaseFile.resolveSibling("ehviewer-backup-$stamp$suffix.db")
            try {
                // VACUUM INTO accepts an empty file. Reserve it exclusively before writing.
                Files.createFile(backup)
            } catch (_: FileAlreadyExistsException) {
                sequence++
                continue
            }
            try {
                repositories.backupTo(backup)
                return backup
            } catch (failure: Throwable) {
                runCatching { Files.deleteIfExists(backup) }.onFailure(failure::addSuppressed)
                throw failure
            }
        }
    }

    private fun tableExists(connection: Connection, table: String): Boolean =
        connection.prepareStatement(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?"
        ).use { ps ->
            ps.setString(1, table)
            ps.executeQuery().use { it.next() }
        }

    private fun <T> query(connection: Connection, sql: String, mapper: (ResultSet) -> T): List<T> {
        val result = ArrayList<T>()
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { rs ->
                while (rs.next()) {
                    result.add(mapper(rs))
                }
            }
        }
        return result
    }

    private fun importDownloads(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existing = repositories.downloads().getAll().map { it.gid }.toHashSet()
        val rows = query(connection, "SELECT * FROM DOWNLOADS") { rs ->
            DownloadInfo(rs.getLong("GID")).apply {
                token = rs.getString("TOKEN")
                title = rs.getString("TITLE")
                titleJpn = rs.getString("TITLE_JPN")
                thumb = rs.getString("THUMB")
                category = rs.getInt("CATEGORY")
                posted = rs.getString("POSTED")
                uploader = rs.getString("UPLOADER")
                rating = rs.getFloat("RATING")
                simpleLanguage = rs.getString("SIMPLE_LANGUAGE")
                state = rs.getInt("STATE")
                legacy = rs.getInt("LEGACY")
                time = rs.getLong("TIME")
                label = rs.getString("LABEL")
                archiveUri = rs.getString("ARCHIVE_URI")
            }
        }
        for (info in rows) {
            if (policy == ConflictPolicy.DESKTOP_WINS && existing.contains(info.gid)) {
                result.skipped++
                continue
            }
            repositories.downloads().upsert(info)
            existing.add(info.gid)
            result.downloads++
        }
    }

    private fun importLabels(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existing = repositories.downloads().getLabels().mapNotNull { it.label }.toHashSet()
        val rows = query(connection, "SELECT * FROM DOWNLOAD_LABELS") { rs ->
            DownloadLabel(rs.getString("LABEL"), rs.getLong("TIME"))
        }
        for (label in rows) {
            val name = label.label ?: continue
            if (policy == ConflictPolicy.DESKTOP_WINS && existing.contains(name)) {
                result.skipped++
                continue
            }
            repositories.downloads().upsertLabel(label)
            existing.add(name)
            result.labels++
        }
    }

    private fun importDirnames(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existingByGid = repositories.downloads().getDirnames()
        val ownerByLowerName = HashMap<String, Long>()
        for ((existingGid, existingName) in existingByGid) {
            if (SpiderDen.isValidDirectoryName(existingName)) {
                ownerByLowerName[existingName.lowercase(java.util.Locale.ROOT)] = existingGid
            }
        }
        val rows = query(connection, "SELECT * FROM DOWNLOAD_DIRNAME") { rs ->
            rs.getLong("GID") to rs.getString("DIRNAME")
        }
        for ((gid, dirname) in rows) {
            if (!SpiderDen.isValidDirectoryName(dirname)) {
                result.skipped++
                continue
            }
            if (policy == ConflictPolicy.DESKTOP_WINS && repositories.downloads().getDirname(gid) != null) {
                result.skipped++
                continue
            }
            val key = dirname.lowercase(java.util.Locale.ROOT)
            val owner = ownerByLowerName[key]
            if (owner != null && owner != gid) {
                result.skipped++
                continue
            }
            existingByGid[gid]?.lowercase(java.util.Locale.ROOT)?.let { oldKey ->
                if (ownerByLowerName[oldKey] == gid) ownerByLowerName.remove(oldKey)
            }
            repositories.downloads().putDirname(gid, dirname)
            ownerByLowerName[key] = gid
            result.dirnames++
        }
    }

    private fun importHistory(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existing = repositories.history().getAll().map { it.gid }.toHashSet()
        val rows = query(connection, "SELECT * FROM HISTORY") { rs ->
            HistoryInfo(rs.getLong("GID")).apply {
                token = rs.getString("TOKEN")
                title = rs.getString("TITLE")
                titleJpn = rs.getString("TITLE_JPN")
                thumb = rs.getString("THUMB")
                category = rs.getInt("CATEGORY")
                posted = rs.getString("POSTED")
                uploader = rs.getString("UPLOADER")
                rating = rs.getFloat("RATING")
                simpleLanguage = rs.getString("SIMPLE_LANGUAGE")
                mode = rs.getInt("MODE")
                time = rs.getLong("TIME")
            }
        }
        for (info in rows) {
            if (policy == ConflictPolicy.DESKTOP_WINS && existing.contains(info.gid)) {
                result.skipped++
                continue
            }
            repositories.history().upsert(info)
            existing.add(info.gid)
            result.history++
        }
    }

    private fun importFilters(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existing = repositories.filters().getAll().associateByTo(mutableMapOf()) { it.mode to it.text }
        val rows = query(connection, "SELECT * FROM FILTER") { rs ->
            Filter(rs.getInt("MODE"), rs.getString("TEXT")).apply {
                enable = rs.getObject("ENABLE")?.let { rs.getInt("ENABLE") != 0 }
            }
        }
        for (filter in rows) {
            val key = filter.mode to filter.text
            val match = existing[key]
            if (policy == ConflictPolicy.DESKTOP_WINS && match != null) {
                result.skipped++
                continue
            }
            filter.id = match?.id
            repositories.filters().upsert(filter)
            existing[key] = filter
            result.filters++
        }
    }

    private fun importQuickSearch(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existing = repositories.quickSearch().getAll()
            .associateBy { quickSearchKey(it) }
            .toMutableMap()
        val rows = query(connection, "SELECT * FROM QUICK_SEARCH") { rs ->
            QuickSearch(null).apply {
                name = rs.getString("NAME")
                mode = rs.getInt("MODE")
                category = rs.getInt("CATEGORY")
                keyword = rs.getString("KEYWORD")
                advanceSearch = rs.getInt("ADVANCE_SEARCH")
                minRating = rs.getInt("MIN_RATING")
                pageFrom = rs.getInt("PAGE_FROM")
                pageTo = rs.getInt("PAGE_TO")
                time = rs.getLong("TIME")
            }
        }
        for (quickSearch in rows) {
            val key = quickSearchKey(quickSearch)
            val existingItem = existing[key]
            if (existingItem != null) {
                if (policy == ConflictPolicy.DESKTOP_WINS) {
                    result.skipped++
                    continue
                }
                quickSearch.id = existingItem.id
            }
            repositories.quickSearch().upsert(quickSearch)
            existing[key] = quickSearch
            result.quickSearch++
        }
    }

    private data class QuickSearchKey(
        val mode: Int,
        val category: Int,
        val keyword: String?,
        val advanceSearch: Int,
        val minRating: Int,
        val pageFrom: Int,
        val pageTo: Int,
    )

    private fun quickSearchKey(search: QuickSearch) = with(search) {
        QuickSearchKey(mode, category, keyword, advanceSearch, minRating, pageFrom, pageTo)
    }

    private fun importBlackList(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existing = repositories.blackList().getAll().associateByTo(mutableMapOf()) { it.badgayname }
        val rows = query(connection, "SELECT * FROM Black_List") { rs ->
            BlackList(rs.getString("BADGAYNAME")).apply {
                reason = rs.getString("REASON")
                angrywith = rs.getString("ANGRYWITH")
                add_time = rs.getString("ADD_TIME")
                mode = rs.getObject("MODE")?.let { rs.getInt("MODE") }
            }
        }
        for (item in rows) {
            val name = item.badgayname ?: continue
            val match = existing[name]
            if (policy == ConflictPolicy.DESKTOP_WINS && match != null) {
                result.skipped++
                continue
            }
            item.id = match?.id
            repositories.blackList().add(item)
            existing[name] = item
            result.blackList++
        }
    }

    private fun importFavorites(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existing = repositories.localFavorites().getAll().map { it.gid }.toHashSet()
        val rows = query(connection, "SELECT * FROM LOCAL_FAVORITES") { rs ->
            LocalFavoriteInfo(rs.getLong("GID")).apply {
                token = rs.getString("TOKEN")
                title = rs.getString("TITLE")
                titleJpn = rs.getString("TITLE_JPN")
                thumb = rs.getString("THUMB")
                category = rs.getInt("CATEGORY")
                posted = rs.getString("POSTED")
                uploader = rs.getString("UPLOADER")
                rating = rs.getFloat("RATING")
                simpleLanguage = rs.getString("SIMPLE_LANGUAGE")
                time = rs.getLong("TIME")
            }
        }
        for (info in rows) {
            if (policy == ConflictPolicy.DESKTOP_WINS && existing.contains(info.gid)) {
                result.skipped++
                continue
            }
            repositories.localFavorites().add(info)
            existing.add(info.gid)
            result.favorites++
        }
    }

    private fun importBookmarks(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val existing = repositories.bookmarks().getAll().map { it.gid to it.page }.toHashSet()
        val rows = query(connection, "SELECT * FROM BOOKMARKS") { rs ->
            BookmarkInfo().apply {
                gid = rs.getLong("GID")
                token = rs.getString("TOKEN")
                title = rs.getString("TITLE")
                titleJpn = rs.getString("TITLE_JPN")
                thumb = rs.getString("THUMB")
                category = rs.getInt("CATEGORY")
                posted = rs.getString("POSTED")
                uploader = rs.getString("UPLOADER")
                rating = rs.getFloat("RATING")
                simpleLanguage = rs.getString("SIMPLE_LANGUAGE")
                page = rs.getInt("PAGE")
                time = rs.getLong("TIME")
            }
        }
        for (info in rows) {
            val key = info.gid to info.page
            if (policy == ConflictPolicy.DESKTOP_WINS && existing.contains(key)) {
                result.skipped++
                continue
            }
            repositories.bookmarks().upsert(info)
            existing.add(key)
            result.bookmarks++
        }
    }

    private fun importTags(connection: Connection, policy: ConflictPolicy, result: AndroidImportResult) {
        val rows = query(connection, "SELECT * FROM Gallery_Tags") { rs ->
            GalleryTags().apply {
                gid = rs.getLong("GID")
                rows = rs.getString("ROWS")
                artist = rs.getString("ARTIST")
                cosplayer = rs.getString("COSPLAYER")
                character = rs.getString("CHARACTER")
                female = rs.getString("FEMALE")
                group = rs.getString("GROUP")
                language = rs.getString("LANGUAGE")
                male = rs.getString("MALE")
                misc = rs.getString("MISC")
                mixed = rs.getString("MIXED")
                other = rs.getString("OTHER")
                parody = rs.getString("PARODY")
                reclass = rs.getString("RECLASS")
                location = rs.getString("LOCATION")
            }
        }
        for (tags in rows) {
            if (policy == ConflictPolicy.DESKTOP_WINS && repositories.tagCache().get(tags.gid) != null) {
                result.skipped++
                continue
            }
            repositories.tagCache().put(tags)
            result.tags++
        }
    }
}
