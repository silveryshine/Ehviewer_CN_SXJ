package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.desktop.DesktopDownloads
import com.hippo.ehviewer.desktop.archive.ArchiveTaskStore
import com.hippo.ehviewer.desktop.isStrictWritableDirectory
import com.hippo.ehviewer.core.http.OkHttpCookieJar
import com.hippo.ehviewer.core.platform.Clock
import com.hippo.ehviewer.core.platform.CookieStore
import com.hippo.ehviewer.core.platform.HttpEngine
import com.hippo.ehviewer.core.platform.ImageDecoder
import com.hippo.ehviewer.core.platform.ImageProbe
import com.hippo.ehviewer.core.platform.KeyValueStore
import com.hippo.ehviewer.core.platform.Notifier
import com.hippo.ehviewer.core.platform.Platform
import com.hippo.ehviewer.core.platform.Scheduler
import com.hippo.ehviewer.core.platform.Storage
import com.hippo.ehviewer.core.platform.Telemetry
import com.hippo.ehviewer.core.repo.Repositories
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Windows 侧平台装配。所有路径在构造时确定，后续设置变化由 UI 更新 Storage 的实现。
 */
class DesktopPlatform(
    val configDirectory: Path,
    downloadDirectory: Path,
) : Platform, Closeable {

    private val settingsStore = PropertiesKeyValueStore(configDirectory.resolve("settings.properties"))
    private val cookieStore = SqliteCookieStore(configDirectory.resolve("cookies.db"))
    val repositories = SqliteRepositories(configDirectory.resolve("ehviewer.db"))
    private val httpEngine = DesktopHttpEngine(OkHttpCookieJar(cookieStore))

    private val initialDownloadDirectory: Path =
        settingsStore.getString(KEY_DOWNLOAD_DIR, null)?.let { Paths.get(it) } ?: downloadDirectory

    @Volatile
    private var storageImpl = NioStorage(initialDownloadDirectory)
    internal val downloads = DesktopDownloads(this)
    private val imageSupport = SkiaImageSupport()
    private val schedulerImpl = ExecutorScheduler()
    private val notifierImpl = LogNotifier()
    private val telemetryImpl = LogTelemetry()

    val executor: Executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "ehviewer-io").apply { isDaemon = true }
    }

    override fun http(): HttpEngine = httpEngine

    override fun cookies(): CookieStore = cookieStore

    override fun settings(): KeyValueStore = settingsStore

    override fun storage(): Storage = storageImpl

    override fun repositories(): Repositories = repositories

    override fun imageProbe(): ImageProbe = imageSupport

    override fun imageDecoder(): ImageDecoder = imageSupport

    override fun notifier(): Notifier = notifierImpl

    override fun scheduler(): Scheduler = schedulerImpl

    override fun clock(): Clock = Clock { System.currentTimeMillis() }

    override fun telemetry(): Telemetry = telemetryImpl

    fun currentDownloadDirectory(): Path = storageImpl.downloadDirectory

    @Synchronized
    fun updateDownloadDirectory(directory: Path) {
        val root = directory.toAbsolutePath().normalize()
        check(isStrictWritableDirectory(root)) { "下载目录无法写入或删除文件：$root" }
        val next = NioStorage(root)
        downloads.switchStorage(next) {
            ArchiveTaskStore(configDirectory).withoutTask {
                check(repositories.pendingInstall() == null) { "请先完成画廊替换或恢复" }
                check(repositories.downloads().getAll().none {
                    it.state == DownloadInfo.STATE_PAUSED || it.state == DownloadInfo.STATE_WAIT ||
                        it.state == DownloadInfo.STATE_DOWNLOAD
                }) { "有暂停、排队或进行中的下载，请先完成或移除任务再切换目录" }
                settingsStore.putString(KEY_DOWNLOAD_DIR, root.toString())
                storageImpl = next
            }
        }
    }

    fun cookieCount(domain: String): Int = cookieStore.getForDomain(domain).size

    fun backupCookiesTo(target: Path) = cookieStore.backupTo(target)

    companion object {
        const val KEY_DOWNLOAD_DIR = "download_location"
    }

    override fun close() {
        downloads.close()
        schedulerImpl.shutdown()
        cookieStore.close()
        repositories.close()
        (executor as? java.util.concurrent.ExecutorService)?.shutdownNow()
    }

    private class ExecutorScheduler : Scheduler {
        private val executor: ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "ehviewer-scheduler").apply { isDaemon = true }
            }

        override fun postDelayed(task: Runnable, delayMillis: Long) {
            executor.schedule(task, delayMillis, TimeUnit.MILLISECONDS)
        }

        override fun shutdown() {
            executor.shutdownNow()
        }
    }

    private class LogNotifier : Notifier {
        private val logger = LoggerFactory.getLogger("EhViewer.Notifier")
        override fun notify(title: String, message: String) {
            logger.info("{}: {}", title, message)
        }
    }

    private class LogTelemetry : Telemetry {
        private val logger = LoggerFactory.getLogger("EhViewer.Telemetry")
        override fun log(message: String) {
            logger.info(message)
        }

        override fun recordException(t: Throwable) {
            logger.error("Unhandled exception", t)
        }
    }
}
