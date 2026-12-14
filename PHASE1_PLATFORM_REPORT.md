# Phase 1 平台化底座报告（Settings / Cookie / Storage / HTTP）

> 阶段快照：本报告的测试数量为当时状态；后续新增仓储/导入/引擎测试，最新见 `PHASE1_REVIEW.md`。

日期：2026-12-14
对应方案：[DESKTOP_PORT_PLAN.md](DESKTOP_PORT_PLAN.md) 的 Phase 1“平台化底座”。

## 结论

**完成。** 桌面进程现在有一套可工作的平台层：

- core 设置门面 `CoreSettings` 支持 `KeyValueStore` 注入；
- Cookie 从“命令行手拼 header”升级为“SQLite 持久化 + OkHttp CookieJar 自动携带”；
- 文件访问、Skia 图片探测/解码、HTTP 客户端、调度器、日志/遥测完成装配；
- 桌面 CLI 已验证：写入 Cookie → 重启后无需再输入 → 登录态仍有效。

## 实现内容

### core

- `CoreSettings`：`fix_thumb_url`、`show_tag_translations`、`thumb_resolution`、`gallery_site` 四项设置，`init(KeyValueStore)` 后读写平台存储；未注入时使用进程内默认值（单元测试/CLI）。
- `OkHttpCookieJar`：把 `CookieStore` 桥接为 OkHttp `CookieJar`；保存 `Set-Cookie`，加载时按 host 组装；过期 Cookie 会被删除。

### desktop

- `PropertiesKeyValueStore`：`%APPDATA%\EhViewer\settings.properties`，每次写入落盘。
- `SqliteCookieStore`：`%APPDATA%\EhViewer\cookies.db`，表 `cookies(domain, name, value)`，按 domain 隔离，支持覆盖/删除/清空。
- `NioStorage` / `NioStorageRef`：`java.nio.file` 实现 `Storage`/`StorageRef`；默认下载目录 `%USERPROFILE%\EhViewer\download`。
- `DesktopHttpEngine`：OkHttp 3.14.7，接入 CookieJar、系统代理、Chrome UA、Accept-Language；图片客户端关闭重定向。
- `SkiaImageSupport`：用 `org.jetbrains.skia.Image` 做图片探测/解码（JPEG/PNG/WebP/GIF）。
- `DesktopPlatform`：聚合上述能力，提供 IO 线程池、调度器、日志 Notifier/Telemetry。
- `DesktopBootstrap`：解析 `%APPDATA%`/下载目录，初始化 `CoreSettings` 与 `AppContext`；启动时设置系统代理与 IPv4 优先。
- `SpikeCli`：改为走 `DesktopPlatform`，`--cookie`/`EHV_COOKIE` 写入 SQLite 后由 CookieJar 自动携带。

## 验证

| 验证 | 结果 |
|---|---|
| `:core:test` | 33 个测试通过（含 CookieJar/CoreSettings 新增用例） |
| `:desktop:test` | 4 个测试通过（Properties/SQLite） |
| CLI 带 Cookie | `[0/4] cookies saved to local store`，`loggedIn=true`，`accessible=true` |
| CLI 不带 Cookie | `[0/4] cookies from local store: true`，仍 `loggedIn=true`，`accessible=true` |
| 合并回归 | `BUILD SUCCESSFUL`，`EXIT=0` |

## 安全说明

- Cookie 仅存于 `%APPDATA%\EhViewer\cookies.db`（SQLite 明文），不在仓库内；测试用例使用占位 ID。
- 需要清除登录态时删除该文件即可；后续可接 Windows DPAPI 加密。
- 仓库已确认不包含真实 Cookie 值。

## 已知限制

1. Cookie 只保留 name/value，不保留 secure/httpOnly/expiry（E-Hentai 登录不依赖这些）。
2. `ImageDecoder` 只做字节解码，尚未接入图片缓存/缩略图管线。
3. 下载目录仍是构造时固定值，尚未接设置项动态切换。
4. Notifier 目前写日志，Windows 通知/托盘在 Phase 2。
5. 仓储（下载、历史、收藏、过滤、黑名单、标签缓存）尚未接口化。

## 下一步

1. 仓储接口 + 桌面 sqlite-jdbc 实现（先下载记录/标签/历史，再收藏/过滤/黑名单）。
2. `ListUrlBuilder`/`QuickSearch` 进 core，补 `GalleryListUrlParser`。
3. `EhEngine`/`EhClient` 去 `AsyncTask`/`Context`，桌面接入完整客户端。
4. 下载目录设置项接入 `Storage` 动态切换。
5. 进入 Compose 主窗口与列表/详情。
