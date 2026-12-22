package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.client.exception.EhException
import com.hippo.ehviewer.core.CoreSettings
import com.hippo.ehviewer.desktop.platform.SqliteCookieStore
import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.sql.DriverManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DesktopLoginTest {
    private val original = mapOf("ipb_member_id" to "1", "ipb_pass_hash" to "fake", "igneous" to "old")
    private val candidate = mapOf("ipb_member_id" to "2", "ipb_pass_hash" to "other")
    private val url = HttpUrl.parse("https://e-hentai.org/")!!
    private var active = false
    private var status = ""

    private fun scenario(block: suspend CoroutineScope.(DesktopLogin, SqliteCookieStore) -> Unit) {
        val file = Files.createTempFile("login-test", ".db")
        val previous = CoreSettings.isLogin()
        try {
            CoreSettings.setLogin(false)
            SqliteCookieStore(file).use { store ->
                runBlocking {
                    val login = DesktopLogin(this, store, OkHttpClient()) { loggedIn, message ->
                        active = loggedIn
                        status = message
                    }
                    block(login, store)
                }
                assertEquals(active, CoreSettings.isLogin())
            }
            SqliteCookieStore(file).use { assertEquals(active, it.verifiedLogin()) }
        } finally {
            CoreSettings.setLogin(previous)
            Files.deleteIfExists(file)
        }
    }

    private suspend fun CoroutineScope.submit(action: () -> Unit) {
        withContext(Dispatchers.Swing) { action() }
        coroutineContext.job.children.toList().joinAll()
    }

    @Test
    fun rejectedAndUnconfirmedCredentialsNeverBecomeLogin() = scenario { login, store ->
        submit { login.verify(original) { throw EhException("Need sign in") } }
        assertFalse(active)
        assertTrue(status.contains("未通过"))
        submit { login.verify(candidate) { throw SocketTimeoutException() } }
        assertFalse(active)
        assertTrue(status.contains("重试"))
        assertTrue(store.savedLogin().isEmpty())
    }

    @Test
    fun timeoutAndRejectedReplacementKeepVerifiedAccountUntilExplicitRejection() = scenario { login, store ->
        submit { login.verify(original) { 0 } }
        assertTrue(active)
        submit { login.verify(original) { throw SocketTimeoutException() } }
        assertTrue(active)
        submit { login.verify(candidate) { throw EhException("Need sign in") } }
        assertTrue(active)
        assertEquals(original, store.savedLogin())
        submit { login.verify(original) { throw EhException("Need sign in") } }
        assertFalse(active)
    }

    @Test
    fun sameAccountKeepsIgneousDuringVerificationAndExplicitValueWins() = scenario { login, store ->
        store.saveLogin(original)
        val renewed = original.minus("igneous") + ("ipb_pass_hash" to "renewed")
        val expected = renewed + ("igneous" to "old")
        submit {
            login.verify(renewed) { client ->
                val site = HttpUrl.parse("https://exhentai.org/")!!
                assertEquals(expected, client.cookieJar().loadForRequest(site).associate { it.name() to it.value() })
                1
            }
        }
        SqliteCookieStore.domains.forEach { assertEquals(expected, store.getForDomain(it)) }
        val replacement = renewed + ("igneous" to "fresh")
        submit { login.verify(replacement) { 2 } }
        assertEquals(replacement, store.savedLogin())
        submit { login.verify(renewed) { throw EhException("Need sign in") } }
        assertFalse(active)
    }

    @Test
    fun directSaveKeepsSiteCookieOnlyForSameAccount() = scenario { _, store ->
        store.saveLogin(original.minus("igneous"))
        store.put("exhentai.org", "igneous", "site")
        store.saveLogin(original.minus("igneous"))
        assertEquals("site", store.savedLogin()["igneous"])
        store.saveLogin(candidate)
        SqliteCookieStore.domains.forEach { assertEquals(candidate, store.getForDomain(it)) }
        store.clear()
    }

    @Test
    fun verifiedReplacementUsesOnlyCandidateAndSurvivesRestart() = scenario { login, store ->
        submit { login.verify(original) { 1 } }
        submit {
            login.verify(candidate) { client ->
                assertEquals(candidate, client.cookieJar().loadForRequest(url).associate { it.name() to it.value() })
                assertEquals(original, store.savedLogin())
                2
            }
        }
        assertTrue(active)
        SqliteCookieStore.domains.forEach { assertEquals(candidate, store.getForDomain(it)) }
    }

    @Test
    fun logoutDiscardsLateSuccessAndSetCookie() = scenario { login, store ->
        submit { login.verify(original) { 1 } }
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        withContext(Dispatchers.Swing) {
            login.verify(candidate) { client ->
                entered.complete(Unit)
                check(release.await(5, TimeUnit.SECONDS))
                client.cookieJar().saveFromResponse(url, listOf(
                    Cookie.Builder().domain(url.host()).name("ipb_member_id").value("late").build()
                ))
                5
            }
        }
        try {
            withTimeout(5000) { entered.await() }
            withContext(Dispatchers.Swing) { login.clear() }
        } finally {
            release.countDown()
        }
        coroutineContext.job.children.toList().joinAll()
        assertFalse(active)
        assertEquals("Cookie 已清除", status)
        assertTrue(store.savedLogin().isEmpty())
    }

    @Test
    fun failedCookieWriteRollsBackEveryDomainAndLoginMarker() {
        val file = Files.createTempFile("failed-login", ".db")
        try {
            SqliteCookieStore(file).use { store ->
                store.saveLogin(original)
                DriverManager.getConnection("jdbc:sqlite:$file").use { db ->
                    db.createStatement().use {
                        it.executeUpdate(
                            "CREATE TRIGGER reject BEFORE INSERT ON cookies WHEN NEW.domain = 'forums.e-hentai.org' " +
                                "BEGIN SELECT RAISE(ABORT, 'disk failure'); END"
                        )
                    }
                }
                assertThrows(java.sql.SQLException::class.java) { store.saveLogin(candidate) }
            }
            SqliteCookieStore(file).use { store ->
                assertTrue(store.verifiedLogin())
                SqliteCookieStore.domains.forEach { assertEquals(original, store.getForDomain(it)) }
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun upgradePreservesLegacyValuesWithoutTrustingThem() {
        val file = Files.createTempFile("legacy-cookies", ".db")
        try {
            DriverManager.getConnection("jdbc:sqlite:$file").use { db ->
                db.createStatement().use {
                    it.executeUpdate("CREATE TABLE cookies(domain TEXT, name TEXT, value TEXT, PRIMARY KEY(domain,name))")
                    it.executeUpdate("INSERT INTO cookies VALUES('e-hentai.org','ipb_member_id','2'),('e-hentai.org','ipb_pass_hash','other')")
                }
            }
            SqliteCookieStore(file).use {
                assertFalse(it.verifiedLogin())
                assertEquals(candidate, it.savedLogin())
                it.saveLogin(candidate)
                it.put(url.host(), "ipb_pass_hash", "other")
                assertTrue(it.verifiedLogin())
                it.put(url.host(), "ipb_pass_hash", "changed")
                assertFalse(it.verifiedLogin())
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }
}
