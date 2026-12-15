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

## 修复：不同下载项串图

原因：

- 单页缓存 `readerCache` 只按**页码**索引，打开新画廊时没有清空；
- 连续模式位图虽然清了，但旧画廊的预加载任务仍可能异步回写；
- 多个画廊第 1 页都是 index 0，于是新画廊直接命中旧图。

修复：

- `openReader` / `closeReader` 同时清空单页缓存、连续位图、加载中集合；
- 增加 `readerGeneration`：打开/关闭阅读器时递增，所有异步解码写回前校验 generation，旧任务结果直接丢弃；
- 预加载同样带 generation 检查。

现在不同下载项之间不会复用彼此的图片。

## 缩放 / 平移 / 全屏 / 适应模式

- **适应模式**：顶部按钮或 `M` 循环：
  - 适应（Fit）
  - 适宽（FillWidth）
  - 适高（FillHeight）
  - 原始（1:1, None）
- **缩放**：`Ctrl + 滚轮` 在 1x–8x 之间缩放；
- **平移**：拖动画面平移，带边界钳制；
- **双击**：1x ↔ 2.5x；
- **全屏**：`F11` / `F` 或顶部“全屏”按钮，退出阅读器自动恢复窗口；
- 缩放/平移在切换页面、切换适应模式时重置；
- 连续滚动模式仍按宽度铺满，缩放/平移只作用于单页。

验证：

- artist 项 `gid=4406681` 正常读取 **37 页**（不再串图）；
- 全屏后窗口实测 `1920×1080`；
- `:desktop:compileKotlin` 通过。

## 双页 + 阅读方向

- 阅读模式改为三态，顶部按钮或 `C` 循环：
  - **单页**
  - **双页**
  - **连续**
- 双页模式：
  - 每屏两页，各占一半宽度；
  - `←/→` 每次前进/后退 2 页；
  - 缩放/平移暂不作用于双页。
- 阅读方向，顶部按钮或 `R` 切换：
  - `左→右`：左页为当前页，右页为下一页；
  - `右→左`：右页为当前页，左页为下一页（日漫）；
- 方向只影响双页排版；单页/连续不受影响；
- 进度仍记录当前锚点页。

验证：

```
reader opened: gid=4406681, pages=37
reader mode=DOUBLE, direction=RTL
continuous page 5/6 loaded=true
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
