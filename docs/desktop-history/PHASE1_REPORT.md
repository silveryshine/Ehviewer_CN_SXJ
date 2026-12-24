# Phase 1 进展报告（第一块：数据模型去 Parcelable + 全量 parser 迁移）

> 阶段快照：本报告记录当时的 22/29 状态；后续已完成 25/25 parser 与 EhEngine/EhClient 迁移，最新状态见 `PHASE1_ENGINE_REPORT.md` 与 `PHASE1_REVIEW.md`。

日期：2026-12-14
对应方案：[DESKTOP_PORT_PLAN.md](DESKTOP_PORT_PLAN.md) 的 Phase 1 前半段。

## 结论

**完成。** 22 个 parser、18 个数据模型、8 个异常类、`EhUrl`/`UrlBuilder`/`EhCacheKeyFactory` 已进入 `:core`，数据模型全部去掉 `Parcelable`，core 仍然零 `android.*`。

验证结果：

```
:core:test                    29 个测试全部通过
:desktop:compileKotlin        BUILD SUCCESSFUL
:desktop:spikeCli             SPIKE OK（登录 loggedIn=true，exhentai accessible=true）
合并回归                      BUILD SUCCESSFUL in 9s，EXIT=0
```

## 迁移范围

### 已迁入 core 的 parser（22）

`ArchiveParser`、`ComicInfoParser`、`EhEventParse`、`FavoritesParser`、`ForumsParser`、`GalleryApiParser`、`GalleryDetailParser`、`GalleryDetailUrlParser`、`GalleryListParser`、`GalleryMultiPageViewerParser`、`GalleryPageApiParser`、`GalleryPageParser`、`GalleryPageUrlParser`、`GalleryTokenApiParser`、`GetEditCommentParser`、`ParserUtils`、`ProfileParser`、`RateGalleryParser`、`SignInParser`、`TopListParser`、`TorrentParser`、`VoteCommentParser`。

### 暂不迁移（3，依赖 UI/平台）

| Parser | 原因 |
|---|---|
| `EhHomeParser` | 依赖 `HomeDetail`（Android `Context`/资源） |
| `GalleryListUrlParser` | 依赖 `ListUrlBuilder`（仍绑定 `QuickSearch`/`Settings`/UI helper） |
| `MyTagLitParser` | 依赖 `UserTag` → `EhTagDatabase`/`TagTranslationUtil`（SQLite/Context） |

### 已迁入 core 的数据模型（18）

`GalleryDetail`、`GalleryComment`、`GalleryCommentList`、`GalleryTagGroup`、`GalleryPreview`、`PreviewSet`、`NormalPreviewSet`、`LargePreviewSet`、`GalleryApiInfo`、`NewVersion`、`Tag`、`TorrentInfo`、`ArchiverData`、`EhTopListDetail`、`EhNewsDetail`、`TopListInfo`、`TopListItem`、`TopListItemArray`（`GalleryInfo` 在 Phase 0 已完成）。

### 基础设施

- `EhUrl`、`UrlBuilder`、`EhCacheKeyFactory` 复制并去 Android 化。
- core 新增 shim：`Logs`（slf4j）、`Base64`（okio）、`CoreSettings`、`ExceptionUtils`、`JsoupUtils`、`MutableBoolean`、`DataUtils`（反射浅拷贝）、`IntList`（去 Parcelable）。
- `StringUtils` 补齐 `trim`/`equals`/`split`；`EhUtils` 补齐 `NONE`/`ALL_CATEGORY` 与缩略图分辨率逻辑。

## 去 Parcelable 的处理

- 批量删除 `import android.os.Parcel/Parcelable`、`implements Parcelable`、`writeToParcel`、`describeContents`、`CREATOR`、`(Parcel in)` 构造器。
- 预览集的 `load(LoadImageView...)`（UI 方法）从 `PreviewSet`/`GalleryPreview`/`Normal`/`Large` 删除；core 只保留数据与 URL。
- `GalleryDetail.getNewGalleryDetail()` 的 `DataUtils.copy` 改为反射浅拷贝。

## 行为差异（待后续仓储恢复）

迁移时为解除平台耦合，暂时移除了两处逻辑，后面用仓储接口恢复：

1. `GalleryDetailParser` 不再按 `EhDB.inBlackList(user)` 过滤评论；
2. `GalleryListParser` 不再调用 `GalleryListTagsSyncTask`，也不再查 `EhDB.containLocalFavorites`（收藏槽位固定为 `-2`）。

`FavoritesParser` 的“未登录”异常文案改为固定英文；后续由 UI 层本地化。

另外修正了一个上游测试 fixture 的问题：
- `GalleryPageParserTest` 引用的资源名与仓库里实际文件不一致，改为 `GalleryPageParserTest.html`；
- `TorrentParser` 的正则放宽为允许 `<a>` 与 `href` 跨行（真实页面早已如此），使 fixture 能匹配。

## 测试

迁入并去 Robolectric 的测试：

- `ArchiveParserTest`
- `ComicInfoParserTest`
- `GalleryDetailUrlParserTest`
- `GalleryPageApiParserTest`
- `GalleryPageParserTest`
- `GalleryPageUrlParserTest`
- `TorrentParserTest`
- `GalleryDetailPreviewSetTest`
- 原有 `GalleryApiParserTest`

合计 **29 个测试通过**，不再依赖 Android/Robolectric。

`GalleryListParserTest` 没有迁入：它引用了不存在的资源名与 `ListUrlBuilder.MODE_NORMAL`，且 `ListUrlBuilder` 暂未迁移；等 ListUrlBuilder 进入 core 后补。

## 已知缺口

1. `ListUrlBuilder`/`FavListUrlBuilder`/`QuickSearch`/`HomeDetail`/`UserTag` 仍在 app 侧，相关 parser 未迁移。
2. `EhEngine`/`EhClient` 仍在 app 侧；桌面 CLI 目前只走 gdata + 首页链接提取。
3. 仓储（黑名单、本地收藏、标签同步）尚未接口化，上述行为差异需在 Phase 1 后半段恢复。
4. Android 侧未做任何改动，也没有构建验证（按约定）。

## 下一步建议

1. `Settings` → `CoreSettings` 门面 + `KeyValueStore`；`CookieStore` 接口化。
2. 仓储接口：黑名单、本地收藏、标签缓存、下载/历史/收藏等；桌面 sqlite-jdbc 实现。
3. `ListUrlBuilder` + `QuickSearch` 进 core，补 `GalleryListUrlParser`/`MyTagLitParser`/`EhHomeParser`。
4. `EhEngine`/`EhClient` 去 `AsyncTask`/`Context`，桌面 CLI 升级为完整 client。
5. 然后进入 Compose 主窗口与列表/详情。
