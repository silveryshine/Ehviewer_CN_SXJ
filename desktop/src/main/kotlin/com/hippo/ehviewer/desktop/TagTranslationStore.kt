package com.hippo.ehviewer.desktop

import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * 标签翻译数据缓存/更新：数据源与 Android arrays.xml 的 tag_translation_metadata 保持一致。
 */
object TagTranslationStore {

    private const val DATA_NAME = "tag-translations-zh-rCN"
    private const val SHA1_URL =
        "https://raw.githubusercontent.com/Mapaler/EhViewer/tag-translations/tag-translations/tag-translations-zh-rCN.sha1"
    private const val DATA_URL =
        "https://raw.githubusercontent.com/Mapaler/EhViewer/tag-translations/tag-translations/tag-translations-zh-rCN"

    private val dir: Path
        get() = DesktopBootstrap.get().configDirectory.resolve("tag-translations")

    private val dataFile: Path
        get() = dir.resolve(DATA_NAME)

    fun loadCached(): com.hippo.ehviewer.client.EhTagDatabase? {
        return try {
            if (!Files.isRegularFile(dataFile)) return null
            com.hippo.ehviewer.client.EhTagDatabase(Files.readAllBytes(dataFile))
        } catch (e: Exception) {
            null
        }
    }

    fun loadOrUpdate(force: Boolean, client: OkHttpClient): com.hippo.ehviewer.client.EhTagDatabase? {
        val cached = loadCached()
        if (!force && cached != null) {
            return cached
        }
        try {
            val expectedSha1 = fetch(client, SHA1_URL)
            Files.createDirectories(dir)
            if (Files.isRegularFile(dataFile)) {
                val data = Files.readAllBytes(dataFile)
                if (sha1(data).contentEquals(expectedSha1)) {
                    return com.hippo.ehviewer.client.EhTagDatabase(data)
                }
            }
            val data = fetch(client, DATA_URL)
            if (!sha1(data).contentEquals(expectedSha1)) {
                throw IllegalStateException("标签翻译数据 SHA1 校验失败")
            }
            val temp = dataFile.resolveSibling("$DATA_NAME.tmp")
            Files.write(temp, data)
            Files.move(temp, dataFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return com.hippo.ehviewer.client.EhTagDatabase(data)
        } catch (e: Exception) {
            return cached ?: throw e
        }
    }

    private fun fetch(client: OkHttpClient, url: String): ByteArray {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("标签翻译下载失败：HTTP ${response.code()}")
            }
            val body = response.body() ?: throw IllegalStateException("标签翻译响应为空")
            return body.bytes()
        }
    }

    private fun sha1(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-1").digest(data)
}
