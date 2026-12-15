# Phase 2 进展：Spider 存储层平台化

日期：2026-12-15
范围：`SpiderInfo` / `SpiderDen`（SpiderQueen 的底层存储与 `.ehviewer`）。

## 结论

**第一层完成。** 下载目录与 `.ehviewer` 读写已迁入 core，不再依赖 Android：

- `SpiderInfo`：`.ehviewer` 文本格式读写、header-only 读取、失败 pToken 过滤；
- `SpiderDen`：目录命名、图片文件查找、扩展名修正、Storage 适配；
- 新增 core 小工具：`SparseArray`、`IOUtils`、`EhUtils.getSuitableTitle`；
- core **49** 个测试通过（新增 6 个），desktop 11 个通过。

## 新增/迁移文件

| 文件 | 说明 |
|---|---|
| `core/.../spider/SpiderInfo.java` | `.ehviewer` 解析/写入，纯 JVM |
| `core/.../spider/SpiderDen.java` | 下载目录/图片文件/扩展名 |
| `core/.../core/util/SparseArray.java` | 最小 SparseArray |
| `core/.../com/hippo/lib/yorozuya/IOUtils.java` | readAsciiLine/copy/closeQuietly |
| `core/.../client/EhUtils.java` | 增加 `getSuitableTitle` |

## 与 Android 的兼容性

- `.ehviewer` 文本格式（`VERSION2`、startPage、gid、token、pages、pToken）保持一致；
- 失败 token 写为 `failed`，读取时跳过；
- 目录命名规则 `gid-title` 并用 `DownloadRepository` 持久化 dirname，避免每次重新推导；
- 文件名 `%08d.ext` 与 Android 一致。

## 尚未覆盖（下一步）

1. **CBOR 头部**：Android 端已有 `CborSpiderHeader`，core 目前只读文本格式；需要补 Java 版 CBOR 解析，才能读新版 Android 写出的 `.ehviewer`。
2. **阅读缓存**：`SpiderDen` 的 read cache（BeerBelly）未迁；当前只做下载目录。
3. **SpiderQueen 本体**：
   - 去掉 `Image` / `GalleryPageView` / `GalleryProvider` / `GalleryProvider2` 的阅读器耦合，改成“页字节流 + 回调”；
   - `Handler/Looper/AsyncTask/Process` → `Scheduler`/`Executor`；
   - `UniFile` → `Storage`；
   - `BitmapFactory`/`MimeTypeMap` → `ImageProbe`/`MimeTypes`；
   - `Settings/EhDB/Analytics` → `CoreSettings`/`DownloadRepository`/`Telemetry`；
   - 保留 509、重试、换源、pToken 状态机，补并发/重试测试。

## 命令

```powershell
gradle :core:test :desktop:test --configure-on-demand
```

## 结论

Spider 的“文件格式 + 目录布局”已经可以在桌面侧复用；接下来才是 `SpiderQueen` 的并发/取图核心。这样分层可以避免一次改动 2000+ 行时把下载状态机弄坏。
