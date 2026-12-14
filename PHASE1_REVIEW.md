# Phase 1 回顾与查漏补缺

日期：2026-12-14
范围：Phase 1（内核抽取 / 平台底座 / 仓储 / 导入 / 核心客户端）。

## 一、完成度总览

| 项目 | 状态 | 说明 |
|---|---|---|
| `:core` / `:desktop` 模块 | ✅ | 纯 JVM core + Compose Desktop 壳 |
| 数据模型去 `Parcelable` | ✅ | core 侧 18 个模型 |
| parser 全量迁移 | ✅ | **25/25**（含 `EhHomeParser`、`MyTagLitParser`） |
| `EhEngine`/`EhClient` | ✅ | 去 `Context`/`AsyncTask`/`EhApplication` |
| `ListUrlBuilder`/`QuickSearch` | ✅ | 含 URL 解析、QUICK_SEARCH 导入 |
| Settings/Cookie/Storage/HTTP | ✅ | `CoreSettings` + `KeyValueStore`、SQLite Cookie、NIO、OkHttp |
| 仓储接口 + 桌面 SQLite | ✅ | 下载/历史/过滤/黑名单/收藏/书签/标签/快捷搜索 |
| Android 导出库导入 | ✅ | 10 张表、桌面优先/文件优先、备份+事务 |
| 真实链路验证 | ✅ | 首页→gdata→图片、详情页 447P、登录/exhentai |
| 测试 | ✅ | core **42**、desktop **11** |

## 二、本轮审计后修补的缺口

1. **设置持久化不完整**
   `show_gallery_pages`、`save_parse_error_body` 之前只存在内存里；现已接入 `KeyValueStore`，重启后保留，并补了测试。

2. **`EhEngine.sEhFilter` 可能 NPE**
   未调用 `initialize()` 时 `sEhFilter` 为 null；新增懒初始化 `filter()`，所有调用点改为惰性获取。

3. **Offensive 警告页误判**
   原判定文案带 “in the future”，实际页面已改；改为匹配 `This gallery has been flagged as`，并补 `GalleryDetailParserTest`。

4. **QUICK_SEARCH 导入冲突映射未更新**
   导入过程中新增的快捷搜索未回填到内存 map，重复行可能重复插入；已回填。

5. **历史报告计数过期**
   `PHASE1_REPORT`（22/29）与 `PHASE1_PLATFORM_REPORT`（33/4）加了“阶段快照”说明，避免误导。

## 三、仍未完成 / 已知限制

### 阻塞后续 UI 的

| # | 缺口 | 影响 | 计划 |
|---|---|---|---|
| 1 | 回调在 IO 线程 | Compose/UI 需自行切主线程 | Phase 3 接入时统一封装 |
| 2 | `EhConfig` 仅最小版 | uconfig（图源/尺寸/H@H）未迁移 | 设置页做全时补 |
| 3 | `EhUrlOpener` 未下沉 | 外部链接/剪贴板路由只有解析器 | Compose 入口时补 |
| 4 | `HomeDetail`/`UserTag` API 简化 | UI 需按 core 签名重新接入 | Phase 3 |
| 5 | 图片搜索/归档下载仍用 `File` | 与 `Storage` 未接线 | Phase 2 |

### 工程/质量类

| # | 缺口 | 说明 |
|---|---|---|
| 6 | `EhApplication` 拆分未完成 | core 有 `AppContext`，但 Android 侧全局状态未迁移（按约定不动 Android） |
| 7 | CI 未配置 | 只有本地 `:core:test` / `:desktop:test`；计划加 GitHub Actions |
| 8 | `Handler` → `Scheduler` 未做 | SpiderQueen/DownloadManager 在 Phase 2 |
| 9 | 桌面库无 schema 版本/迁移 | JSON data 列；后续加版本号 |
| 10 | Cookie 明文存储 | 后续可接 DPAPI |
| 11 | 设置无监听器 | Compose 设置页需要时再加 |
| 12 | `EhFilter` 单例缓存 | 导入过滤规则后需重启或显式 reload |

## 四、建议顺序

1. **Compose 主窗口**（列表/详情/搜索）：先把 `EhClient` 回调切主线程封装好。
2. 下载引擎（`SpiderQueen`/`DownloadManager`）接 `DownloadRepository` + `Storage` + `Scheduler`。
3. `EhConfig` 补 uconfig；`EhUrlOpener` 下沉；`EhTagDatabase`/标签翻译迁入。
4. CI（core/desktop 测试）与桌面库 schema 版本。

## 五、结论

Phase 1 的主线目标已经达成：**桌面端已具备独立于 Android 的业务内核**，可以开始做 UI。剩余项都是 Phase 2/3 的功能或工程化工作，不构成内核阻塞。
