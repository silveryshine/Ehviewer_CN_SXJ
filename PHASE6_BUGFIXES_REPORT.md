# Phase 6：问题修复（数据目录/标签/完成时间/暂停/缺页/扫描/单实例）

日期：2026-12-21

## 1. 切换数据目录时保持旧下载目录

- 切换数据目录时，把当前实际使用的下载目录写入目标数据目录的 `settings.properties` 的 `download_location`；
- 即使用户之前没有显式设置下载目录，也会把旧默认下载目录写入，避免旧下载全部变成缺页；
- 设置页选择数据目录后弹出确认框：
  - 新的应用数据目录；
  - 当前下载目录；
  - 若目标目录原有不同的下载目录，也会显示提醒；
  - 默认按钮“保持当前下载目录”；
  - 可选“选择新的下载目录…”；
  - 取消则不执行切换。
- 目标已有 `ehviewer.db` 时只覆盖其 `download_location`，保留其它目标设置和数据库内容。

## 2. 默认标签保持 `null`

- `completeLibraryDownloads` 与 `redownloadLibraryItemsReverse` 不再使用 `item.label ?: "default"`；
- 直接传 `item.label`，默认标签保持 `null`；
- 历史 `"default"` 标签不做自动迁移/合并，按用户决策只修新代码；
- 下载行状态摘要也统一显示“默认”。

## 3. 完成时间

- `DownloadInfo` 新增桌面端字段 `finishTime`（`long`，0 表示未知/未完成）；
- 入队、继续、重跑任务开始时重置为 0；
- 只有真正进入 `STATE_FINISH` 时写入当前时间；
- 失败/0 页/暂停任务保持 0；
- “近期完成（最近 24 小时）”只显示 `finishTime > 0` 且最近 24 小时完成的任务，按 `finishTime` 倒序；
- 旧记录没有完成时间，按方案 A 视为未知，不伪造完成时间，不再进入“近期完成”，但本地库和下载记录仍保留；
- 完成任务行显示“完成于 …”。

## 4. 暂停异常回写

- `DownloadEngine` 异常路径改为：
  - `paused` → `STATE_PAUSED`
  - 否则 `stop` → `STATE_WAIT`
  - 否则 → `STATE_FAILED`
- 暂停任务不会因取消/关闭异常被写成等待中并在下次启动自动恢复。

## 5. 补全下载按页处理缺页

- 新增 `LibraryLocalFiles` 纯逻辑：
  - 解析 `00000001.jpg` 等受支持页文件；
  - 计算 `0 until pages` 缺失页；
  - 页数未知的下载来源条目视为需要检查/补全；
- `scanLocalLibraryItem` 读取目录文件一次，计算：
  - 已有页号；
  - 缺失页；
  - 是否需要补全；
  - 图片模式（原图/1280px）；
- “需补全下载”现在包含部分缺页的条目，而不仅是没有图片或目录不存在的条目；
- `completeLibraryDownloads` 在入队前再次检查实际缺页：
  - 页面完整：跳过；
  - 部分缺页/全缺/页数未知：入队；
  - 下载引擎通过页面存在性跳过已有页，只下载缺失页，不删除/不覆盖已有图片；
  - 新下载页使用设置中的默认分辨率；
- 反向重下仍保持全量清除后按相反档位重下。

## 6. 本地库扫描优化

- 本地库加载分为两阶段：
  1. 只读数据库、标签、下载标签，立即显示首屏；
  2. 后台单次扫描下载目录并增量发布；
- 扫描在后台任务中执行：
  - 支持取消/代次校验；
  - 每 100ms 或每批更新一次进度；
  - UI 显示“正在检查本地文件：done / total”和进度条；
  - 完成时写回 `missingLocalIds`；
- 合并图片模式探测：
  - `libraryScanCache` 按 gid 保存指纹与结果；
  - 指纹由目录文件名、文件大小、总页数组成；
  - 目录未变化时复用缓存中的图片模式，避免重复读取图片头；
  - 目录变化或新条目自动重新探测；
- 下载完成后本地库重新加载会触发重扫并刷新缺页状态。

## 7. 单实例锁失败提示

- `DesktopSingleInstance.acquire()` 改为三态结果：
  - `ACQUIRED`
  - `ALREADY_RUNNING`
  - `LOCK_UNAVAILABLE`
- 已运行：保持原提示并退出；
- 锁不可用：
  - 弹出警告，显示原因和锁路径；
  - 默认按钮为“退出”；
  - 只有用户明确选择“仍然继续运行”才继续；
  - 继续时记录 warning 日志。

## 测试

新增/更新测试：

- `DownloadEngineTest`：
  - 完成时 `finishTime > 0`；
  - 失败/0 页任务 `finishTime == 0`；
  - `null` 标签保持默认标签；
- `DesktopDataDirectoryMigrationTest`：
  - 复制数据时写入旧下载目录；
  - 已有目标数据库时覆盖其旧 `download_location`；
  - 显式新下载目录被保存；
- `LibraryLocalFilesTest`：
  - 页文件解析；
  - 部分缺页检测；
  - 完整页面不需要补全；
  - 未知页数需要检查/补全；
  - 归档不参与缺页补全。

运行：

```powershell
.\gradlew.bat :core:test :desktop:test --configure-on-demand --console=plain
```

最终结果：core **71** / desktop **35** 测试通过；发布包 `packageRelease` 重新生成成功。
