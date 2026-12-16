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
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hippo.ehviewer.core.CoreSettings
import com.hippo.ehviewer.desktop.DesktopBootstrap
import com.hippo.ehviewer.desktop.ReadPageCache
import com.hippo.ehviewer.desktop.importer.AndroidDbExporter
import com.hippo.ehviewer.desktop.importer.AndroidDbImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

@Composable
fun SettingsPane(viewModel: MainViewModel) {
    val platform = remember { DesktopBootstrap.get() }
    val scope = rememberCoroutineScope()

    var message by remember { mutableStateOf<String?>(null) }
    var fileWins by remember { mutableStateOf(false) }
    var downloadDir by remember { mutableStateOf(platform.currentDownloadDirectory()) }
    var thumbCacheSize by remember { mutableStateOf(ThumbnailLoader.cacheSizeBytes()) }
    var readCacheSize by remember { mutableStateOf(ReadPageCache.sizeBytes()) }
    var downloadOriginImage by remember { mutableStateOf(CoreSettings.getDownloadOriginImage()) }
    val loggedIn = platform.cookieCount("e-hentai.org") > 0

    LaunchedEffect(Unit) {
        org.slf4j.LoggerFactory.getLogger("EhViewer.UI").info("settings opened")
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
                    platform.updateDownloadDirectory(dir.toPath())
                    downloadDir = platform.currentDownloadDirectory()
                    message = "下载目录已更新：$downloadDir"
                }
            }) { Text("选择目录") }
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
                    ReadPageCache.clear()
                    readCacheSize = ReadPageCache.sizeBytes()
                    message = "阅读缓存已清空"
                }
            }) { Text("清空阅读缓存") }
        }

        SettingsSection("账号") {
            Text(if (loggedIn) "登录状态：已登录（Cookie 已保存）" else "登录状态：未登录")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    platform.cookies().clear()
                    CoreSettings.setLogin(false)
                    message = "Cookie 已清除"
                }) { Text("清除 Cookie") }
                Button(onClick = {
                    runCatching { Desktop.getDesktop().open(platform.configDirectory.toFile()) }
                        .onFailure { message = "打开目录失败：${it.message}" }
                }) { Text("打开数据目录") }
            }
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
                                AndroidDbExporter(platform.repositories, file.toPath()).export()
                            }
                        }
                        message = result.fold(
                            onSuccess = { "导出完成：$it 条记录\n${file.absolutePath}" },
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
            Text("EhViewer Desktop · Phase 3", style = MaterialTheme.typography.bodySmall)
            Text("数据目录：${platform.configDirectory}", style = MaterialTheme.typography.bodySmall)
        }

        message?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb)
    return String.format(java.util.Locale.US, "%.1f MB", kb / 1024.0)
}

private fun chooseDirectory(): File? {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = "选择下载目录"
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
