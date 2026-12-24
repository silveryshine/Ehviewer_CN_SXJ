# Phase 4 进展：在线阅读

日期：2026-12-15

## 结论

未下载的画廊现在可以在线阅读：

- 详情页“阅读”不再要求已下载；
- 本地有文件时优先读本地，缺页自动在线补；
- 复用 core `SpiderQueen.fetchPageBytes` 取页；
- pToken 走已有链路：详情预览 → MPV → 详情分页兜底；
- 阅读器顶部显示“在线 / 本地”。

验证：

```
reader opened: gid=4404342, pages=447, index=0
reader mode=SINGLE, direction=LTR, online=true
reader page 0 decoded=true size=447
reader page 2 decoded=true size=447
```

## 实现

- `ReaderPage.file` 改为可空：
  - 本地页：文件；
  - 在线页：`null`，解码时走 `SpiderQueen`。
- `openReader(info, detail)`：
  - 扫描本地目录；
  - 总页数取 `info.pages`；
  - 缺失页标记为在线；
  - 有缺失时创建 `SpiderQueen`，并用详情预览补 pToken。
- `decodeReaderPage`：
  - 本地有文件读文件；
  - 否则 `readerQueen.fetchPageBytes(index)`。
- 在线阅读不做单页预加载，避免额外请求；连续模式只加载可见页。

## 性能说明

- 如果详情预览已经覆盖当前页，取页很快；
- 若 MPV 不可用，第一次打开会走详情分页兜底补 pToken，**可能要几十秒**；
- 兜底完成后 pToken 写入 `.ehviewer`，同一画廊后续打开会快；
- 在线页面只在内存缓存，不落盘。

## 已知限制

1. 在线阅读没有磁盘缓存；
2. 509/网络失败目前只显示“图片解码失败”，没有重试按钮；
3. 在线连续模式没有预加载，滚动时可能等取页；
4. 在线阅读会创建一个空下载目录/`.ehviewer`（用于缓存 pToken）；
5. 进度仍是桌面设置，不写 `.ehviewer`。

## 下一步

1. 在线失败重试/509 提示；
2. 进度写回 `.ehviewer`；
3. 在线页面磁盘缓存；
4. 连续模式占位/跳页/性能。
