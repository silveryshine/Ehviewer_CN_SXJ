# Phase 3 设置页 / 收藏页报告

日期：2026-12-15
对应方案：Phase 3 “收藏/设置页”增量。

## 结论

**完成。** 桌面端现在有可用的设置页与只读收藏页，并做了真实运行验证。

- 设置页可正常打开（`settings opened`）；
- 云端收藏真实加载 **50 条**，`next=true`；
- 本地收藏可以读取导入到 `ehviewer.db` 的数据；
- core 43 / desktop 11 个测试全绿。

## 设置页

入口：侧栏“设置”。

| 功能 | 说明 |
|---|---|
| 站点 | E-Hentai / ExHentai 切换，写入 `CoreSettings.gallerySite`，影响后续请求 |
| 外观 | 深色/浅色主题切换，持久化到 `settings.properties` |
| 下载 | 显示并选择下载目录，写入 `download_location`，立即切换 `Storage` |
| 账号 | 显示 Cookie 登录状态；清除 Cookie；打开数据目录 |
| Android 导入 | 选择 `eh.export.db`，可选“文件优先”，复用 `AndroidDbImporter`（备份+事务） |
| 关于 | 版本阶段与数据目录 |

相关实现：

- `desktop/.../ui/SettingsPane.kt`
- `DesktopPlatform.updateDownloadDirectory(...)` / `currentDownloadDirectory()`
- `CoreSettings.KEY_DARK_THEME`

## 收藏页

入口：侧栏“收藏”。

- **云端收藏**：`FavoritesParser` 解析 `favorites.php`，复用列表网格与详情跳转；
- **本地收藏**：读取 `FavoriteRepository`（来自 Android 导入或后续本地收藏）；
- 分页：云端使用 `FavoritesParser.Result.nextHref`；
- 未登录时显示“未登录：请先写入 Cookie”，不发请求。

## 运行验证

用调试环境变量直接进入页面（避免坐标点击的不确定性）：

```powershell
$env:EHV_START_ROUTE='settings'
gradle :desktop:run --configure-on-demand

$env:EHV_START_ROUTE='favorites'
gradle :desktop:run --configure-on-demand
```

日志：

```
[EhViewer.UI] settings opened
[EhViewer.UI] favorites requested
[EhViewer.UI] favorites loaded: items=50, pages=-1, next=true
```

> `EHV_START_ROUTE` 仅用于开发验证，可选值：`settings`、`favorites`、`local-favorites`。

## 顺手修复

- 在设置页点击侧栏“首页”之前不会切回列表；现在 `loadHome()` 会显式设置 `Route.List`；
- 收藏页的“加载更多”按当前来源分派（云端走收藏接口，本地不分页）；
- 首页 `pages=-1` 不再显示“-1 页”。

## 已知限制

1. 设置页还没有站点登录表单，账号仍依赖 Cookie 文件；
2. 下载目录已经可改，但下载引擎还没接入；
3. 收藏页只读：批量移动/删除/新建收藏夹未做；
4. 本地收藏依赖导入的数据，尚未实现桌面端“添加本地收藏”；
5. 文件选择对话框只在 Windows 桌面验证过，尚未做自动化测试；
6. 标签翻译、过滤/黑名单 UI 仍未接。

## 下一步

1. **历史页**（`HistoryRepository`）与下载页占位替换；
2. Phase 2 下载引擎（下载目录设置已经就绪）；
3. 详情页“阅读/下载”按钮接线。
