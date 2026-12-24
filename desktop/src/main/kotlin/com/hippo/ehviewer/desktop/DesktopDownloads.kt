package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.desktop.archive.pageReplacement
import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import com.hippo.ehviewer.desktop.platform.NioStorage
import com.hippo.ehviewer.desktop.platform.initializeResource
import com.hippo.ehviewer.spider.DownloadEngine
import com.hippo.ehviewer.spider.OkHttpPageFetcher
import com.hippo.ehviewer.spider.PageCacheReader
import com.hippo.ehviewer.spider.PageFetcher

/** One engine per running platform, shared across window recreations. */
internal class DesktopDownloads(
    private val platform: DesktopPlatform,
    private val resume: (DownloadEngine) -> Unit = DownloadEngine::resumePending,
) {
    private var engine: DownloadEngine? = null

    @Synchronized
    fun get(fetcher: PageFetcher? = null, cache: PageCacheReader? = PageCacheReader(ReadPageCache::getForDownload)): DownloadEngine {
        engine?.let { return it }
        val created = DownloadEngine(
            platform.storage(),
            platform.repositories,
            fetcher ?: OkHttpPageFetcher(platform.http().client()),
            3,
            cache,
            pageReplacement(platform.currentDownloadDirectory(), platform.repositories),
        ).initializeResource(resume)
        engine = created
        return created
    }

    @Synchronized
    fun switchStorage(next: NioStorage, save: () -> Unit) {
        val current = engine ?: return save()
        current.switchStorage(next, pageReplacement(next.downloadDirectory, platform.repositories), save)
    }

    @Synchronized
    fun close() {
        engine?.close()
        engine = null
    }
}
