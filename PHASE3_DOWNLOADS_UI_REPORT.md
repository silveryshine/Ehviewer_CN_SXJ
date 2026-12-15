# Phase 3 优化：下载页分组 + 详情下载状态

日期：2026-12-15

## 1. 下载页分组与封面

- 下载页分为两段：
  - **下载中**：`WAIT` / `DOWNLOAD` / `FAILED` / `UPDATE` 等未完成记录；
  - **已下载**：`FINISH`。
- 每行左侧显示封面（84×112），复用缩略图加载器；
- 每行显示状态、标签、`已下载/总页数`、时间；
- 列表仍支持暂停/继续/详情/删除。

## 2. 详情页下载按钮状态

详情页不再固定显示“下载”，而是读取当前画廊的 `DownloadInfo`：

| 状态 | 按钮 |
|---|---|
| 无记录 / 无效 | 下载 |
| `WAIT` | 等待中（禁用） |
| `DOWNLOAD` | 下载中 x/y（禁用） |
| `FINISH` | 已下载（禁用） |
| `FAILED` | 重试下载 |
| `UPDATE` | 更新 |
| `GOTO_NEW` | 下载新版本 |

状态来源：

- 打开详情时查询 `DownloadRepository`；
- 下载引擎每次进度回调触发 `refreshDownloads()`，同时更新当前详情的按钮状态。

## 3. 代码调整

- 缩略图抽到 `ui/Thumbnails.kt`，画廊网格和下载页共用；
- `MainViewModel` 增加 `detailDownload` 状态；
- `DownloadsPane` 按状态分组；
- 下载页封面为空时显示灰色占位，不再转圈。

## 验证

- `:desktop:compileKotlin` 通过；
- `:core:test` 58、`:desktop:test` 11 通过；
- 现有 `ehviewer.db` 中有一条完成记录，`--dump-downloads` 能读出 `22/22`。

## 已知限制

- 分组内没有排序/筛选/批量操作；
- 封面只有内存缓存；
- 详情页“阅读”仍禁用（Phase 4）。
