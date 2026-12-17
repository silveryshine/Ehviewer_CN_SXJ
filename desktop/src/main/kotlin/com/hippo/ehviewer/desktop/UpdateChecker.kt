package com.hippo.ehviewer.desktop

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class UpdateInfo(
    val version: String,
    val url: String,
    val notes: String,
)

/**
 * 通过 GitHub Releases API 检查最新发布版本；不做自动下载/安装。
 */
object UpdateChecker {
    const val CURRENT_VERSION = "0.2.0"
    const val RELEASE_API =
        "https://api.github.com/repos/silveryshine/Ehviewer_CN_SXJ/releases/latest"

    fun check(client: OkHttpClient): UpdateInfo? {
        val request = Request.Builder()
            .url(RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "EhViewer-Desktop/$CURRENT_VERSION")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("GitHub Releases HTTP ${response.code()}")
            }
            val json = JSONObject(response.body()?.string().orEmpty())
            val rawVersion = json.optString("tag_name").ifBlank { json.optString("name") }
            val version = rawVersion.trim().removePrefix("v").removePrefix("V")
            if (version.isEmpty()) return null
            if (compareVersions(version, CURRENT_VERSION) <= 0) return null
            return UpdateInfo(
                version = version,
                url = json.optString("html_url"),
                notes = json.optString("body"),
            )
        }
    }

    fun compareVersions(a: String, b: String): Int {
        val left = a.split('.', '-', '_').mapNotNull { it.toIntOrNull() }
        val right = b.split('.', '-', '_').mapNotNull { it.toIntOrNull() }
        val count = maxOf(left.size, right.size)
        for (i in 0 until count) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }
}
