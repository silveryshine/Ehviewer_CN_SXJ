# Phase 2 进展：归档下载（解压为普通目录）

> 后续改进（暂停/续传/取消、空间检查、下载页进度、立即入库、失败清理）见
> [PHASE2_ARCHIVE_ROBUSTNESS_REPORT.md](PHASE2_ARCHIVE_ROBUSTNESS_REPORT.md)。

日期：2026-12-16

## 结论

桌面现在支持 E-Hentai 归档下载：

- 详情页“归档下载”读取 archiver 选项；
- 显示原档/重采样的费用、大小；
- 选择后下载 ZIP；
- 下载完成解压为普通下载目录（`00000001.jpg` 等）；
- 自动创建 `DownloadInfo`，标签 `Archiver`，状态已完成。

## 流程

1. 详情页点“归档下载”；
2. `EhEngine.getArchiver(detail.archiveUrl)` 解析：
   - 原档 URL/费用/大小；
   - 重采样 URL/费用/大小；
3. 对话框选择档位；
4. `EhEngine.downloadArchiver(...)` 获取直链；
5. 下载 ZIP 到临时文件，显示进度；
6. `ZipInputStream` 解压图片到画廊下载目录，按顺序命名为 `%08d.ext`；
7. 写入 `DownloadInfo`：
   - `label=Archiver`
   - `STATE_FINISH`
   - `pages/total/downloaded/finished = 页数`
   - `imageMode` 按原档/重采样标记；
8. 删除临时 ZIP。

## 验证

只查询选项，未实际下载，避免消耗 GP：

```
detail.archiveUrl=https://exhentai.org/archiver.php?gid=4404342&token=...
name=[Pixiv] yanje ...
funds=25326 GP
original=25,326 GP / 1.18 GiB
resample=855 GP / 40.74 MiB
```

说明 archiver 页面解析、费用/大小、原档/重采样 URL 都正常。

## UI

- 详情页新增“归档下载”按钮（无归档时禁用）；
- `ArchiveDownloadDialog`：
  - 原档/重采样说明与按钮；
  - 下载进度条与字节进度；
  - 错误提示；
  - 下载中不可关闭。

## 已知限制

1. 没有暂停/断点续传，只能等完成或退出；
2. 没有磁盘空间预检查，原档可能 1GB+；
3. 没有二次 GP 确认（按钮上显示了费用，点击即开始）；
4. 解压前会删除该画廊目录里已有的普通文件（避免旧页残留）；
5. 不支持 7z 归档；
6. 下载进度只在对话框显示，不写 `DownloadRepository` 进度；
7. 解压失败会保留部分文件，需要重试/重下。

## 下一步

1. 7z 支持；
2. 归档下载暂停/续传；
3. 归档下载记录/进度进入下载页；
4. 下载前磁盘空间检查。
