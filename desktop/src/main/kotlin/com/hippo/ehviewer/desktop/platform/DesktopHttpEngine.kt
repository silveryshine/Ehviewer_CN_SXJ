package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.core.platform.HttpEngine
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import java.net.ProxySelector
import java.util.concurrent.TimeUnit

class DesktopHttpEngine(private val cookieJar: CookieJar) : HttpEngine {

    private val base: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .proxySelector(ProxySelector.getDefault())
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                    .build()
            )
        }
        .build()

    private val image: OkHttpClient = base.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun client(): OkHttpClient = base

    override fun imageClient(): OkHttpClient = image

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/118.0.0.0 Safari/537.36"
    }
}
