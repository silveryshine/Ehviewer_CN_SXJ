# EhViewer Windows 桌面版技术方案（方案 B）

- 状态：v7.9（修复数据目录下载路径、默认标签、完成时间、暂停异常、缺页补全、异步扫描、单实例提示）
- 日期：2026-12-14
- 适用仓库：`Ehviewer_CN_SXJ`
- 选定路线：**复用 JVM 业务内核 + Compose Desktop 重写桌面 UI**（方案 B）

已确认的边界条件：

| # | 决策 | 对方案的影响 |
|---|---|---|
| 1 | 目标平台仅 **Windows 11 x64（26H2）** | 不再兼容 Win10；CI 与手测以该版本为准；不为其写兼容分支 |
| 2 | 首期只做 Windows；Linux 以后可能加 | core 保持平台无关；UI 用 Compose Desktop（本身支持 Linux）；Windows 专有逻辑只放 `:desktop` |
| 3 | **个人自用，不分发** | 不需要代码签名/商店/SmartScreen 治理；GPLv3 的分发义务暂不触发；崩溃上报默认本地 |
| 4 | 接受 **Cookie 粘贴**作为登录兜底 | MVP 不依赖内嵌浏览器 |
| 5 | 导入 Android 数据 | 支持导入 `eh.export.db`；下载目录与 Android 共用；设置项不自动导入 |
| 6 | **首期不做 JCEF** | 登录只有 Cookie + 表单两条路径；JCEF 进二期 backlog |
| 7 | 导入冲突**以桌面为准** | 导入对话框可提供“以文件为准”的高级选项，但默认不选 |
| 8 | 关闭窗口**继续后台下载** | 托盘常驻，托盘菜单“退出”才真正结束进程 |
| 9 | 种子下载**放二期** | 首期不做 `DownloadTorrentManager` 的桌面化 |
| 10 | 首期**仅中文界面** | 不迁移 10 语言资源；转换脚本进二期 |
| 11 | 默认下载目录 `%USERPROFILE%\EhViewer\download`，**可配置** | 设置中可选任意可写路径，立即生效，与 Android 目录结构保持一致 |

---

## 0. 摘要（TL;DR）

- 把 `client / parser / data / spider / download / gallery / tag / update` 等业务逻辑抽成 **`:core` 纯 JVM 模块**，Android 与 Windows 共用同一份实现。
- Windows 端新建 **`:desktop`** 模块，用 Compose Desktop（Skia）重写界面与阅读器；登录用「Cookie 粘贴 + 表单」，首期不引入内嵌浏览器。
- Android 端 `:app` 继续保留现有 View/Scene/GL 实现，只把业务代码改为依赖 `:core`；通过平台适配器实现存储、设置、通知、图片解码等差异。
- 数据层不强行复用 greenDAO（其 `Database` 接口绑定 Android），改为 **`:core` 定义仓储接口 + 两端各自实现**，**schema 与字段名保持一致**，并支持导入 Android 导出的 `eh.export.db`。
- **范围已冻结**：首期仅中文、无 JCEF、无种子、单窗口、便携运行；种子/JCEF/多语言/Linux 均进二期。
- 交付节奏：先 2 周技术验证（spike），再做内核抽取，然后 UI 与阅读器推进；单人全职约 **21 周（≈5 个月）**，两人并行约 **13–15 周**。
- 主要风险：Cookie 登录在 Cloudflare 场景下的可用性、阅读器性能、core 边界被 Android 类型污染。**M0 不通过则不进入 Phase 1。**

---

## 1. 目标与非目标

### 1.1 目标

1. Windows 11 x64 原生应用（非模拟器、非套壳浏览器），个人自用，便携目录双击即可运行。
2. 功能覆盖：浏览/搜索/多标签筛选、详情、收藏/订阅、历史、下载管理（含标签/批量/暂停续传）、在线与本地阅读、归档下载与导入、标签翻译、过滤/屏蔽、设置、Android 数据导入。
3. 与 Android 版**共享业务内核**：站点改版、图床失效、pToken/509 等修复只改一处。
4. 架构上保留扩展能力：Linux 版、或把 core 暴露为本地服务（方案 D）时不重写内核。

### 1.2 非目标（首期明确不做，见 10.2 二期 backlog）

- 不兼容 Windows 10；不做多版本兼容矩阵。
- 不移植 Android UI、Scene 框架、`glview/glgallery` 阅读器代码（只参考交互与协议）。
- 不移植 NDK 图像解码（`libjpeg-turbo/libwebp/giflib/libpng`），桌面统一走 Skia 解码。
- 不复刻 Android 专有行为：SAF 文件授权、`FLAG_SECURE`、生物识别、MIUI 优化、系统下载器、前台服务通知。
- 不做 Microsoft Store、代码签名、遥测上报；不做安装器升级链（首期手动替换）。
- 不做 JCEF 网页登录、种子下载、多语言、多窗口/标签页、应用锁。
- 不追求与 Android 版逐像素一致，桌面交互按键鼠习惯重新设计。

---

## 2. 总体架构

### 2.1 分层

```
┌──────────────────────── Windows 桌面（:desktop） ────────────────────────┐
│  Compose UI  │  阅读器(Skia)  │  托盘/通知  │  Cookie 登录 │  设置/导入   │
└───────────────┬──────────────────────────────────────────────────────────┘
                │ 同进程直接方法调用（无 IPC）
┌───────────────▼────────────── :core（纯 JVM，零 android.*）──────────────┐
│ EhClient / EhEngine / parser │ SpiderQueen / 下载引擎 │ 仓储接口 / 标签库  │
│ 数据模型（POJO）              │ 归档/本地库抽象        │ 更新检查 / 迁移    │
└───────────────┬──────────────────────────────────────────────────────────┘
                │ Platform Ports（Http / Storage / Settings / Image / Notify / Clock）
     ┌──────────┴────────────┐
┌────▼──────────┐      ┌──────▼───────────┐
│ Windows 适配器 │      │ Android 适配器     │
│ JDBC/Path     │      │ SQLite/UniFile/View│
└───────────────┘      └───────────────────┘
```

### 2.2 模块划分

| Gradle 模块 | 类型 | 内容 | 依赖 |
|---|---|---|---|
| `:core` | `java-library` | 网络、解析、数据模型、下载/抓取状态机、仓储接口、标签库、更新检查、平台接口 | OkHttp、jsoup、slf4j；**禁止** Android、greenDAO、Compose |
| `:desktop` | Compose Desktop 应用 | UI、阅读器、托盘、JDBC 仓储、Windows 适配器、打包 | `:core`、Compose、sqlite-jdbc、sevenzipjbinding |
| `:app`（现有） | Android 应用 | View/Scene/GL 阅读器、Android 适配器、greenDAO 仓储、Service | `:core` |
| `:daogenerator` | 保持现状 | Android 端 DAO 生成 | 仅 Android 侧使用 |

`settings.gradle` 目标形态：

```groovy
include ':app', ':desktop', ':core', ':daogenerator'
```

> 说明：不重命名现有 `:app`，避免一次性大改；`core` 用 `git mv` 迁移源码并保留包名（`com.hippo.ehviewer.client.*` 等不变），降低 diff 与 review 成本。

### 2.3 复用矩阵（与 `app/src/main/java` 对应）

| 现有内容 | 去留 | 说明 |
|---|---|---|
| `ehviewer/client/**`（除 `EhCookieStore`、`EhHosts` 的存储部分） | **迁入 core** | 仅需替换 `TextUtils/Log/Pair/Base64/AsyncTask` |
| `client/parser/**` | **迁入 core，原样保留** | 现有解析测试一并迁移 |
| `client/data/**` | **迁入 core** | 去掉 `Parcelable`，改为普通类 |
| `client/exception/**` | **迁入 core** | 无改动 |
| `spider/**` | **迁入 core 后重构** | 替换 `Context/Handler/Looper/UniFile/BitmapFactory/MimeTypeMap` |
| `download/**`（Manager/Archiver） | **迁入 core 后重构** | 抽出 `DownloadEngine`；`Service` 留在 Android |
| `download/DownloadTorrentManager.kt` | **首期不动** | 种子下载放二期 |
| `gallery/**` | 部分迁入 core | `EhGalleryProvider`/`ComicInfoParser` 可复用；`Dir/Archive` 走存储与归档抽象 |
| `client/wifi/**` | 迁入 core（低成本） | 纯 Socket + 帧协议，可顺带支持 Windows ↔ Android 迁移 |
| `dao/**`、`EhDB` | **留在 `:app`** | greenDAO 3 的 `Database` 绑定 Android Cursor，桌面不复用 |
| `Settings` | 拆为 `core` 的门面 + 平台 `KeyValueStore` | 保持现有 key 名称 |
| `EhApplication` | 拆为 core 的 `AppContext` + 平台服务 | Android 侧保留薄壳 |
| `ui/**`、`widget/**`、`com.hippo.scene`、`lib/glview`、`lib/glgallery` | **桌面不使用** | Compose + Skia 重写 |
| `com.hippo.lib.image`、`Native`、`cpp/**` | 桌面不使用 | Skia 解码 + 7-Zip 绑定替代 |
| `Analytics`（Firebase） | 替换 | core 定义 `Telemetry`；桌面默认本地日志，不上报 |

---

## 3. 核心设计

### 3.1 硬约束（决定 core 能写什么）

`:core` 同时被 **Android minSdk 23** 与 **JVM 21** 消费，因此只能使用两者交集：

- **禁止**：`java.nio.file.*`（API 26）、`java.util.Base64`（26）、`java.time.*`（26，且当前未启用 desugaring）、`CompletableFuture`/`Optional`/`Stream`（24）、`android.*`、`greenDAO`、Compose。
- 文件、Base64、时间、调度、日志全部走接口或自带实现（见 3.2）。
- 线程模型用 `Executor + 回调/Cancellable`，不依赖 `Looper`、`AsyncTask`。
- 字节码目标与现状一致（Java 21），但 API 使用面按上述交集控制；CI 加“禁用 API”检查（如 `jdeps`/自定义 lint 规则/`forbidden-apis`）。
- 虽然桌面只跑 Win11，**这条约束不能放松**：core 一旦用了桌面专属 API，Android 端就编译不过，共享内核的前提随之消失。

### 3.2 平台抽象接口（core 只依赖这些）

| 接口 | 职责 | Android 实现 | Windows 实现 |
|---|---|---|---|
| `HttpEngine` | OkHttpClient 构造、代理、DNS、CookieJar 装配 | 现有 `EhApplication.getOkHttpClient` | 系统代理 + 可选 DoH/Hosts |
| `CookieStore` | `ipb_member_id`/`ipb_pass_hash`/`igneous` 读写 | 现有 SQLite | sqlite-jdbc |
| `KeyValueStore` | 设置项读写、监听 | `SharedPreferences` | JSON 文件（`%APPDATA%`） |
| `Storage` / `StorageRef` | 目录/文件/流/存在性/大小/移动 | `UniFile` | `java.nio.file` |
| `ImageProbe` | 只读图片宽高/格式（原 `BitmapFactory.inJustDecodeBounds`） | `BitmapFactory` | Skia/ImageIO |
| `ImageDecoder` | 解码为可绘制对象 | `Bitmap/Drawable` | `org.jetbrains.skia.Image` |
| `Repository*` | 下载/历史/收藏/过滤/快搜/标签缓存/书签/标签组 | greenDAO | sqlite-jdbc |
| `Notifier` / `ProgressSink` | 下载进度、完成、错误提示 | Notification | 托盘 + Toast/Windows 通知 |
| `Scheduler` | 延迟/周期任务 | Handler | ScheduledExecutor |
| `Clock` | 当前时间/系统时钟 | `System.currentTimeMillis` | 同 |
| `Telemetry` | 崩溃/统计 | Firebase（可选） | 本地日志（默认） |
| `LoginStrategy` | 表单/Cookie 登录 | 现有实现 | Cookie + 表单 |
| `ArchiveReader` | zip/7z/rar 读取与解压 | A7Zip | sevenzipjbinding |

`Platform` 聚合入口（示意）：

```java
public interface Platform {
    HttpEngine http();
    CookieStore cookies();
    KeyValueStore settings();
    Storage storage();
    ImageProbe imageProbe();
    ImageDecoder imageDecoder();
    Repositories repos();
    Notifier notifier();
    Scheduler scheduler();
    Telemetry telemetry();
}
```

### 3.3 网络层

- 保留 `EhEngine` 的全部请求/异常归一化逻辑（509、sadpanda、pToken、H@H），仅替换工具类：
  - `android.text.TextUtils` → `core/text/Strings`
  - `android.util.Pair` → `core/util/Pair`
  - `android.util.Log` → `org.slf4j.Logger`
  - `android.util.Base64` → `core/codec/Base64Codec`（Android 适配器内部用 `android.util.Base64`）
- **OkHttp 暂留 3.14.7**（同时满足 Android 23 与 JVM），升级到 4.x/5.x 作为独立任务，避免与抽取同时进行。
- `EhRequestBuilder` 的 `android.net.Uri` 改为 `HttpUrl.Builder`/`java.net.URI`。
- 桌面端默认**不启用**域名前置/自签信任回退；保留“系统代理 + 可选 DoH + Hosts 覆盖”，把 `EhX509TrustManager` 仅留在 Android 侧。
- Cookie 与网页登录的同步：首期不做网页登录，Cookie 仅由用户粘贴/表单登录产生。

### 3.4 登录（首期：Cookie + 表单，不做 JCEF）

| 优先级 | 方式 | 实现 | 备注 |
|---|---|---|---|
| P0 | **Cookie 粘贴** | 复用 `CookieSignInScene` 的解析逻辑：从 Edge/Chrome 复制 `ipb_member_id`、`ipb_pass_hash`、`igneous`，写三域 | 个人自用最省事；**MVP 主路径** |
| P1 | 表单登录 | 复用 `EhEngine.signIn` + `SignInParser` | 无 Cloudflare 拦截时可用 |
| — | 网页登录 | JCEF | **首期不做**（已确认）；进二期 backlog，仅当 Cookie/表单都不可用时再评估 |

- `LoginStrategy` 在 core 定义，具体实现按平台装配；桌面 UI 只依赖接口。
- 桌面提供“从剪贴板识别 Cookie”的快捷入口，做格式校验与错误提示。
- Cookie 本地存储、不上传；失效时给出“重新粘贴”的引导。

### 3.5 存储与数据

**目录约定**

```
%APPDATA%\EhViewer\           配置、数据库、日志
%LOCALAPPDATA%\EhViewer\cache 缩略图、spider info 缓存
<下载目录>\<gid-title>\%08d.jpg
                              .ehviewer  (文本头 + 每页 pToken)
```

- 默认下载目录：`%USERPROFILE%\EhViewer\download`。
- **可配置（已确认）**：设置中可选择任意可写路径（含其他盘符、网络盘），选择后立即生效；切换时仅改路径，不做自动搬迁。
- 下载目录布局与 Android 完全一致，`.ehviewer` 格式不变 → 两端可共享同一份下载库（云盘/局域网同步）。
- 缩略图缓存改为“按 URI 哈希”的磁盘缓存，语义对齐现有 Conaco。

**设置**

- 保持 `Settings.java` 的 key 名不变，core 定义 `Settings` 门面 + `KeyValueStore`。
- Android 的 `SharedPreferences` 无法直接导入；桌面使用默认值 + 首次启动引导（下载目录、站点）。
- 桌面设置项与 Android 六组（EH/阅读/下载/隐私/高级/关于）对应；复杂项（代理、Hosts、UConfig）保留，界面可简化为文本/JSON 编辑。
- 首期仅中文文案。

**数据库**

- `:core` 定义仓储接口；桌面用 **sqlite-jdbc** 实现，表名/列名与 `dao/` 一致（`DOWNLOADS`、`DOWNLOAD_LABELS`、`DOWNLOAD_DIRNAME`、`HISTORY`、`QUICK_SEARCH`、`FILTER`、`Black_List`、`BOOKMARKS`、`LOCAL_FAVORITES`、`Gallery_Tags`）。
- **Android 数据导入流程**：
  1. Android 端：设置 → 高级 → 导出数据，得到 `EhViewer/data/<时间>.db`（即 `eh.export.db`）；
  2. 把文件拷到 Windows；
  3. 桌面端“导入”选择该文件 → 校验表结构与版本 → 复制到临时库；
  4. 按主键合并：`DOWNLOADS` 以 gid 去重、`BOOKMARKS` 以书签页去重；**冲突默认以桌面现有记录为准（已确认）**，导入对话框保留“以文件为准”的高级选项（默认不选）；
  5. 导入前自动备份当前库，失败可回滚。
- 不追求与 Android 双向同步；以“导入一次 + 下载目录共享”为主。

### 3.6 下载与后台

- 从 `DownloadManager` 抽出平台无关的 **`DownloadEngine`**：等待队列、标签、速度统计、暂停/继续、事件回调。
- `SpiderQueen` 保留核心逻辑（pToken、重试、换源、509、跳转劫持检测），平台化改造点：
  - `Handler/Looper` → `Scheduler`
  - `BitmapFactory` → `ImageProbe`
  - `UniFile` → `Storage`
  - `MimeTypeMap` → `MimeTypes`
  - `Context` → `AppContext`
- Android：`DownloadService` 作为 `DownloadEngine` 的适配器（前台服务/通知/WakeLock 保持不变）。
- Windows：后台线程 + 托盘 + 任务栏进度 + 系统通知。
  - **关闭主窗口继续后台下载（已确认）**；托盘菜单“退出”才真正结束进程。
  - 退出时若有未完成任务，提示“继续后台/取消任务/直接退出”。
- 归档下载（`ArchiverDownloader`）复用到 core；解压改 `ArchiveReader`（Windows：sevenzipjbinding，支持 7z/rar/zip）。
- 种子下载（`DownloadTorrentManager`）**首期不桌面化**，进二期。
- 不做 Range 断点续传的改造（保持与 Android 一致：跳过已存在文件 + 重试），避免行为分叉。

### 3.7 阅读器

- 技术栈：Compose Desktop + Skia；解码 `Image.makeFromEncoded`（JPEG/PNG/WebP/GIF），大图按视口分块绘制，避免整图缩放模糊与内存峰值。
- 首期模式：单页、连续滚动、双页（宽屏）、RTL/LTR；后续加缩放/平移/自动翻页/双页封面偏移。
- 交互映射：滚轮/PageUp/PageDown/方向键/空格翻页，`+/-` 缩放，`F` 全屏，`Esc` 退出，进度条可拖动。
- 进度持久化：写回 `.ehviewer` 的 `startPage`（现有 `SpiderQueen.putStartPage` 语义），与 Android 互通。
- 预加载：当前页 ±2 页；内存预算默认 1GB，超限触发 LRU 回收。
- 阅读器是**最大 UI 工作量**，先做“能读”，再做“读得爽”；性能验收单独立项。

### 3.8 UI 结构（Compose）

```
主窗口
├─ 侧栏：主页 / 订阅 / 热门 / Top 榜 / 收藏 / 历史 / 下载 / 设置
├─ 顶部：搜索框、站点切换、账户/配额、刷新
├─ 内容：画廊网格（LazyVerticalGrid，自适应列数）
└─ 详情页：信息、标签（含翻译）、评分、评论、预览、归档、收藏
```

- 用 `sealed interface Route` + 自定义返回栈替代 `com.hippo.scene`；窗口尺寸变化时保留导航状态。
- 列表分页沿用现有“URL builder + 下一页”模型，不引入 AndroidX Paging。
- 组件从零实现（不使用 Android 的 `EasyRecyclerView`），但视觉/交互对齐现有体验。
- 设置页用 Compose 表单，复用 key 名与默认值。
- 首期单窗口；详情页不展示种子入口（二期）。

### 3.9 国际化

- **首期仅中文界面（已确认）**；字符串集中到资源文件，Key 语义与 Android `strings.xml` 对齐，便于二期直接转换。
- 二期用一次性 Gradle 转换脚本把 10 个 `values-*/strings.xml` 转为 Compose Resources；Android 侧不改动。

### 3.10 更新、崩溃、日志

- 更新：复用现有 `update.json`（`R.array.update_metadata` 中的 GitHub 地址）做“检查并提示”；**个人自用不做静默安装**，提供下载链接/下载到本地后手动替换。
- 打包：`jpackage` 生成 app-image（便携目录）；MSI 可选，不做签名。
- 崩溃：本地日志（滚动文件）默认开启；无遥测、无 Firebase。
- 日志：slf4j + 文件 appender，路径 `%APPDATA%\EhViewer\logs`，提供“打开日志目录”入口。

---

## 4. 与 Android 版共存

1. **依赖方向**：`app → core`、`desktop → core`，core 不反向依赖任何平台。
2. **包名不变**：迁移只改模块归属，不改包名，减少 diff；`git mv` 保留历史。
3. **CI 双构建**：`app:assembleDebug` + `core:test` + `desktop:createDistributable`；任何一个失败都阻止合并。
4. **核心代码单点维护**：解析/下载/仓储接口改动必须同时通过两端测试；UI 层允许分叉。
5. **数据互通**：
   - 下载目录（含 `.ehviewer`）双向可读；
   - Android 导出的 `eh.export.db` 可在桌面导入（冲突默认以桌面为准，见 3.5）；
   - 设置项不自动导入；
   - 不支持在线同步服务。
6. **行为差异登记**：桌面不做 Android 专有功能，在设置页明确标注（如“防截屏”“图案锁”在桌面不可用）。

---

## 5. 分阶段计划

### 5.1 里程碑总览

| 里程碑 | 阶段 | 周期（单人） | 交付 | 退出标准（DoD） |
|---|---|---|---|---|
| M0 | 骨架与 spike | 2 周 | 模块骨架、平台接口、CLI 验证 | CLI 完成“Cookie 登录 → 列表 → 详情 → 下载 1 张图”；core 无 android 依赖 |
| M1 | 内核抽取 | 4 周 | core 迁移完成、仓储接口、JDBC/Android 双实现 | `core:test` 全绿；`app:assembleDebug` 通过；Android 功能不回归 |
| M2 | 下载与存储 | 3 周 | DownloadEngine、SpiderQueen 平台化、归档、托盘后台 | 桌面端完整下载一个画廊、暂停/继续、关闭窗口继续下载、可被 Android 读取 |
| M3 | 浏览 UI | 4 周 | Compose 壳、列表/详情/搜索/收藏/历史/设置 | 不依赖 CLI 完成浏览、搜索、收藏、打开详情 |
| M4 | 阅读器 | 5 周 | 单页/连续/双页、缩放、快捷键、进度 | 打开 300+ 页画廊，翻页流畅，进度与 Android 互通 |
| M5 | 周边功能 | 2 周 | Cookie/表单登录界面、评论/评分、标签选择器、数据导入 | 登录可用；Android 数据导入成功；冲突按桌面优先 |
| M6 | 打包收尾 | 1 周 | app-image、快捷方式、日志、使用说明 | 双击可运行；便携目录可复制到其他 Win11 机器 |

合计：**21 周**（单人全职，不含法务、设计）。
两人并行（core/下载 与 UI/阅读器 拆分）约 **13–15 周**。
JCEF、种子、多语言、Linux 均不在首期（见 10.2）。

### 5.2 阶段任务明细

**Phase 0 — 骨架与 spike（2 周，进行中）**

- [x] 新建 `:core`、`:desktop` 模块；Gradle/Compose/JDK 配置。
- [x] 平台接口与 `AppContext` 雏形；`Strings/Pair/Base64Codec` shim。
- [x] 纵向切片：`GalleryInfo`（去 Parcelable/DAO）+ `GalleryApiParser` + `ParserUtils` + `EhUtils` 迁入 core，单测通过。
- [x] CLI：首页 HTML → 提取 `/g/gid/token` → `gdata` 解析 → 缩略图保存（`SPIKE OK`）。
- [x] 目标机 Win11（26H2）上 JDK 21 / Gradle 9.6 / Compose 1.13 / Skia 编译通过。
- [x] Cookie 登录路径：`favorites.php` 返回 `loggedIn=true`；`exhentai.org` 返回 `accessible=true`（Cookie 仅经环境变量传入）。
- [x] 结论评审：**Go**（详见 `PHASE0_REPORT.md`）。

> 范围调整（2026-12-14）：数据类与 `Parcelable`、`DownloadInfo`（greenDAO）耦合，整包迁移会让 Android 端无法编译。Phase 0 改为先做**纵向切片**验证网络/解析/图片链路；`client/parser/data` 的全量迁移与 App 切换放到 Phase 1，与去 Parcelable 改造一起做。
> 环境说明：本机原本无 JDK/Android SDK。已用便携 JDK 21（`%LOCALAPPDATA%\ehviewer-build\jdk21`）与本地 Gradle 9.6 完成 core/desktop 构建；Android SDK 尚未安装，因此 `:app` 构建未在 Phase 0 验证。

**Phase 1 — 内核抽取（4 周，进行中）**

> 2026-12-14 进展：25/25 parser、18 个数据模型、8 个异常类已迁入 core；`EhEngine`/`EhClient` 已完成去 Android 化；core 40 个测试全绿（详见 `PHASE1_REPORT.md`、`PHASE1_ENGINE_REPORT.md`）。
> 同日平台底座：`CoreSettings` 接 `KeyValueStore`，SQLite Cookie + OkHttp CookieJar，NIO Storage、Skia 图片、HTTP/调度/日志装配完成；CLI 已验证 Cookie 持久化后仍保持登录（详见 `PHASE1_PLATFORM_REPORT.md`）。

- [x] `Settings` 门面 + `KeyValueStore`；`CookieStore` 接口化。
- [x] Windows 平台实现：Properties 设置、SQLite Cookie、NIO Storage、Skia 图片、OkHttp 装配。
- [ ] `EhApplication` 拆分：网络/缓存/全局对象注册表下沉 core。
- [x] 数据模型去 `Parcelable`（core 侧完成；Android 侧未改，按约定不处理）。
- [x] `client/parser` 全量迁移（25/25）。
- [x] `EhEngine` / `EhClient` 去 `Context`/`AsyncTask`，桌面走 `AppContext.io()` 与平台 HTTP。
- [x] `ListUrlBuilder` / `GalleryListUrlParser` / `QuickSearch` 迁入 core，补 QUICK_SEARCH 导入。
- [x] 现有解析测试迁入 core（去 Robolectric，42 个通过）。
- [x] Phase 1 回顾与查漏补缺（设置持久化、过滤器懒初始化、Offensive 判定、QuickSearch 映射；见 `PHASE1_REVIEW.md`）。
- [ ] `Handler` → `Scheduler`（SpiderQueen/下载器，Phase 2）。
- [x] 仓储接口 + 桌面 SQLite 实现（第一版：实体 JSON data 列；Android 侧适配与 DB 导入待做）。
- [x] Android 导出 DB 导入器核心逻辑（10 张表、桌面优先/文件优先、备份与事务）。
- [ ] CI：core 测试 + Android 构建。

**Phase 2 — 下载与存储（3 周）**

- [ ] `DownloadEngine` 抽取；标签/队列/速度/暂停。
- [x] `SpiderInfo` / `SpiderDen` 存储层平台化（Storage + `.ehviewer` 文本格式）。
- [x] CBOR 头兼容（只读 gid/token，见 `PHASE2_SPIDER_CBOR_REPORT.md`）。
- [x] `SpiderQueen` 下载路径：pToken/页 URL/509/换源/并发/`.ehviewer`（3 线程，真实两页验证）。
- [x] `DownloadEngine` 基础版：队列/暂停/继续/删除/进度写库/下载页联动。
- [x] 托盘 + 关窗继续下载（进程级 `DesktopDownloads`）。
- [x] 修复下载失败：MPV `eeenope` + 新版详情页预览解析（详情分页兜底 pToken）。
- [x] 下载页分组/封面/筛选/排序/批量/进度/打开目录。
- [x] 下载原图优先 + 设置开关 + 已完成记录“重下”。
- [ ] 全局限速、队列排序、标签 UI、归档下载。
- [ ] `ArchiverDownloader` + `ArchiveReader`（sevenzipjbinding）。
- [x] 桌面托盘、后台下载、关闭窗口策略（继续下载，托盘退出结束）。
- [ ] 下载目录选择与即时生效；默认 `%USERPROFILE%\EhViewer\download`。
- [ ] 下载目录布局与 `.ehviewer` 往返测试（Android 写 → 桌面读，反之亦然）。
- [ ] WiFi 迁移协议迁入 core（低成本，可延后到 M5）。

**Phase 3 — 浏览 UI（4 周，进行中）**

- [x] 主窗口/侧栏/搜索框/路由（站点切换待做）。
- [x] 画廊网格（分页、缩略图、占位/错误态）。
- [x] 详情页基础信息（标签/评分/预览/归档/收藏动作待做）。
- [x] 收藏页（云端/本地只读）与设置页（站点/主题/下载目录/账号/导入）；云收藏真实加载 50 条。
- [x] 历史页（详情自动写入、清空、真实数据验证）与下载页（仓储记录、详情/删除、空态）。
- [ ] 下载引擎接入后替换下载页的“仅展示”状态（Phase 2）。
- [ ] 键盘与 DPI 适配；窗口状态持久化。

**Phase 4 — 阅读器（5 周，进行中）**

- [x] 本地阅读：单页 + 连续滚动、键盘/鼠标/滚轮、进度记忆。
- [x] 缩放/平移、全屏、适应模式（Fit/适宽/适高/原始）。
- [x] 双页 + 阅读方向（单页/双页/连续；LTR/RTL）。
- [x] 在线阅读（复用 SpiderQueen；本地缺页在线补）。
- [x] 阅读失败重试、进度写回 `.ehviewer`（与 Android 互通）。
- [x] 在线阅读磁盘缓存（独立目录、1GB、下载复用）。
- [x] 连续滚动占位/跳页/滚动条/降采样/并发限制。
- [x] ZIP 归档阅读（不解压，随机读取条目）。
- [x] E-Hentai 归档下载（原档/重采样；解压为普通目录，标签 Archiver）。
- [x] ZIP/7z 归档阅读（纯 Java，无需原生库）。
- [x] 下载页/本地库分离，独立 `LibraryItem` 仓储。
- [x] Android `eh.export.db` 导出（schema v8）。
- [x] 本地库重下、批量重下/批量移出库。
- [x] 归档下载暂停/续传/取消、空间检查、下载页进度、立即入库、失败清理。
- [ ] 库标签/批量删除文件、归档加密/目录面板。
- [ ] 在线阅读（SpiderQueen 取页）。
- [ ] 进度写回 `.ehviewer` 与 Android 互通。
- [ ] 性能基准：300 页画廊、4K 屏、内存上限 1.5GB。

**Phase 5 — 周边功能（2 周）**

- [x] Cookie 粘贴登录界面（剪贴板、三域写入、校验）与表单登录。
- [x] 详情页云端/本地收藏、1–5 星评分。
- [x] 收藏分类/备注对话框、评论发表与展示、高级搜索/快捷搜索、过滤器/黑名单管理。
- [x] EhTagDatabase 迁入 core、标签翻译下载/SHA1 校验、搜索框标签自动补全。
- [x] 详情页标签中文翻译、TagSelector 标签选择器。
- [x] 收藏页分类 Tab、条目收藏管理（分类/备注/取消）。
- [x] 下载队列排序（持久化顺序）与全局限速。
- [x] 本地库画廊标签缓存（gallery_tags）与标签搜索/补全。
- [x] 下载标签管理（创建/改名/删除/选择/任务与库改标签、筛选）。
- [x] 评论编辑/投票/加载更多（服务端无删除接口，删除为本地隐藏）。
- [x] 订阅/Watched 标签管理、订阅画廊浏览与加载更多。
- [x] 双页阅读器缩放/平移/适应模式。
- [x] 本地库批量删除文件、移出库可选同时删除文件。
- [x] Windows 便携包（app-image + ZIP + SHA256）、日志文件、检查更新。
- [x] UI 主题/侧栏/搜索栏/画廊卡片/设置分组美化（贴近 Android 青绿风格）。
- [x] 隐藏系统白色标题栏，改为自绘标题栏（拖动/最小化/最大化/关闭）。
- [x] 本地库离线详情页、卡片点击进入详情、在线详情入口、远程探测异步化。
- [x] 数据目录切换保持旧下载目录并确认；完成时间；暂停异常；按页缺页补全；单实例三态提示。
- [ ] 归档加密、Android 对齐。
- [ ] 数据导入向导（选择 `eh.export.db`、预览、合并、回滚；默认桌面优先）。
- [ ] 设置页补全（下载目录选择、代理/Hosts 简版）。

**Phase 6 — 打包收尾（1 周）**

- [ ] `jpackage` app-image + jlink 裁剪；快捷方式与便携目录。
- [ ] 手动更新提示（读取 `update.json`，打开下载页）。
- [ ] 崩溃日志与日志目录入口。
- [ ] 使用说明（安装、导入数据、Cookie 登录、常见问题）。

### 5.3 人力与并行建议

| 角色 | 建议配置 | 负责 |
|---|---|---|
| 内核/网络/下载 | 1 人（熟悉该仓库） | Phase 0–2、5 的下载相关 |
| UI/阅读器 | 1 人（Compose 经验） | Phase 3–4 |
| 发布/收尾 | 兼任 | Phase 6 |

单人：严格按 M0→M6 串行，M0 不通过则停止投入。
双人：M1 与 M3 可部分并行（UI 先用 mock 数据）。

---

## 6. 风险与对策

| # | 风险 | 概率 | 影响 | 对策 |
|---|---|---|---|---|
| 1 | Cookie 失效 / Cloudflare 拦截，登录不可用 | 中 | 中 | 剪贴板导入 + 错误提示；表单登录备用；JCEF 进二期 backlog，不在首期承诺 |
| 2 | 阅读器性能不达标（大图/高分屏） | 中 | 中 | Skia 分块 + 按需解码；先功能后优化；设性能基准与回退（缩小解码） |
| 3 | core 泄漏 Android 依赖 | 高 | 高 | 编译期检查（禁止 `android.*`）、CI 双构建、代码评审清单 |
| 4 | 数据导入表结构不兼容 | 中 | 中 | schema 冻结 + 导入向导 + 备份回滚；导入前做表/列校验 |
| 5 | Win11 26H2 运行时差异（JDK/Compose/Skia） | 低 | 中 | Phase 0 在目标机验证；锁定 JDK 与 Compose 版本；不追新 |
| 6 | 双端功能漂移 | 中 | 高 | core 单点维护；双端 CI；差异登记表 |
| 7 | 后台下载与托盘常驻的稳定性 | 中 | 中 | 退出流程显式化；下载队列持久化；异常退出后恢复 |
| 8 | JVM 启动慢/体积大 | 中 | 低 | jlink 裁剪、AppCDS、延迟加载 |
| 9 | greenDAO 无法复用导致返工 | 中 | 中 | Phase 1 先做仓储接口与 JDBC 实现，Android 侧薄适配；不强行复用 DAO |

> 个人自用意味着可以放弃：代码签名、商店合规、遥测、安装器升级链、部分 Android 专有功能；但**不能放弃 core 边界与数据兼容**，否则未来加 Linux 或换 UI 会重新付出代价。

---

## 7. 测试策略

| 层级 | 内容 | 工具 |
|---|---|---|
| 单元测试 | 解析器（现有 19 个测试迁入 core）、URL builder、SpiderInfo、`.ehviewer`、仓储 | JUnit + 现有 fixture |
| 契约测试 | Android 与桌面仓储实现跑同一套用例（相同 schema） | JUnit 参数化 |
| 集成测试 | 本地 HTTP 服务器回放列表/详情/图片/归档 | OkHttp MockWebServer |
| 下载测试 | 暂停/续传/换源/509/重试 | MockWebServer + 临时目录 |
| 导入测试 | `eh.export.db` 表校验、去重、冲突策略、回滚 | 样本 DB fixture |
| UI 测试 | 关键路径（搜索→详情→下载→阅读） | Compose UI Test（可选） |
| 冒烟 | Win11 26H2 上启动、登录、下载、关闭窗口继续下载、阅读、导入 | 手动脚本 |
| 兼容矩阵 | 目标机（26H2）、100%/150%/200% DPI、双屏 | 手动 |

---

## 8. 打包与发布（个人自用）

- **构建**：`./gradlew :desktop:createDistributable`（`jpackage` app-image），产物为可直接运行的目录。
- **运行时**：`jlink` 裁剪（`java.base/java.desktop/java.logging/java.prefs/jdk.unsupported/jdk.crypto.ec` 等），目标 80–150MB。
- **分发**：本机使用，复制目录即可；可选生成 MSI 方便安装，但**不做代码签名**，接受 SmartScreen 提示。
- **更新**：启动时读取 `update.json` 提示新版本，打开浏览器下载，手动替换 app-image；不做静默升级。
- **文件关联**：可选（`.zip/.rar/.7z`），通过注册表/安装器设置；不做默认关联强制。
- **数据位置**：配置/数据库/日志在 `%APPDATA%`，缓存 `%LOCALAPPDATA%`，下载目录默认 `%USERPROFILE%\EhViewer\download` 且可在设置中修改；删除 app-image 不影响数据。

---

## 9. 许可与合规

- 仓库根目录 [LICENSE](LICENSE) 为 **GPL-3.0**；**个人自用、不分发**时，源码公开义务不触发，但仍保留 LICENSE/NOTICE 与原始版权声明，避免将来分发时遗忘。
- 若未来分发（哪怕免费）：需按 GPLv3 提供对应源码与许可声明；闭源商业分发不适用本方案，需 clean-room 重写（方案 C）。
- 应用仅作为客户端访问第三方站点，需在关于页声明与站点无隶属关系；个人使用仍需遵守站点服务条款。
- Cookie 属于个人凭据：仅存本地数据库，不做任何上传；无遥测、无 Firebase。
- 第三方依赖许可：OkHttp（Apache-2.0）、jsoup（MIT）、greenDAO（Apache-2.0）、sevenzipjbinding（7-Zip 许可，需核查）、Compose（Apache-2.0）。

---

## 10. 决策记录

### 10.1 已确认（2026-12-14，v1.0 冻结）

| # | 决策 |
|---|---|
| 1 | 目标平台：Windows 11 x64（26H2） |
| 2 | 首期仅 Windows；Linux 以后再说，架构保留 |
| 3 | 个人自用，不分发 |
| 4 | Cookie 粘贴作为登录主路径/兜底 |
| 5 | 导入 Android 数据（`eh.export.db`） |
| 6 | 首期不做 JCEF |
| 7 | 导入冲突以桌面为准 |
| 8 | 关闭窗口继续后台下载 |
| 9 | 种子下载放二期 |
| 10 | 首期仅中文界面 |
| 11 | 默认下载目录 `%USERPROFILE%\EhViewer\download`，可配置 |

### 10.2 二期 backlog（首期明确不做）

| # | 事项 | 触发条件 / 备注 |
|---|---|---|
| 1 | 种子下载 | 首期不做；`DownloadTorrentManager.kt` 可参考，届时桌面化 |
| 2 | JCEF 网页登录 | 仅当 Cookie/表单都不可用时评估（+2–3 周、+150MB） |
| 3 | 多语言（10 语言） | UI 稳定后做；转换脚本一次性生成 Compose Resources |
| 4 | Linux 版 | core 已平台无关，仅需新增 UI 目标与打包 |
| 5 | MSI/签名/商店 | 个人自用不需要；若未来分发再评估（含 GPLv3 义务） |
| 6 | 应用锁（PIN） | 桌面安全需求出现时再做 |
| 7 | 多窗口/标签页 | 首期单窗口；阅读器独立窗口可作为二期增强 |
| 8 | 域名前置/自签信任回退 | 首期仅保留系统代理 + 可选 DoH/Hosts |

---

## 11. 附录：文件映射速查

| 现有路径 | 目标 | 备注 |
|---|---|---|
| `app/src/main/java/com/hippo/ehviewer/client/EhEngine.java` | `core/.../client/EhEngine.java` | 换 shim |
| `.../client/parser/*` | `core/.../client/parser/*` | 原样 |
| `.../client/data/*` | `core/.../client/data/*` | 去 Parcelable |
| `.../client/EhCookieStore.java` | `core/.../client/cookie/CookieStoreImpl` | 拆接口与实现 |
| `.../spider/SpiderQueen.java` | `core/.../spider/SpiderQueen.java` | 平台化 |
| `.../download/DownloadManager.java` | `core/.../download/DownloadEngine.java` | 抽引擎 |
| `.../download/DownloadService.kt` | 保持 `:app` | Android 适配器 |
| `.../download/DownloadTorrentManager.kt` | 保持 `:app` | 二期再桌面化 |
| `.../gallery/EhGalleryProvider.java` | `core/.../gallery/...` | 可复用 |
| `.../gallery/A7ZipArchive.java` | `core/.../archive/ArchiveReader` 接口 | 桌面实现 |
| `.../dao/**`、`EhDB.java` | 保持 `:app` | 仓储接口在 core |
| `.../Settings.java` | `core/.../Settings` + 平台 KV | key 不变 |
| `.../client/wifi/**` | `core/.../wifi/**` | Socket 可复用 |
| `.../ui/**`、`.../widget/**` | 不复用 | Compose 重写 |
| `app/src/main/cpp/**` | 不复用 | Skia 解码 + 7-Zip 绑定替代 |
| `app/src/main/res/values-*/strings.xml` | 二期转换脚本 → Compose Resources | 首期仅中文，保留原文件 |

---

## 12. 结论

方案 B 的落地关键是**先做内核边界，再做 UI**：只要 `:core` 真正做到零 Android 依赖，Windows 端就只是“另一个前端”，未来加 Linux 或升级为本地服务（方案 D）都不需要重写业务逻辑。反之，如果为了赶进度让 core 泄漏 Android 类型，后续每一步都会重新付“变更放大”的代价——这是本方案最需要守住的一条纪律。

首期范围已冻结：**Win11 单平台、中文单语言、Cookie/表单登录、无 JCEF、无种子、单窗口、便携运行**。个人自用可以砍掉分发相关的全部工作，把预算集中在**下载可靠性**与**阅读器体验**这两件每天都会用到的事情上。
