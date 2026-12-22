package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhFilter
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.core.CoreSettings
import com.hippo.ehviewer.dao.BlackList
import com.hippo.ehviewer.dao.Filter
import com.hippo.ehviewer.desktop.DesktopBootstrap
import com.hippo.ehviewer.desktop.UpdateChecker
import com.hippo.ehviewer.desktop.UpdateInfo
import com.hippo.ehviewer.desktop.ReadPageCache
import com.hippo.ehviewer.desktop.switchDesktopDataDirectory
import com.hippo.ehviewer.desktop.readTargetDownloadDirectory
import com.hippo.ehviewer.desktop.importer.AndroidDbExporter
import com.hippo.ehviewer.desktop.importer.AndroidDbImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.nio.file.Path
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

private data class DataDirPrompt(
    val target: Path,
    val currentDownload: Path,
    val targetDownload: Path?,
)

@Composable
fun SettingsPane(viewModel: MainViewModel) {
    val platform = remember { DesktopBootstrap.get() }
    val scope = rememberCoroutineScope()

    var message by remember { mutableStateOf<String?>(null) }
    var fileWins by remember { mutableStateOf(false) }
    var downloadDir by remember { mutableStateOf(platform.currentDownloadDirectory()) }
    var directoryMessage by remember { mutableStateOf<String?>(null) }
    var loggedIn by remember { mutableStateOf(CoreSettings.isLogin()) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var cookieInput by remember { mutableStateOf("") }
    var tagTranslationEnabled by remember { mutableStateOf(CoreSettings.getShowTagTranslations()) }
    var filters by remember { mutableStateOf<List<Filter>>(emptyList()) }
    var blacklist by remember { mutableStateOf<List<BlackList>>(emptyList()) }
    var filterMode by remember { mutableStateOf(0) }
    var filterText by remember { mutableStateOf("") }
    var blackName by remember { mutableStateOf("") }
    var filterRevision by remember { mutableStateOf(0) }
    var thumbCacheSize by remember { mutableStateOf(ThumbnailLoader.cacheSizeBytes()) }
    var readCacheSize by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        readCacheSize = withContext(Dispatchers.IO) { ReadPageCache.sizeBytes() }
    }
    var dataDirMessage by remember { mutableStateOf<String?>(null) }
    var dataDirPrompt by remember { mutableStateOf<DataDirPrompt?>(null) }
    var downloadOriginImage by remember { mutableStateOf(CoreSettings.getDownloadOriginImage()) }
    var speedLimitKbps by remember {
        mutableStateOf((CoreSettings.getDownloadSpeedLimit() / 1024L).toInt())
    }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }

    LaunchedEffect(Unit) {
        org.slf4j.LoggerFactory.getLogger("EhViewer.UI").info("settings opened")
    }

    LaunchedEffect(filterRevision) {
        val loaded = withContext(Dispatchers.IO) {
            val repos = platform.repositories
            repos.filters().getAll() to repos.blackList().getAll()
        }
        filters = loaded.first
        blacklist = loaded.second
    }

    fun applyDataDirectorySwitch(target: Path, downloadDirectory: Path) {
        scope.launch {
            dataDirMessage = "正在设置应用数据目录…"
            val result = withContext(Dispatchers.IO) {
                runCatching { switchDesktopDataDirectory(platform, target, downloadDirectory) }
            }
            result.onSuccess {
                LoggerFactory.getLogger("EhViewer.UI").info(
                    "data directory switch saved: target={} download={} current={}",
                    target,
                    downloadDirectory,
                    platform.configDirectory,
                )
            }.onFailure {
                LoggerFactory.getLogger("EhViewer.UI").error(
                    "data directory switch failed: target={} download={}",
                    target,
                    downloadDirectory,
                    it,
                )
            }
            dataDirMessage = result.fold(
                onSuccess = { "$it\n新数据目录：$target\n下载目录：$downloadDirectory" },
                onFailure = { "设置应用数据目录失败：${it.message ?: it.javaClass.simpleName}" },
            )
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text("设置", style = MaterialTheme.typography.headlineSmall)

        SettingsSection("站点") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = viewModel.gallerySite == 0,
                    onClick = { viewModel.updateGallerySite(0) },
                    label = { Text("E-Hentai") },
                )
                FilterChip(
                    selected = viewModel.gallerySite == 1,
                    onClick = { viewModel.updateGallerySite(1) },
                    label = { Text("ExHentai") },
                )
            }
            Text(
                if (viewModel.gallerySite == 0) "当前使用表站 e-hentai.org"
                else "当前使用里站 exhentai.org（需要 igneous Cookie）",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        SettingsSection("外观") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("深色主题")
                Spacer(Modifier.width(16.dp))
                Switch(checked = viewModel.darkTheme, onCheckedChange = viewModel::updateDarkTheme)
            }
        }

        SettingsSection("下载") {
            Text("目录：$downloadDir", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = {
                chooseDirectory()?.let { dir ->
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { platform.updateDownloadDirectory(dir.toPath()) }
                        }
                        directoryMessage = result.fold(
                            onSuccess = {
                                downloadDir = platform.currentDownloadDirectory()
                                viewModel.downloadDirectoryChanged()
                                "下载目录已更新，原目录中的文件未移动。"
                            },
                            onFailure = { "切换失败：${it.message ?: it.javaClass.simpleName}" },
                        )
                    }
                }
            }) { Text("选择目录") }
            directoryMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("下载原图")
                Spacer(Modifier.width(16.dp))
                Switch(
                    checked = downloadOriginImage,
                    onCheckedChange = {
                        downloadOriginImage = it
                        CoreSettings.setDownloadOriginImage(it)
                    },
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (downloadOriginImage) "优先原图，体积较大" else "使用 1280px Normal 档",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                "全局下载限速（页面图片与归档共用）",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (option in listOf(0, 128, 256, 512, 1024, 2048)) {
                    FilterChip(
                        selected = speedLimitKbps == option,
                        onClick = {
                            speedLimitKbps = option
                            CoreSettings.setDownloadSpeedLimit(option * 1024L)
                        },
                        label = { Text(if (option == 0) "不限" else "${option}KB/s") },
                    )
                }
            }
        }

        SettingsSection("缩略图缓存") {
            Text(formatSize(thumbCacheSize), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = {
                scope.launch {
                    ThumbnailLoader.clear()
                    thumbCacheSize = ThumbnailLoader.cacheSizeBytes()
                    message = "缩略图缓存已清空"
                }
            }) { Text("清空缓存") }
        }

        SettingsSection("阅读缓存") {
            Text(formatSize(readCacheSize), style = MaterialTheme.typography.bodyMedium)
            Text(
                "在线阅读时缓存页面，下载同档位时优先复用。上限约 1GB。",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = {
                scope.launch {
                    val cleared = withContext(Dispatchers.IO) { ReadPageCache.clear() }
                    readCacheSize = withContext(Dispatchers.IO) { ReadPageCache.sizeBytes() }
                    message = if (cleared) "阅读缓存已清空" else "部分阅读缓存未能删除，请检查文件占用和目录权限"
                }
            }) { Text("清空阅读缓存") }
        }

        SettingsSection("过滤器与黑名单") {
            val modeLabels = listOf("标题", "上传者", "标签", "标签命名空间")
            Text("过滤器", style = MaterialTheme.typography.titleSmall)
            for (filter in filters) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = filter.enable == true,
                        onCheckedChange = { enabled ->
                            filter.enable = enabled
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    platform.repositories.filters().upsert(filter)
                                    EhFilter.getInstance().reload()
                                }
                                filterRevision++
                            }
                        },
                    )
                    Text(
                        "${modeLabels.getOrElse(filter.mode) { "?" }}：${filter.text.orEmpty()}",
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                filter.id?.let { platform.repositories.filters().delete(it) }
                                EhFilter.getInstance().reload()
                            }
                            filterRevision++
                        }
                    }) { Text("删除") }
                }
            }
            if (filters.isEmpty()) {
                Text("暂无过滤器", style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((index, label) in modeLabels.withIndex()) {
                    FilterChip(
                        selected = filterMode == index,
                        onClick = { filterMode = index },
                        label = { Text(label) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    singleLine = true,
                    label = { Text("过滤内容") },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    val text = filterText.trim()
                    if (text.isEmpty()) {
                        message = "请输入过滤内容"
                        return@Button
                    }
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            EhFilter.getInstance().addFilter(Filter(filterMode, text))
                        }
                        filterText = ""
                        filterRevision++
                    }
                }) { Text("添加过滤器") }
            }

            Text("黑名单上传者", style = MaterialTheme.typography.titleSmall)
            for (item in blacklist) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.badgayname.orEmpty(), modifier = Modifier.weight(1f))
                    Button(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                item.id?.let { platform.repositories.blackList().remove(it) }
                            }
                            filterRevision++
                        }
                    }) { Text("删除") }
                }
            }
            if (blacklist.isEmpty()) {
                Text("暂无黑名单", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = blackName,
                    onValueChange = { blackName = it },
                    singleLine = true,
                    label = { Text("上传者名") },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    val name = blackName.trim()
                    if (name.isEmpty()) {
                        message = "请输入上传者名"
                        return@Button
                    }
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            platform.repositories.blackList().add(BlackList(name).apply {
                                add_time = System.currentTimeMillis().toString()
                            })
                        }
                        blackName = ""
                        filterRevision++
                    }
                }) { Text("添加黑名单") }
            }
        }

        SettingsSection("账号") {
            Text(if (loggedIn) "登录状态：已登录（Cookie 已保存）" else "登录状态：未登录")
            Text("表单登录", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                singleLine = true,
                label = { Text("用户名") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                singleLine = true,
                label = { Text("密码") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = {
                if (username.isEmpty() || password.isEmpty()) {
                    message = "请输入用户名和密码"
                    return@Button
                }
                scope.launch {
                    message = "正在登录…"
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            EhEngine.signIn(null, platform.http().client(), username, password)
                        }
                    }
                    message = result.fold(
                        onSuccess = { user ->
                            val copied = copyAccountCookies()
                            if (copied) {
                                CoreSettings.setLogin(true)
                                loggedIn = true
                                password = ""
                                "登录成功：$user"
                            } else {
                                "登录成功但未取得登录 Cookie：$user"
                            }
                        },
                        onFailure = { "登录失败：${it.message}" },
                    )
                }
            }) { Text("登录") }

            Text("Cookie 登录", style = MaterialTheme.typography.titleSmall)
            Text(
                "可粘贴整段 Cookie（name=value; ...）或从剪贴板读取。",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                value = cookieInput,
                onValueChange = { cookieInput = it },
                label = { Text("ipb_member_id / ipb_pass_hash / igneous") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    runCatching {
                        val text = Toolkit.getDefaultToolkit().systemClipboard
                            .getData(DataFlavor.stringFlavor) as? String
                        if (text.isNullOrBlank()) {
                            message = "剪贴板没有文本"
                        } else {
                            cookieInput = text
                            message = "已读取剪贴板"
                        }
                    }.onFailure {
                        message = "读取剪贴板失败：${it.message}"
                    }
                }) { Text("读取剪贴板") }
                Button(onClick = {
                    val values = parseCookieInput(cookieInput)
                    if (values["ipb_member_id"].isNullOrEmpty() || values["ipb_pass_hash"].isNullOrEmpty()) {
                        message = "Cookie 缺少 ipb_member_id 或 ipb_pass_hash"
                        return@Button
                    }
                    for (domain in EH_COOKIE_DOMAINS) {
                        for ((name, value) in values) {
                            platform.cookies().put(domain, name, value)
                        }
                    }
                    CoreSettings.setLogin(true)
                    loggedIn = true
                    message = "Cookie 已保存，正在校验…"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                EhEngine.getFavorites(
                                    null,
                                    platform.http().client(),
                                    EhUrl.getFavoritesUrl(),
                                    false,
                                )
                            }
                        }
                        message = result.fold(
                            onSuccess = { "登录成功，当前收藏 ${it.galleryInfoList.size} 条" },
                            onFailure = { "Cookie 已保存，校验失败：${it.message}" },
                        )
                    }
                }) { Text("保存 Cookie") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    platform.cookies().clear()
                    CoreSettings.setLogin(false)
                    loggedIn = false
                    cookieInput = ""
                    message = "Cookie 已清除"
                }) { Text("清除 Cookie") }
                Button(onClick = {
                    runCatching { Desktop.getDesktop().open(platform.configDirectory.toFile()) }
                        .onFailure { message = "打开目录失败：${it.message}" }
                }) { Text("打开数据目录") }
                Button(onClick = {
                    runCatching {
                        val logDir = platform.configDirectory.resolve("logs")
                        java.nio.file.Files.createDirectories(logDir)
                        Desktop.getDesktop().open(logDir.toFile())
                    }.onFailure { message = "打开日志目录失败：${it.message}" }
                }) { Text("打开日志目录") }
            }
        }

        SettingsSection("应用数据目录") {
            Text(
                "当前目录：${platform.configDirectory}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "ehviewer.db、cookies.db、settings.properties 都保存在这里。" +
                    "选择一个已有 ehviewer.db 的目录会直接使用它；选择空目录则会把当前数据复制过去。",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = {
                val selected = chooseDirectory("选择应用数据目录")?.toPath()
                    ?.toAbsolutePath()?.normalize() ?: return@Button
                val currentDownload = platform.currentDownloadDirectory()
                    .toAbsolutePath().normalize()
                dataDirPrompt = DataDirPrompt(
                    target = selected,
                    currentDownload = currentDownload,
                    targetDownload = readTargetDownloadDirectory(selected),
                )
            }) { Text("更改应用数据目录") }
            dataDirMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }

        SettingsSection("标签翻译") {
            Text(
                viewModel.tagDatabaseMessage ?: "标签翻译尚未加载",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "用于搜索框中文/英文标签自动补全；首次使用需要下载翻译数据。",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = tagTranslationEnabled,
                    onCheckedChange = {
                        tagTranslationEnabled = it
                        CoreSettings.setShowTagTranslations(it)
                    },
                )
                Text("详情页显示标签中文翻译")
            }
            Button(onClick = { viewModel.loadTagDatabase(true) }) { Text("更新标签翻译") }
        }

        SettingsSection("Android 数据导出") {
            Text(
                "导出为 Android 可导入的 eh.export.db（表结构、user_version=8 对齐）。" +
                    "本地库会写入 DOWNLOADS，归档条目写 ARCHIVE_URI。",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = {
                chooseExportDatabase()?.let { file ->
                    scope.launch {
                        message = "正在导出 ${file.name} ..."
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                AndroidDbExporter(platform.repositories, file.toPath()).exportWithSummary()
                            }
                        }
                        message = result.fold(
                            onSuccess = { summary ->
                                buildString {
                                    append("导出完成：${summary.rows} 条记录\n${file.absolutePath}")
                                    if (summary.mergedBookmarks > 0) {
                                        append("\nAndroid 每个画廊仅保留最新书签，已合并 ${summary.mergedBookmarks} 条旧书签。桌面书签未修改。")
                                    }
                                }
                            },
                            onFailure = { "导出失败：${it.message}" },
                        )
                    }
                }
            }) { Text("导出 eh.export.db") }
        }

        SettingsSection("Android 数据导入") {
            Text(
                "选择 Android 端「设置 → 高级 → 导出数据」生成的 eh.export.db。",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = fileWins, onCheckedChange = { fileWins = it })
                Text("冲突时以文件为准（默认桌面优先）")
            }
            Button(onClick = {
                chooseDatabase()?.let { file ->
                    scope.launch {
                        message = "正在导入 ${file.name} ..."
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                AndroidDbImporter(platform.repositories, file.toPath()).importFromAndroid(
                                    if (fileWins) AndroidDbImporter.ConflictPolicy.FILE_WINS
                                    else AndroidDbImporter.ConflictPolicy.DESKTOP_WINS
                                )
                            }
                        }
                        message = result.fold(
                            onSuccess = {
                                "导入完成：共 ${it.totalImported()} 条，跳过 ${it.skipped} 条\n备份：${it.backupPath}"
                            },
                            onFailure = { "导入失败：${it.message}" },
                        )
                    }
                }
            }) { Text("选择 eh.export.db 并导入") }
        }

        SettingsSection("关于") {
            Text("EhViewer Desktop · ${UpdateChecker.CURRENT_VERSION}", style = MaterialTheme.typography.bodySmall)
            Text("数据目录：${platform.configDirectory}", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    scope.launch {
                        message = "正在检查更新…"
                        val result = withContext(Dispatchers.IO) {
                            runCatching { UpdateChecker.check(platform.http().client()) }
                        }
                        result.fold(
                            onSuccess = { info ->
                                updateInfo = info
                                message = if (info == null) {
                                    "当前已是最新版本 ${UpdateChecker.CURRENT_VERSION}"
                                } else {
                                    "发现新版本 ${info.version}"
                                }
                            },
                            onFailure = { message = "检查更新失败：${it.message}" },
                        )
                    }
                }) { Text("检查更新") }
                updateInfo?.let { info ->
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        runCatching { Desktop.getDesktop().browse(java.net.URI(info.url)) }
                            .onFailure { message = "打开发布页失败：${it.message}" }
                    }) { Text("打开发布页") }
                }
            }
            updateInfo?.let { info ->
                if (info.notes.isNotBlank()) {
                    Text(
                        info.notes.take(500),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        message?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
    }

    dataDirPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { dataDirPrompt = null },
            title = { Text("确认下载目录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("新的应用数据目录：\n${prompt.target}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "当前下载目录：\n${prompt.currentDownload}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val targetDownload = prompt.targetDownload
                    if (targetDownload != null && targetDownload != prompt.currentDownload) {
                        Text(
                            "目标数据目录原来配置的下载目录：\n$targetDownload\n" +
                                "默认仍保持当前下载目录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "切换后默认继续使用当前下载目录，旧下载文件仍可读取。是否更改下载目录？",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val newDownload = chooseDirectory("选择新的下载目录")?.toPath()
                            ?.toAbsolutePath()?.normalize() ?: return@TextButton
                        val target = prompt.target
                        dataDirPrompt = null
                        applyDataDirectorySwitch(target, newDownload)
                    }) { Text("选择新的下载目录…") }
                    Button(onClick = {
                        val target = prompt.target
                        val download = prompt.currentDownload
                        dataDirPrompt = null
                        applyDataDirectorySwitch(target, download)
                    }) { Text("保持当前下载目录") }
                }
            },
            dismissButton = {
                TextButton(onClick = { dataDirPrompt = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    androidx.compose.material3.Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb)
    return String.format(java.util.Locale.US, "%.1f MB", kb / 1024.0)
}

private val EH_COOKIE_DOMAINS = listOf("e-hentai.org", "exhentai.org", "forums.e-hentai.org")

private fun copyAccountCookies(): Boolean {
    val platform = DesktopBootstrap.get()
    var copied = false
    for (name in listOf("ipb_member_id", "ipb_pass_hash", "igneous")) {
        val value = platform.cookies().get("forums.e-hentai.org", name) ?: continue
        for (domain in EH_COOKIE_DOMAINS) {
            platform.cookies().put(domain, name, value)
        }
        if (name != "igneous") {
            copied = true
        }
    }
    return copied
}

internal fun parseCookieInput(raw: String): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    val known = setOf("ipb_member_id", "ipb_pass_hash", "igneous")
    for (part in raw.replace("\r", "\n").split(';', '\n')) {
        var text = part.trim()
        if (text.startsWith("Cookie:", ignoreCase = true)) {
            text = text.substring("Cookie:".length).trim()
        }
        val equals = text.indexOf('=')
        val colon = text.indexOf(':')
        val index = when {
            equals > 0 && (colon < 0 || equals < colon) -> equals
            colon > 0 -> colon
            else -> -1
        }
        if (index <= 0) continue
        val name = text.substring(0, index).trim()
        val value = text.substring(index + 1).trim()
        if (name in known && value.isNotEmpty()) {
            result[name] = value
        }
    }
    return result
}

private fun chooseDirectory(title: String = "选择下载目录"): File? {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = title
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

private fun chooseDatabase(): File? {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.FILES_ONLY
        dialogTitle = "选择 eh.export.db"
        fileFilter = FileNameExtensionFilter("Android export database (*.db)", "db")
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

private fun chooseExportDatabase(): File? {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.FILES_ONLY
        dialogTitle = "导出 Android 数据库"
        selectedFile = File("eh.export.db")
        fileFilter = FileNameExtensionFilter("Android export database (*.db)", "db")
    }
    if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) {
        return null
    }
    val selected = chooser.selectedFile
    return if (selected.name.endsWith(".db", ignoreCase = true)) {
        selected
    } else {
        File(selected.parentFile, selected.name + ".db")
    }
}
