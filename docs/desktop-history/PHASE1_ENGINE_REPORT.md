# Phase 1 核心客户端迁移报告（EhEngine / EhClient）

日期：2026-12-14
对应方案：Phase 1 的 `EhEngine` / `EhClient` 迁移。

## 结论

**完成。** `EhEngine`、`EhClient`、`EhRequest`、`EhRequestBuilder`、`ChromeRequestBuilder` 已进入 core，Android 的 `AsyncTask` / `Context` / `EhApplication` 依赖全部去掉；剩余两个 parser（`EhHomeParser`、`MyTagLitParser`）也一并迁入。

- parser 迁移进度 **25/25**；
- core 42 个测试通过、desktop 11 个测试通过；
- CLI 用 core 客户端真实请求画廊详情成功（标题/页数/上传者/评分/标签全部解析）。

## 迁移内容

### EhClient

- 用 `AppContext.get().io()`（Executor）替代 `AsyncTask`；
- `Task` 实现 `Runnable`，保留 `setCall` / `stop` / 取消语义；
- 回调在 IO 线程触发（桌面 UI 需要切换到 UI 线程，Phase 3 处理）；
- 网络客户端来自 `Platform.http()`，Cookie 由 OkHttp CookieJar 携带；
- 移除 `EhApplication`、`Analytics`、`SimpleHandler`、`Context`。

### EhEngine

- 请求构造改用 core `EhRequestBuilder` / `ChromeRequestBuilder`；
- 异常处理保留：sadpanda、kokomade、ParseException、HTTP ≥ 400；
- 平台文案/资源替换：
  - `GetText`/`R.string` → 固定英文；
  - `Settings` → `CoreSettings`；
  - `AppConfig.saveParseErrorBody` → `CoreSettings.onParseError`；
  - `EhApplication.showEventPane` → `CoreSettings.showEventPane` 钩子；
  - `AssertUtils` / `FileUtils` → JDK 检查与 `Files.copy`。
- `EhFilter` 改为仓储驱动（`FilterRepository`），不再依赖 `EhDB`。

### 支撑类

- 新增 core：`EhConfig`（分类位 + clone）、`StatusCodeException`、`EhFilter`、`HomeDetail`、`UserTag`/`UserTagList`/`TagPushParam`。
- `hHomeParser`、`MyTagLitParser` 迁入 core。
- `DesktopBootstrap` 现在会：
  - `CoreSettings.setLogin(cookies 非空)`；
  - `EhEngine.initialize()`（初始化过滤器）；
  - `AppContext.init(...)`。

## 验证

### 真实请求

CLI 新增引擎入口：

```bash
gradle :desktop:spikeCli --args="--detail-gid 4404342 --detail-token bc6b926900 --detail-wait 40"
```

输出：

```
[engine] getGalleryDetail 4404342/bc6b926900
[engine] title=[Pixiv] yanje (17707045) 2026.12.14
[engine] pages=447 uploader=... rating=4.36 tags=6
```

### 测试

| 任务 | 结果 |
|---|---|
| `:core:test` | 42 个通过 |
| `:desktop:test` | 11 个通过 |
| `:desktop:spikeCli` 详情 | 成功 |

## 同时修复的问题

原 `GalleryDetailParser` 用旧文案判断“Offensive For Everyone”警告页：

```
(And if you choose to ignore this warning, you lose all rights to complain about it in the future.)
```

实际页面已改为不带 “in the future” 的版本，导致警告页被误判为普通解析失败（Parse error）。现已改为匹配：

```
This gallery has been flagged as
```

## 已知限制

1. **回调线程**：`Callback` 在 IO 线程执行，桌面 UI 接入时需要 `SwingUtilities.invokeLater` / Compose 主线程调度。
2. **EhConfig 是最小版**：只保留分类位与 clone；uconfig（图源、H@H、尺寸等）尚未迁移。
3. **图片搜索/归档下载**仍用 `java.io.File` 参数，桌面文件选择/临时目录接线在 Phase 2/3。
4. **登录**：Cookie 已验证可驱动详情/收藏，但 `METHOD_SIGN_IN`（表单登录）未单独实测。
5. **事件栏**：`CoreSettings.showEventPane` 默认无消费者，桌面 UI 后续接。

## 下一步

1. **Compose 主窗口**：先做列表/详情/搜索，数据直接走 `EhClient` + `ListUrlBuilder`。
2. 下载引擎（`DownloadEngine`/`SpiderQueen`）消费 `DownloadRepository` 与 `Storage`。
3. `EhConfig` 补 uconfig 字段；图片搜索/归档文件路径接平台 `Storage`。
4. 回调线程适配 Compose 主线程。
