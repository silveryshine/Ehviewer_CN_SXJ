package com.hippo.ehviewer.desktop.ui

import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.exception.EhException
import com.hippo.ehviewer.core.CoreSettings
import com.hippo.ehviewer.core.http.OkHttpCookieJar
import com.hippo.ehviewer.core.platform.CookieStore
import com.hippo.ehviewer.desktop.platform.SqliteCookieStore
import com.hippo.network.StatusCodeException
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient

/** Neither a rejected candidate nor a late Set-Cookie response may touch the active session. */
internal class LoginCookies(values: Map<String, String>) : CookieStore {
    private val cookies = SqliteCookieStore.domains.associateWith { values.toMutableMap() }

    override fun get(domain: String, name: String) = cookies[domain]?.get(name)
    override fun getForDomain(domain: String) = cookies[domain].orEmpty().toMap()
    override fun put(domain: String, name: String, value: String?) {
        val jar = cookies[domain] ?: return
        if (value == null) jar.remove(name) else jar[name] = value
    }
    override fun clear() = cookies.values.forEach { it.clear() }

    fun client(base: OkHttpClient) = base.newBuilder().cookieJar(OkHttpCookieJar(this)).build()
}

internal class DesktopLogin(
    scope: CoroutineScope,
    private val store: SqliteCookieStore,
    private val client: OkHttpClient,
    private val report: (Boolean, String) -> Unit,
) {
    private val request = LatestRequest(scope)

    fun verify(values: Map<String, String>, check: (OkHttpClient) -> Int = {
        EhEngine.getFavorites(null, it, EhUrl.getFavoritesUrl(), false).galleryInfoList.size
    }) {
        if (!SqliteCookieStore.complete(values)) {
            request.cancel()
            report(CoreSettings.isLogin(), "Cookie 缺少 ipb_member_id 或 ipb_pass_hash")
            return
        }
        report(CoreSettings.isLogin(), "正在验证 Cookie…")
        val candidate = store.loginCandidate(values)
        request.start({
            val count = check(LoginCookies(candidate).client(client))
            candidate to "登录成功，当前收藏 ${count} 条"
        }) { result ->
            finish(result, candidate)
        }
    }

    fun signIn(username: String, password: String, onSuccess: () -> Unit) {
        report(CoreSettings.isLogin(), "正在登录…")
        request.start({
            val pending = LoginCookies(emptyMap())
            val user = EhEngine.signIn(null, pending.client(client), username, password)
            val values = pending.getForDomain("forums.e-hentai.org")
            check(SqliteCookieStore.complete(values)) { "未取得完整登录 Cookie" }
            values to "登录成功：$user"
        }) { result ->
            if (finish(result, null)) onSuccess()
        }
    }

    private fun finish(result: Result<Pair<Map<String, String>, String>>, candidate: Map<String, String>?): Boolean {
        return try {
            result.fold(
                onSuccess = { (values, message) ->
                    store.saveLogin(values)
                    update(message)
                    true
                },
                onFailure = { error ->
                    val rejected = error is EhException && error.message == "Need sign in" ||
                        error is StatusCodeException && error.responseCode == 401
                    if (candidate != null && rejected) {
                        store.rejectLogin(candidate)
                        update("Cookie 验证未通过，站点要求登录")
                    } else {
                        update(if (candidate == null) "登录失败：${error.message}" else "暂时无法验证 Cookie，原登录状态未变，请重试")
                    }
                    false
                },
            )
        } catch (error: java.sql.SQLException) {
            report(CoreSettings.isLogin(), "保存登录状态失败：${error.message}")
            false
        }
    }

    fun clear() {
        request.cancel()
        try {
            store.clear()
            update("Cookie 已清除")
        } catch (error: java.sql.SQLException) {
            report(CoreSettings.isLogin(), "清除 Cookie 失败：${error.message}")
        }
    }

    private fun update(message: String) {
        val loggedIn = store.verifiedLogin()
        CoreSettings.setLogin(loggedIn)
        report(loggedIn, message)
    }
}
