# Phase 1 URL/快捷搜索迁移报告

日期：2026-12-14
对应方案：Phase 1 的 `ListUrlBuilder` / `GalleryListUrlParser` / `QuickSearch`。

## 结论

**完成。** `ListUrlBuilder`、`GalleryListUrlParser`、`QuickSearch` 已进入 core；桌面仓储与 Android 导入均支持 `QUICK_SEARCH`。

- core 40 个测试通过；
- desktop 11 个测试通过；
- Android 导入器现在覆盖 10 张表（增加 `QUICK_SEARCH`）。

## 迁移内容

### ListUrlBuilder

- 去掉 `Parcelable`，保留 `Cloneable`；
- 去掉 UI 相关：
  - `GalleryInfoContentHelper` / `ContentHelper` 常量与 `build(int pageAction, helper)` 重载；
  - `AdvanceSearchTable` 改为 core 的 `AdvanceSearch` 常量类；
- `TextUtils` → `Strings`；
- `EhConfig` 分类位改为 core 常量类（与原值一致，`ALL_CATEGORY = 0x3ff`）；
- 保留能力：普通搜索、标签、上传者、订阅、过滤、热门、图搜、Top 榜、快捷搜索互转（`set(QuickSearch)` / `toQuickSearch`）、页面索引。

**桌面分页说明**：原 `build(pageAction, helper)` 依赖 Android 列表组件的 href 字段，已删除；桌面端分页应使用列表解析结果里的 `next/prev` 链接，或设置 `pageIndex` 后调用 `build()`。

### GalleryListUrlParser

- 支持 `/tag/...`、`/uploader/...`、`/?f_search=...`、分类路径；
- 仅接受 `e-hentai.org` / `exhentai.org` / `lofi.e-hentai.org`；
- `Utilities.contain` 改为 JDK `Arrays.asList(...).contains(...)`。

### QuickSearch

- core 新增 `QuickSearch` POJO（id/name/mode/category/keyword/advanceSearch/minRating/pageFrom/pageTo/time）；
- 新增 `QuickSearchRepository` 与 `Repositories.quickSearch()`；
- 桌面 `SqliteRepositories` 增加 `quick_search` 表与 CRUD；
- Android 导入器增加 `QUICK_SEARCH` 表，冲突键为 `mode|category|keyword|advanceSearch`。

## 验证

| 验证 | 结果 |
|---|---|
| `ListUrlBuilderTest` | 搜索 URL、页面索引、QuickSearch 往返、clone |
| `GalleryListUrlParserTest` | tag / uploader / 搜索查询 / 非法 host |
| `SqliteRepositoriesTest` | 增加 quickSearch CRUD |
| `AndroidDbImporterTest` | 增加 QUICK_SEARCH 导入与计数 |
| 全量测试 | core 40、desktop 11 通过 |

## 已知限制

1. `EhUrlOpener` 仍在 app 侧：桌面还没有“粘贴/外部链接自动路由”的 UI 入口，但解析能力已经具备。
2. core `ListUrlBuilder` 不包含 `build(pageAction, helper)`；桌面需要自己处理翻页动作。
3. `QuickSearch.toJson`/`fromJson` 未迁移（导入/存储走 JSON 字段映射，不影响当前功能）。
4. `MODE_IMAGE_SEARCH` 仍只返回图搜主页 URL，桌面图搜上传流程未接。

## 下一步

1. `EhEngine`/`EhClient` 去 `AsyncTask`/`Context`，桌面接入完整客户端（列表/详情/收藏/评论）。
2. `EhUrlOpener` 逻辑下沉 core，桌面接剪贴板/命令行 URL。
3. 下载引擎消费 `DownloadRepository`。
4. Compose 主窗口（搜索框直接用 `ListUrlBuilder`）。
