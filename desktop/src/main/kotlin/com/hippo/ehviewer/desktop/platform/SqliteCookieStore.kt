package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.core.platform.CookieStore
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/**
 * 本地 Cookie 存储：SQLite，表结构 (domain, name) 唯一。
 * 只存 E-Hentai 登录所需的 name/value，不保存过期时间。
 */
class SqliteCookieStore(file: Path) : CookieStore, Closeable {

    private val connection: Connection

    init {
        file.parent?.let { Files.createDirectories(it) }
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite:$file")
        connection.createStatement().use { statement ->
            statement.executeUpdate(
                "CREATE TABLE IF NOT EXISTS cookies (" +
                    "domain TEXT NOT NULL, " +
                    "name TEXT NOT NULL, " +
                    "value TEXT, " +
                    "PRIMARY KEY (domain, name))"
            )
        }
    }

    @Synchronized
    override fun get(domain: String, name: String): String? {
        connection.prepareStatement("SELECT value FROM cookies WHERE domain = ? AND name = ?").use { ps ->
            ps.setString(1, domain)
            ps.setString(2, name)
            ps.executeQuery().use { rs ->
                return if (rs.next()) rs.getString(1) else null
            }
        }
    }

    @Synchronized
    override fun put(domain: String, name: String, value: String?) {
        if (value == null) {
            connection.prepareStatement("DELETE FROM cookies WHERE domain = ? AND name = ?").use { ps ->
                ps.setString(1, domain)
                ps.setString(2, name)
                ps.executeUpdate()
            }
            return
        }
        connection.prepareStatement(
            "INSERT INTO cookies(domain, name, value) VALUES(?, ?, ?) " +
                "ON CONFLICT(domain, name) DO UPDATE SET value = excluded.value"
        ).use { ps ->
            ps.setString(1, domain)
            ps.setString(2, name)
            ps.setString(3, value)
            ps.executeUpdate()
        }
    }

    @Synchronized
    override fun getForDomain(domain: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        connection.prepareStatement("SELECT name, value FROM cookies WHERE domain = ?").use { ps ->
            ps.setString(1, domain)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val value = rs.getString(2)
                    if (value != null) {
                        result[rs.getString(1)] = value
                    }
                }
            }
        }
        return result
    }

    @Synchronized
    override fun clear() {
        connection.createStatement().use { it.executeUpdate("DELETE FROM cookies") }
    }

    /** Online copy for moving the application data directory. */
    @Synchronized
    fun backupTo(target: Path) {
        target.parent?.let { Files.createDirectories(it) }
        if (Files.exists(target)) Files.delete(target)
        val escaped = target.toAbsolutePath().toString().replace("'", "''")
        connection.createStatement().use { it.execute("VACUUM INTO '$escaped'") }
    }

    @Synchronized
    override fun close() {
        connection.close()
    }
}
