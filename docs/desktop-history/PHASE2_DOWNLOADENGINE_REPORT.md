# Phase 2 进展：DownloadEngine

日期：2026-12-15
范围：桌面下载队列 + 下载页联动。

## 结论

**基础版完成。** 新增 core `DownloadEngine`，并把下载页从“只展示记录”升级为可操作：

- 详情页“下载”按钮可入队；
- 下载页显示进度，支持暂停/继续/删除；
- 队列、状态、进度写入 `DownloadRepository`；
- 应用启动时自动恢复 `WAIT/DOWNLOAD` 记录。

测试：core **57**、desktop **11**，全部通过；下载页 UI 冒烟正常。

## 实现

### 队列

- 单 worker 串行处理画廊（避免同时开太多画廊）；
- 每个画廊内部由 `SpiderQueen` 用 3 个线程分页下载；
- `enqueue` 创建/更新 `DownloadInfo`，状态 `WAIT`；
- 正在下载的画廊重复入队会被忽略。

### 状态与进度

`DownloadInfo.state`：

- `WAIT`：排队/暂停；
- `DOWNLOAD`：下载中；
- `FINISH`：全部页码成功；
- `FAILED`：有页失败。

进度字段：

- `downloaded` / `finished` / `remaining` / `total`（页）；
- `speed`：页/秒（粗粒度）；
- 每 500ms 落库一次，避免每页写 SQLite。

### 暂停/继续

- 暂停：标记 `stop` 并 `SpiderQueen.cancel()`，状态回 `WAIT`；
- 继续：重新入队，`SpiderQueen.downloadAll` 会跳过已存在页面，实现断点续传；
- 删除：取消任务、删除记录（不删除已下载文件，避免误删）。

### UI

- 详情页按钮：`下载`；
- 下载页：
  - 状态、标签、`downloaded/total` 页；
  - `暂停` / `继续`；
  - `详情` / `删除`；
- `DownloadEngine.Listener` 触发 `refreshDownloads()`，页面不需要手动刷新。

## 验证

- 假请求端到端测试：2 页画廊入队 → 并发下载 → 状态 `FINISH`、`downloaded=2`、`remaining=0`；
- 下载页启动冒烟：`downloads loaded: 0 items`，引擎初始化正常。

## 已知限制

1. **关闭窗口即停止**：还没有托盘/后台常驻；
2. **无全局限速**，只有单画廊 3 并发；
3. **暂停是协作式取消**：正在写盘的页会完成后再停；
4. **进度是页级**，没有字节级进度/实时速度；
5. **没有队列排序/拖拽/标签筛选 UI**；
6. **不下载归档**，也没有 `archiveUri` 处理；
7. **删除只删记录**，下载文件保留。

## 下一步

1. 托盘 + 关闭窗口继续下载；
2. 全局限速、队列排序、标签 UI；
3. 归档下载/解压；
4. Phase 4 阅读器。
