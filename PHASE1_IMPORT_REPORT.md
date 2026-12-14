# Phase 1 Android 数据导入报告

日期：2026-12-14
对应方案：[DESKTOP_PORT_PLAN.md](DESKTOP_PORT_PLAN.md) 的 Phase 1“Android 导出 DB 导入器”。

## 结论

**完成第一版。** 桌面端可以读取 Android 导出的 `eh.export.db`，把下载记录、标签、目录名、历史、过滤、黑名单、本地收藏、书签、标签缓存导入 SQLite 仓储。

- 默认冲突策略：**桌面已有记录优先**（`DESKTOP_WINS`）；
- 导入前自动备份桌面库（`VACUUM INTO`）；
- 整个导入在一个事务里，失败回滚；
- core 33 + desktop 10 个测试通过；CLI 主链路仍为 `SPIKE OK`。

## 实现

### 入口

`AndroidDbImporter`（desktop，`com.hippo.ehviewer.desktop.importer`）：

```kotlin
val importer = AndroidDbImporter(repositories, Paths.get("eh.export.db"))
val result = importer.importFromAndroid(AndroidDbImporter.ConflictPolicy.DESKTOP_WINS)
```

CLI 用法：

```
gradle :desktop:spikeCli --args="--import-db D:\path\eh.export.db"
gradle :desktop:spikeCli --args="--import-db ... --import-policy file"
```

输出示例：

```
[import] downloads=12 labels=2 dirnames=12 history=40 filters=3 blacklist=1 favorites=8 bookmarks=2 tags=12 skipped=5 total=80
[import] backup=C:\Users\...\AppData\Roaming\EhViewer\ehviewer-backup-20261214-203000-123.db
```

### 覆盖的表

| Android 表 | 导入到 |
|---|---|
| `DOWNLOADS` | `DownloadRepository` |
| `DOWNLOAD_LABELS` | `DownloadRepository` 标签 |
| `DOWNLOAD_DIRNAME` | `DownloadRepository` 目录名 |
| `HISTORY` | `HistoryRepository` |
| `FILTER` | `FilterRepository` |
| `Black_List` | `BlackListRepository` |
| `LOCAL_FAVORITES` | `FavoriteRepository` |
| `BOOKMARKS` | `BookmarkRepository` |
| `Gallery_Tags` | `TagCacheRepository` |
| `QUICK_SEARCH` | `QuickSearchRepository`（后续补充，见 [PHASE1_URL_REPORT.md](PHASE1_URL_REPORT.md)） |

字段按 Android greenDAO 实际列名读取（如 `TITLE_JPN`、`SIMPLE_LANGUAGE`、`ARCHIVE_URI`、`BADGAYNAME`）。

### 冲突与备份

- `DESKTOP_WINS`：按主键/业务键判断桌面是否已有，已有则 `skipped++`；
- `FILE_WINS`：覆盖桌面记录；
- 备份：导入前 `VACUUM INTO` 到 `ehviewer-backup-<时间戳>.db`，结果里返回路径；
- 事务：`SqliteRepositories.inTransaction`，任一行失败整体回滚；
- 缺表容错：Android 库缺少某张表时跳过该表（兼容旧版本导出）。

### 仓储增强

`SqliteRepositories` 新增：

- `databaseFile` 属性；
- `backupTo(path)`（在线备份）；
- `inTransaction(block)`（事务）。

## 验证

| 验证 | 结果 |
|---|---|
| `AndroidDbImporterTest` | 全表导入、桌面优先、文件优先、缺表容错 |
| 备份文件 | 导入后存在且路径返回 |
| `:core:test` | 33 个测试通过 |
| `:desktop:test` | 10 个测试通过 |
| CLI | `SPIKE OK` |

## 已知限制

1. `QUICK_SEARCH` 已在后续的 `ListUrlBuilder` 迁移中补齐（见 [PHASE1_URL_REPORT.md](PHASE1_URL_REPORT.md)），本报告编写时尚未包含。
2. `Gallery_Tags` 的 `CREATE_TIME` / `UPDATE_TIME` 未保留（当前模型没有这两个字段）。
3. 冲突判断对历史/书签等使用内存集合，数据量大时首次导入会全量加载；个人数据规模可接受。
4. 备份文件不会自动清理，需要手动删。
5. 还没有导入 UI（命令行参数先行）；Compose 设置页后续接。

## 下一步

1. `EhEngine`/`EhClient` 去 `AsyncTask`/`Context`，桌面接入完整客户端。
2. 标签同步接回 `TagCacheRepository`。
3. 下载引擎消费 `DownloadRepository`。
4. Compose 主窗口与“导入数据”设置项。
