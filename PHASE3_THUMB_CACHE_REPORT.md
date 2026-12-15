# Phase 3 优化：缩略图磁盘缓存

日期：2026-12-15

## 结论

缩略图不再每次现场下载：现在按 **内存 → 磁盘 → 网络** 顺序加载，成功下载后写入磁盘，后续启动直接读盘。

实测：下载页封面写入

```
%APPDATA%\EhViewer\thumbnails\7f6f54...cad.img
34,322 字节
```

## 实现

- `ui/Thumbnails.kt` 的 `ThumbnailLoader`：
  - 内存缓存：`ConcurrentHashMap<String, ImageBitmap>`；
  - 磁盘缓存：`%APPDATA%\EhViewer\thumbnails`；
  - 文件名：URL 的 SHA-256 + `.img`，原始图片字节直接保存；
  - 并发去重：同一 URL 同时只发一个请求（`CompletableDeferred`）；
  - 写入：临时文件 + 原子 move，失败不影响显示；
  - 读盘解码失败会删除坏文件并回源。
- 同一组件同时服务画廊网格和下载页封面。
- 设置页新增“缩略图缓存”：
  - 显示当前占用大小；
  - “清空缓存”按钮（同时清内存与磁盘）。

## 验证

- 下载页启动后约 10 秒，`thumbnails` 目录出现 34KB 缓存文件；
- 再次启动会先读盘（无需重新请求）；
- `:desktop:compileKotlin` 通过；
- core 58 / desktop 11 测试通过。

## 已知限制

1. 缓存目前没有容量上限/过期淘汰，只会增长；需要时可加 LRU/上限清理；
2. 缓存 key 是完整 URL，URL 分辨率变化会生成新文件；
3. 清空缓存不会删除正在显示的内存图（下一次重新加载）。
