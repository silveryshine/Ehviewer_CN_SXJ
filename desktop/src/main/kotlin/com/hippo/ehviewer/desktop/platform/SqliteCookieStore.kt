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

    internal companion object {
        val domains = listOf("e-hentai.org", "exhentai.org", "forums.e-hentai.org")
        val loginNames = listOf("ipb_member_id", "ipb_pass_hash", "igneous")
        fun complete(values: Map<String, String>) =
            !values["ipb_member_id"].isNullOrBlank() && !values["ipb_pass_hash"].isNullOrBlank()
    }

    private val connection: Connection

    init {
        file.parent?.let { Files.createDirectories(it) }
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite:$file").initializeResource(::createSchema)
    }

    private fun createSchema(connection: Connection) {
        connection.createStatement().use { statement ->
            statement.executeUpdate(
                "CREATE TABLE IF NOT EXISTS cookies (" +
                    "domain TEXT NOT NULL, " +
                    "name TEXT NOT NULL, " +
                    "value TEXT, " +
                    "PRIMARY KEY (domain, name))"
            )
            val hasVerified = statement.executeQuery("PRAGMA table_info(cookies)").use { columns ->
                generateSequence { if (columns.next()) columns.getString("name") else null }.any { it == "verified" }
            }
            if (!hasVerified) statement.executeUpdate("ALTER TABLE cookies ADD COLUMN verified INTEGER NOT NULL DEFAULT 0")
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
                "ON CONFLICT(domain, name) DO UPDATE SET value = excluded.value, verified = 0 " +
                "WHERE cookies.value IS NOT excluded.value"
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

    @Synchronized
    internal fun verifiedLogin(): Boolean = connection.createStatement().use { statement ->
        statement.executeQuery(
            "SELECT COUNT(*) FROM cookies WHERE domain = 'e-hentai.org' AND verified = 1 " +
                "AND name IN ('ipb_member_id', 'ipb_pass_hash') AND length(value) > 0"
        ).use { it.next() && it.getInt(1) == 2 }
    }

    /** Only reuse a site cookie belonging to the same member as the candidate. */
    @Synchronized
    internal fun loginCandidate(values: Map<String, String>): Map<String, String> {
        val member = values["ipb_member_id"] ?: return values
        if ("igneous" in values || get("e-hentai.org", "ipb_member_id") != member) return values
        val igneous = listOf("exhentai.org", "e-hentai.org").firstNotNullOfOrNull { domain ->
            if (get(domain, "ipb_member_id") == member) get(domain, "igneous")?.takeIf { it.isNotBlank() }
            else null
        }
        return if (igneous == null) values else values + ("igneous" to igneous)
    }

    @Synchronized
    internal fun saveLogin(values: Map<String, String>) {
        require(complete(values))
        val candidate = loginCandidate(values)
        connection.autoCommit = false
        try {
            for (domain in domains) {
                for (name in loginNames) put(domain, name, candidate[name])
            }
            connection.createStatement().use {
                it.executeUpdate("UPDATE cookies SET verified = 1 WHERE domain = 'e-hentai.org' AND name IN ('ipb_member_id', 'ipb_pass_hash')")
            }
            connection.commit()
        } catch (failure: Throwable) {
            runCatching { connection.rollback() }.onFailure(failure::addSuppressed)
            throw failure
        } finally {
            connection.autoCommit = true
        }
    }

    @Synchronized
    internal fun rejectLogin(values: Map<String, String>) {
        // An invalid replacement must not sign out a different, still valid account.
        if (loginCandidate(savedLogin()) == values) {
            connection.createStatement().use {
                it.executeUpdate("UPDATE cookies SET verified = 0 WHERE verified = 1")
            }
        }
    }

    @Synchronized
    internal fun savedLogin() = getForDomain(domains.first()).filterKeys { it in loginNames }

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
