# Phase 5：本地库画廊标签搜索（gallery_tags 方案）

日期：2026-12-17

## 结论

采用方案 1：复用 `gallery_tags` 表作为本地画廊标签缓存，并在本地库搜索中使用。

## 写入

- 打开画廊详情成功后：
  - `GalleryDetail.tags` → `GalleryTags.fromGroups(gid, tags)`；
  - 写入 `TagCacheRepository`（SQLite `gallery_tags`）。
- 本地库工具栏新增 **补全标签**：
  - 对没有标签缓存的下载目录条目逐个请求详情；
  - 成功则写入 `gallery_tags`；
  - 归档条目跳过。

## 数据结构

`GalleryTags` 新增：

- `fromGroups(gid, GalleryTagGroup[])`：
  - 把标签组序列化为逗号分隔的 namespace 字段；
- `toTagList()`：
  - 转回 `artist:foo / female:bar`，misc 不带前缀；
  - 与 Android `Gallery_Tags` 的搜索结构一致。

本地库加载时读取所有 `gallery_tags`，转换成：

```
Map<gid, List<canonical tag>>
```

## 搜索

本地库搜索框改为 `TagSearchField`：

- 支持标题或标签；
- 空格分词做 AND；
- 每个 token 可匹配：
  - 标题包含；
  - 任意标签包含；
- 支持输入中文/英文标签并使用自动补全。

示例：

```
artist:foo
female:bar artist:baz
```

必须在同一条目中同时匹配多个 token。

## 展示

本地库卡片显示最多 3 个标签：

```
artist:foo · female:bar · parody:baz +2
```

无缓存时显示“无标签缓存”。

## 验证

- 新增 `GalleryTagsTest`：
  - 标签组转字段；
  - 字段转规范标签列表。
- core **65** / desktop **20** 测试通过。

## 已知限制

1. 需要先打开过详情，或手动点“补全标签”，否则旧库条目没有标签；
2. 补全标签会逐个请求详情，受站点限流影响；
3. 归档条目没有站点标签；
4. 搜索是本地包含匹配，不做服务端标签匹配；
5. 标签缓存只来自详情页，不保证与站点实时同步；
6. 导出 Android DB 时 `Gallery_Tags` 会随缓存一起导出。
