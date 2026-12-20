package com.hippo.ehviewer.desktop

import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.core.AppContext
import com.hippo.ehviewer.core.CoreSettings
import com.hippo.ehviewer.core.repo.CoreRepositories
import com.hippo.ehviewer.desktop.platform.DesktopPlatform
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * 桌面进程启动装配：确定目录、初始化平台存储、注入 core。
 */
object DesktopBootstrap {

    @Volatile
    private var platform: DesktopPlatform? = null

    @JvmStatic
    @Synchronized
    fun init(): DesktopPlatform = init(emptyArray())

    @JvmStatic
    @Synchronized
    fun init(args: Array<String>): DesktopPlatform {
        platform?.let { return it }

        // Windows 下让 JVM 走 WinINET 系统代理；IPv4 优先避免部分站点 IPv6 黑洞。
        System.setProperty("java.net.useSystemProxies", "true")
        System.setProperty("java.net.preferIPv4Stack", "true")

        val appData = System.getenv("APPDATA")
        val userHome = Paths.get(System.getProperty("user.home"))
        val standardConfig: Path = if (appData.isNullOrBlank()) {
            userHome.resolve(".ehviewer")
        } else {
            Paths.get(appData, "EhViewer")
        }
        val standardDownload: Path = userHome.resolve("EhViewer").resolve("download")
        val configuredRoot = configuredDesktopDataDirectory(args)
        val preferredConfig: Path = configuredRoot ?: standardConfig
        val preferredDownload: Path = configuredRoot?.resolve("download") ?: standardDownload
        val portableRoot = portableDesktopDataRoot()
        val tempRoot = Paths.get(System.getProperty("java.io.tmpdir"), "EhViewer")
        val directories = selectDesktopDataDirectories(
            preferredConfig = preferredConfig,
            preferredDownload = preferredDownload,
            portableRoot = portableRoot,
            tempRoot = tempRoot,
            isWritable = ::isWritableDirectory,
        )
        val configRoot: Path = directories.configRoot
        val downloadRoot: Path = directories.downloadRoot

        val logDir = configRoot.resolve("logs")
        Files.createDirectories(logDir)
        val logFile = logDir.resolve("ehviewer.log")
        System.setProperty("org.slf4j.simpleLogger.logFile", logFile.toString())
        System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "info")
        System.setProperty("org.slf4j.simpleLogger.showDateTime", "true")
        System.setProperty("org.slf4j.simpleLogger.dateTimeFormat", "yyyy-MM-dd HH:mm:ss")
        // sqlite-jdbc unpacks its native DLL into this directory. The system
        // temp directory can be read-only in restricted Windows environments.
        val sqliteTempDir = configRoot.resolve("tmp")
        Files.createDirectories(sqliteTempDir)
        System.setProperty("org.sqlite.tmpdir", sqliteTempDir.toString())
        if (configuredRoot != null) {
            if (configRoot == configuredRoot) {
                LoggerFactory.getLogger("EhViewer.Bootstrap").info(
                    "Using configured data directory config={} download={}",
                    configRoot,
                    downloadRoot,
                )
            } else {
                LoggerFactory.getLogger("EhViewer.Bootstrap").warn(
                    "Configured data directory {} is not usable; using config={} download={}",
                    configuredRoot,
                    configRoot,
                    downloadRoot,
                )
            }
        } else if (configRoot != preferredConfig || downloadRoot != preferredDownload) {
            LoggerFactory.getLogger("EhViewer.Bootstrap").warn(
                "Standard data directories are not writable; using config={} download={}",
                configRoot,
                downloadRoot,
            )
        }

        val created = DesktopPlatform(configRoot, downloadRoot)
        CoreSettings.init(created.settings())
        CoreRepositories.init(created.repositories())
        CoreSettings.setLogin(created.cookies().getForDomain("e-hentai.org").isNotEmpty())
        EhEngine.initialize()
        AppContext.init(created, created.executor)
        platform = created
        return created
    }

    @JvmStatic
    fun get(): DesktopPlatform = init()
}
