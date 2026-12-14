# Phase 3 UI 报告（Compose 主窗口骨架）

日期：2026-12-14
对应方案：Phase 3 “浏览 UI” 的前半段。

## 结论

**主窗口骨架完成。** 桌面端现在有可运行的原生窗口：侧栏、搜索、画廊网格、缩略图、分页、详情页与错误态；数据直接走 core `EhClient`/`EhEngine`。

编译与启动均成功；**在线列表已回归通过**：首页加载 25 条、`next=true`。联调期间曾触发一次临时 IP 限流，已解除（见下文）。

## 实现内容

### 文件

- `desktop/src/main/kotlin/.../ui/MainViewModel.kt`：状态层、请求封装、路由。
- `desktop/src/main/kotlin/.../ui/App.kt`：Compose 界面。
- `desktop/src/main/kotlin/.../Main.kt`：窗口入口（1200×820）。

### 功能

- 侧栏：首页、热门、收藏、下载、设置（后三者占位）。
- 顶部搜索：关键词搜索（`ListUrlBuilder` 构造 URL）。
- 画廊网格：自适应列、封面缩略图、标题、页数/上传者。
- 分页：“加载更多”走 `GalleryListParser.Result.nextHref`。
- 详情页：标题、页数、上传者、评分、收藏数、评论数、标签组；返回按钮。
- 加载/错误态：失败时显示错误信息与重试。
- 缩略图：`OkHttp` 下载 + Skia 解码 + 内存缓存，带 Referer。

### 线程模型

`EhClient` 回调在 IO 线程触发；`MainViewModel` 用 `suspendCancellableCoroutine` 包装为挂起函数，再通过 `Dispatchers.Swing` 更新 Compose 状态，避免 UI 线程问题。

## 验证

| 项 | 结果 |
|---|---|
| `:desktop:compileKotlin` | BUILD SUCCESSFUL |
| 窗口启动 | 进程 `MainKt` 与窗口 `EhViewer Desktop` 存在 |
| 在线列表 | 首页 25 条、`next=true`，列表渲染链路通过 |
| `:core:test` | 43 个通过 |
| `:desktop:test` | 11 个通过 |

## 限流说明（重要）

联调期间对 e-hentai 的自动请求过多，站点返回：

```
This IP address has been temporarily banned due to an excessive request rate.
The ban expires in 23 hours and 53 minutes
```

- 这是**临时 IP 限流**，与代码/账号无关；
- 已于 21:11 探测解除，21:12 首页列表回归成功（25 条）；
- 仍建议避免高频自动请求；若再次触发，换网络出口（VPN/热点）或等待解封。

同时借此修了列表解析器的健壮性问题：

1. 页面没有 `itg` 容器时（封禁页/登录页等）不再 NPE，而是抛出带原始 body 的 `ParseException`；
2. `parse(String, mode)` 不再吞掉所有异常并返回空结果，失败会正常冒泡到 UI 错误态。

## 已知限制

1. 收藏/下载/设置仍是占位页；阅读/下载按钮禁用。
2. 没有登录 UI，依赖 `%APPDATA%\EhViewer\cookies.db` 中已有 Cookie。
3. 站点切换、标签选择器、过滤/黑名单 UI 未接。
4. 缩略图只有内存缓存，没有磁盘缓存。
5. 详情页标签未翻译；预览/评论/归档/收藏动作未接。
6. 错误态直接显示站点原文（封禁提示会原样出现）。

## 下一步

1. 分页/搜索/详情点击的真实回归（当前只验证了首页列表与 core 详情请求）；
2. 收藏页（`FavoritesParser` + 登录态）与设置页（下载目录/站点/主题）；
3. 下载引擎（Phase 2）与阅读器（Phase 4）。
