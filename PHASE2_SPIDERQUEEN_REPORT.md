# Phase 2 进展：SpiderQueen 下载路径（core）

日期：2026-12-15
范围：`SpiderQueen` 的下载链路（非阅读解码）。

## 结论

**下载路径跑通。** core 新增 `SpiderQueen`，完成：

- pToken 补全：本地 `.ehviewer` → detail 预览 → 多页查看器（MPV）；
- 页 URL → 图片 URL；
- 509 识别与重试；
- 图片写盘，自动识别 jpg/png/gif/webp；
- 下载后持久化 `.ehviewer`。

真实请求验证：

```
[download] page=0 file=00000001.webp size=85344 pages=447
```

目录：

```
%USERPROFILE%\EhViewer\download\4404342-...\
  .ehviewer
  00000001.webp
```

## API

```java
SpiderQueen queen = new SpiderQueen(storage, galleryInfo, okHttpClient);
queen.setDetail(detail);              // 合并 detail 预览 pToken
StorageRef file = queen.downloadPage(index);
queen.downloadAll(listener);          // 顺序下载整本
```

下载流程：

1. `ensurePToken(index)`：
   - 本地 `.ehviewer`；
   - 没有则拉 `mpv/{gid}/{token}`，解析 `imagelist` 补全；
2. `EhUrl.getPageUrl(gid, index, pToken)`；
3. `EhEngine.getGalleryPage(...)` 取 `imageUrl`；
4. 509 判断（`/509.gif`、`/509s.gif`、HTTP 509）；
5. 带 Referer 请求图片并写盘；
6. 每页更新 `.ehviewer`。

## 补齐项（本轮）

- **并发**：`ExecutorService` 固定线程池（默认 3），`downloadAll` 并行下载；支持 `cancel()`；
- **换源**：候选 `imageUrl` → `originImageUrl` → `otherImageUrl`；`skipHathKey` 追加 `nl=` 重载页面；API fallback 带 `previousPToken`；
- **重试**：509 指数退避 3 次；单页多候选图片依次尝试；
- **MimeTypes**：抽出 `core/util/MimeTypes`，按字节头判断扩展名；
- **可测试接口**：`PageFetcher` + `OkHttpPageFetcher`，测试可注入假请求；
- **测试**：并发、换源、API fallback 三个用例，core 共 **56** 个测试。

## 测试

| 项 | 结果 |
|---|---|
| `:core:test` | 56 个通过 |
| `:desktop:test` | 11 个通过 |
| 真实单页下载（page 0） | webp 85,344 字节 |
| 真实单页下载（page 1） | webp 105,166 字节 |
| 目录布局 | `.ehviewer` + `00000001/2.webp` |

## 已知限制

1. **没有下载记录**：CLI 只写文件，尚未创建 `DownloadInfo`、不更新下载页；
2. **没有阅读解码**：`Image`/`GalleryPageView` 耦合已去掉，阅读留 Phase 4；
3. **阅读缓存**（BeerBelly）未接，当前只写下载目录；
4. **暂停/续传**尚未实现，只有全量取消；
5. **进度回调是页级**，没有字节级进度；
6. **测试页面已清理**，未留下半本画廊。

## 下一步

进入 `DownloadEngine`：

- 下载队列、标签、暂停/继续；
- 并发下载（每画廊 2–3 线程）与全局限速；
- 每页/整本进度写 `DownloadRepository`，下载页实时刷新；
- 托盘后台与关闭窗口策略。
