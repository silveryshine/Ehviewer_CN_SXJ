# Phase 1 仓储层报告（第一版）

日期：2026-12-14
对应方案：[DESKTOP_PORT_PLAN.md](DESKTOP_PORT_PLAN.md) 的 Phase 1“仓储接口 + 桌面实现”。

## 结论

**完成第一版。** core 有了平台无关的仓储接口与实体模型，桌面端用单个 SQLite 文件实现；parser 的黑名单过滤与本地收藏标记已经通过仓储恢复。

- core 33 个测试通过；
- desktop 7 个测试通过（含仓储 CRUD）；
- CLI 端到端仍为 `SPIKE OK`（`loggedIn=true`、`accessible=true`）。

## core 新增

### 实体（`com.hippo.ehviewer.dao`，去 greenDAO）

`DownloadInfo`、`DownloadLabel`、`DownloadDirname`、`HistoryInfo`、`Filter`、`BlackList`、`LocalFavoriteInfo`、`BookmarkInfo`、`GalleryTags`。

- 全部改为普通 POJO，公开字段，无注解、无 `Parcelable`、无 DAO；
- `DownloadInfo`/`HistoryInfo`/`LocalFavoriteInfo`/`BookmarkInfo` 继承 core 的 `GalleryInfo`。

### 仓储接口（`com.hippo.ehviewer.core.repo`）

| 接口 | 能力 |
|---|---|
| `DownloadRepository` | 下载记录 CRUD、标签、目录名 |
| `HistoryRepository` | 历史 CRUD / 清空 |
| `BlackListRepository` | 黑名单列表、按上传者判断、增删 |
| `FavoriteRepository` | 本地收藏列表、判断、增删 |
| `FilterRepository` | 过滤规则增改删 |
| `BookmarkRepository` | 书签页增改删 |
| `TagCacheRepository` | 画廊标签缓存 |
| `Repositories` | 聚合入口 |
| `CoreRepositories` | parser/下载器使用的静态入口，未初始化时返回安全默认值 |

`Platform` 增加 `repositories()`；`AppContext` 提供 `repositories()` 便捷方法。

### parser 行为恢复

- `GalleryDetailParser`：恢复 `CoreRepositories.isBlacklisted(comment.user)` 评论过滤；
- `GalleryListParser`：恢复本地收藏标记（`favoriteSlot = -1/-2`）。

## desktop 实现

`SqliteRepositories`（`%APPDATA%\EhViewer\ehviewer.db`）：

- 表：`downloads`、`download_labels`、`download_dirname`、`history`、`black_list`、`filters`、`local_favorites`、`bookmarks`、`gallery_tags`；
- 实体以 JSON 存入 `data` 列，`gid`/`name`/`time` 作为索引列；
- 提供与接口对应的 CRUD，黑名单按 `name` 建索引并用 `SELECT 1 ... LIMIT 1` 判断。

`DesktopPlatform` 装配 `SqliteRepositories`；`DesktopBootstrap` 调用 `CoreRepositories.init(...)`。

## 设计说明：为什么先用 JSON 列

Android 的 greenDAO 表是“一列一字段”，桌面第一版采用“主键/索引列 + JSON data”：

- 优点：加字段不需要改 DDL，第一版 CRUD 快、测试简单；
- 代价：不能按字段做 SQL 查询，Android 导出库不能直接 `ATTACH` 复用；
- 计划：后续做 **Android DB 导入器**时，按 Android 表结构读取并映射到实体，不要求桌面库表结构一致；需要按字段检索时再迁到列式 schema（带数据库版本迁移）。

这是对原方案“schema 对齐”的一处有意偏离，已在报告中标注。

## 验证

| 验证 | 结果 |
|---|---|
| `:core:test` | 33 个测试通过 |
| `:desktop:test` | 7 个测试通过（Properties/SQLite/仓储） |
| 仓储 CRUD | 下载、标签、目录名、历史、过滤、黑名单、收藏、书签、标签缓存均覆盖 |
| CLI | `SPIKE OK`，仓储初始化不影响启动与登录 |

## 已知缺口

1. 还没有 Android `eh.export.db` 导入器（下一项）。
2. `GalleryListTagsSyncTask` 的标签同步未接回（需要 `TagCacheRepository` + 网络任务）。
3. 桌面库没有 schema 版本号/迁移机制。
4. 下载引擎尚未消费 `DownloadRepository`（Phase 2）。
5. 过滤规则尚未接回 `EhFilter`（core 侧还没有对应过滤入口）。

## 下一步

1. Android `eh.export.db` 导入器（表映射 + 冲突策略 + 备份回滚）。
2. 标签同步接回 `TagCacheRepository`。
3. `ListUrlBuilder`/`QuickSearch` 进 core，补 `GalleryListUrlParser`。
4. 下载引擎接 `DownloadRepository`。
5. Compose 主窗口（列表/详情先用现有 repository + gdata）。
