package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.spider.DownloadEngine
import com.hippo.ehviewer.desktop.archive.pageReplacement
import com.hippo.ehviewer.spider.OkHttpPageFetcher

/**
 * 进程级下载引擎：窗口隐藏/重建时任务继续运行，只有显式退出才关闭。
 */
object DesktopDownloads {

    @Volatile
    private var engine: DownloadEngine? = null

    @Synchronized
    fun get(): DownloadEngine {
        engine?.let { return it }
        val platform = DesktopBootstrap.get()
        val created = DownloadEngine(
            platform.storage(),
            platform.repositories,
            OkHttpPageFetcher(platform.http().client()),
            3,
            ReadPageCache::getForDownload,
            pageReplacement(platform.currentDownloadDirectory(), platform.repositories),
        )
        created.resumePending()
        engine = created
        return created
    }

    @Synchronized
    fun close() {
        engine?.close()
        engine = null
    }
}
