# Phase 4 阅读器（第一版：本地单页）

日期：2026-12-15

## 结论

本地已下载画廊已经可以阅读：

- 页列表从下载目录读取（`00000001.webp` 等）；
- Skia 解码为 Compose `ImageBitmap`；
- 单页显示、上一页/下一页、滑杆跳页；
- 键盘：←/A 上一页，→/D/空格 下一页，Home/End 首尾，Esc 返回；
- 内存缓存 3 页 + 预加载前后各 2 页；
- 阅读进度写入 `settings.properties`（`reader_progress_<gid>`）。

验证：

```
reader opened: gid=4406285, pages=22, index=0
reader page 0 decoded=true size=22
（右键两次）
reader page 3 decoded=true size=22
```

## 入口

- 下载页已完成项：**阅读**；
- 详情页：下载状态为 `FINISH` 时，**阅读**可点。

## 实现

- `MainViewModel`：
  - `Route.Reader`；
  - `loadReaderPages`：扫描下载目录，按文件名页码排序；
  - `loadReaderPage`：异步解码、取消旧任务、缓存、预加载；
  - `readerNext/Prev/GoTo`、`closeReader`；
  - 进度持久化。
- `ReaderPane.kt`：
  - 黑底、Fit 显示；
  - 顶部标题/页码/返回；
  - 底部滑杆与翻页按钮；
  - `FocusRequester` + `onPreviewKeyEvent` 处理键盘。

## 鼠标/滚轮翻页

- 点击画面左半 → 上一页；
- 点击右半 → 下一页；
- 滚轮向下 → 下一页，向上 → 上一页（250ms 防抖）；
- 翻页后自动把键盘焦点还给阅读器。

验证：

```
index=3
滚轮向下 -> reader page 4 decoded=true
点击右半 -> reader page 5 decoded=true
```

## 连续滚动模式

- 顶部按钮 `连续` / `单页` 切换，快捷键 `C`；
- 连续模式用 `LazyColumn` 纵向排列全部页面；
- 页面位图由 ViewModel 的 `SnapshotStateMap` 持有，滚动/重排不会取消解码；
- 可见页触发 `ensureReaderPage`，最多保留 12 页，超出按距离逐出；
- 滚动位置实时写入 `reader_progress_<gid>`；
- 打开时按保存位置滚动（首次会预取 0/1 两页，因为列表初始在顶部）。

验证：

```
reader opened: pages=22, index=10
continuous page 0/1/10/11 loaded=true
滚动后 reader_progress_4406285: 10 -> 11
```

## 已知限制

1. **仅本地**：未下载的画廊不能在线阅读；
2. **仅单页**：还没有连续滚动/双页；
3. **无缩放/平移/全屏/亮度**；
4. 页码按“已存在的图片文件”排序，缺页时显示的是列表位置，不是原始页号；
5. 进度存在桌面设置里，暂未写回 `.ehviewer` 与 Android 互通；
6. 解码是整图，超大原图内存占用较高（缓存 3 页）；
7. 鼠标左右点击翻页还没做。

## 下一步

1. 鼠标点击/滚轮翻页；
2. 连续滚动模式；
3. 缩放/平移/全屏；
4. 在线阅读（复用 SpiderQueen 取页）；
5. 进度写回 `.ehviewer`。
