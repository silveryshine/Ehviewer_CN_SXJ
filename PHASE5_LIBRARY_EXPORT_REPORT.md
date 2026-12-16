# Phase 5：本地库拆分 + Android 数据库导出

日期：2026-12-16

## 结论

下载页与本地库正式分离，并新增 Android 兼容导出。

- 下载页只显示**未完成任务**；
- 新增侧栏 **本地库**；
- 本地库使用独立 `LibraryItem` 模型，不再用 `DownloadInfo` 冒充；
- 完成下载、打开 ZIP/7z 都会进入本地库；
- 设置页可导出 Android 可导入的 `eh.export.db`。

## 本地库模型

`LibraryItem`（core）：

- 继承 `GalleryInfo` 的标题/封面/分类等；
- `sourceType`：`download` / `zip` / `7z`；
- `sourcePath`：下载目录名或归档绝对路径；
- `downloadDirname`、`label`、`archiveUri`；
- `addedTime`、`lastReadTime`、`lastPage`、`total`、尺寸/分辨率等。

仓储：

- `LibraryRepository`；
- 桌面 SQLite 表 `library (gid, time, data JSON)`；
- `updateProgress(gid, page, time)`。

## 行为

- 打开本地库时，自动把已有的 `STATE_FINISH` 下载记录迁移为库条目；
- 阅读时同步更新库的 `lastPage/lastReadTime`；
- 打开本地 ZIP/7z 时自动创建/更新库条目；
- 库条目：
  - 阅读；
  - 移出库（不删文件）；
  - 显示来源、页数、进度、上次阅读。
- 下载页只保留进行中任务；完成后进本地库。

## Android 数据库导出

设置页新增 **Android 数据导出**。

- 生成 SQLite 文件，`PRAGMA user_version=8`；
- 表结构、表名与 Android `DaoMaster.SCHEMA_VERSION=8` 对齐：
  - `DOWNLOADS`
  - `DOWNLOAD_LABELS`
  - `DOWNLOAD_DIRNAME`
  - `HISTORY`
  - `QUICK_SEARCH`
  - `LOCAL_FAVORITES`
  - `BOOKMARKS`
  - `FILTER`
  - `Black_List`
  - `Gallery_Tags`
- 本地库条目写入 `DOWNLOADS`：
  - `STATE=3`（完成）；
  - 文件夹条目写 `DOWNLOAD_DIRNAME`；
  - ZIP/7z 条目写 `ARCHIVE_URI`；
- 其他表从桌面仓储导出；
- 保留 Android 导入器可读取的列。

## 验证

- 新增 `AndroidDbExporterTest`：
  - 检查 `user_version=8`；
  - 检查 10 张表都存在；
  - 检查 DOWNLOADS 中文件夹/归档条目和 `ARCHIVE_URI`；
  - 用桌面 `AndroidDbImporter` 反向导入导出文件，确认 2 条库记录可读回。
- 本地库页面真实启动，3 条已完成下载迁移成功：
  - gid 4406285、4406681、4406699。
- core 59 / desktop 12 测试通过。

## 已知限制

1. 移出库只删库记录，不删文件；
2. 本地库暂不支持重下/标签编辑/批量操作；
3. 归档条目导出的 `ARCHIVE_URI` 是桌面路径，Android 端需文件也在对应路径才能打开；
4. 导出只包含已完成库，不导出进行中的下载任务；
5. 导出不包含阅读进度字段（Android 下载表没有该列），进度仍在 `.ehviewer`/设置；
6. 归档下载完成后要等下次打开本地库才迁移为库条目。
