# Phase 5：下载队列排序 + 全局限速

日期：2026-12-17

## 队列排序

`DownloadEngine` 队列新增：

- `getQueueOrder()`；
- `moveUp(gid)`；
- `moveDown(gid)`；
- `moveToTop(gid)`；
- `moveToBottom(gid)`。

实现：

- 基于现有 `LinkedBlockingDeque<Long>`；
- 调整队列后把等待任务的 `queueOrder` 写回 `DownloadInfo`；
- `resumePending()` 按 `queueOrder` 再按 `time` 恢复等待任务顺序，重启后顺序保留；
- 正在下载的任务不在等待队列中，不能移动；
- 监听器通知 UI 刷新。

下载页：

- 等待任务显示“队列 #N”；
- 提供“置顶 / 上移 / 下移 / 置底”按钮。

## 全局限速

新增 `CoreSettings`：

- `KEY_DOWNLOAD_SPEED_LIMIT`；
- 单位字节/秒，`0` 表示不限速；
- `getDownloadSpeedLimit/setDownloadSpeedLimit`。

新增 core `DownloadRateLimiter`：

- 进程级固定窗口限速；
- 页面图片与归档下载共用；
- 限速值实时读取设置。

接入位置：

1. `OkHttpPageFetcher.fetchImage`：
   - 图片流按 16KB 块读取；
   - 每块进入限速器。
2. 归档下载循环：
   - 每读取一块调用限速器。

设置页新增：

- 不限 / 128KB/s / 256KB/s / 512KB/s / 1024KB/s / 2048KB/s。

## 验证

- 新增 `DownloadEngineTest.reordersWaitingQueue`：
  - 阻塞首个任务后入队第二/第三；
  - 验证置顶、下移、置底后的队列顺序。
- 新增 `DownloadRateLimiterTest`：
  - 限速设置读回；
  - 超过限速时产生延迟。
- core **64** / desktop **20** 测试通过。

## 已知限制

1. 限速是近似固定窗口，不保证精确平滑；
2. 归档下载任务尚未纳入 DownloadEngine 队列，排序只针对逐页下载；
3. 同一时间仍只下载一个画廊；
4. 没有下载并发数设置；
5. 队列位置持久化只在重启恢复时生效，任务完成后重新入队会得到新顺序；
6. 界面按钮不根据当前首尾禁用，点“上移”在首位时无效。
