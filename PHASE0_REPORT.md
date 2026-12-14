# Phase 0 执行报告（2026-12-14）

对应方案：[DESKTOP_PORT_PLAN.md](DESKTOP_PORT_PLAN.md) 的 M0。

## 结论

**技术路线可行，Go。** `:core` 已能在纯 JVM（无 Android SDK）下编译并跑通真实链路：

```
首页 HTML → 提取 /g/<gid>/<token> → api.php gdata → GalleryApiParser → 缩略图下载
```

输出示例（真实站点）：

```
[1/4] HTML: https://e-hentai.org/
      found gid=4403556 token=23a5b15d8f
[2/4] gdata
      title=[Pixiv] ... | 04 [AI Generated]
      category=1 pages=86
      uploader=wy174 rating=1.13
[3/4] thumbnail: https://ehgt.org/w/02/875/80994-754n8767.webp
      saved spike-output/4403556.jpg (13742 bytes)
[4/4] cookie check
      skipped (set EHV_COOKIE or --cookie)
SPIKE OK
```

## 环境

本机原本没有 JDK / Android SDK / Gradle 缓存，Phase 0 使用便携工具链：

| 工具 | 版本 | 位置 |
|---|---|---|
| Temurin JDK | 21.0.13.1 | `%LOCALAPPDATA%\ehviewer-build\jdk21` |
| Gradle | 9.6.0 | `%LOCALAPPDATA%\ehviewer-build\gradle\gradle-9.6.0` |
| 网络 | 系统代理 `127.0.0.1:7897` | JVM 通过 `java.net.useSystemProxies` 使用 |

> 官方 Gradle/Adoptium 下载源在本机超时，改用清华/腾讯镜像；仓库 `settings.gradle` 的仓库顺序已调整：阿里云镜像优先，官方仓库兜底。

## 代码变更

### 新增模块

- `:core`（`java-library`，Java 17 字节码）：零 `android.*`，依赖 OkHttp 3.14.7 / jsoup 1.15.4 / fastjson / org.json / slf4j / androidx.annotation。
- `:desktop`（Kotlin JVM + Compose Desktop 1.13.0 + Kotlin 2.2.10）：Compose 窗口骨架 + `spikeCli` JavaExec 任务。

### core 平台接口（骨架）

`core/src/main/java/com/hippo/ehviewer/core/`：

- `AppContext`：平台能力 + IO 执行器。
- `platform/`：`Platform`、`HttpEngine`、`CookieStore`、`KeyValueStore`、`Storage`、`StorageRef`、`ImageProbe`、`ImageDecoder`、`Notifier`、`Scheduler`、`Clock`、`Telemetry`。
- `text/Strings`、`util/Pair`、`codec/Base64Codec`。

### 纵向切片（从 app 复制并去 Android 化）

- `client/data/GalleryInfo.java`：移除 `Parcelable`、`DownloadInfo` 依赖，保留 fastjson 序列化。
- `client/parser/GalleryApiParser.java`、`ParserUtils.java`：原样迁移（仅依赖 shim）。
- `client/EhUtils.java`：core 最小版（分类映射；缩略图分辨率暂不读 Settings）。
- `lib/yorozuya/NumberUtils.java`、`StringUtils.java`：解析器所需最小实现。

### 测试

- `core/src/test/java/.../GalleryApiParserTest.java`：用 gdata 样例验证标题反转义、分类、页数、评分、语言推断。

## 验证结果

| 命令 | 结果 |
|---|---|
| `gradle :core:compileJava --configure-on-demand` | BUILD SUCCESSFUL |
| `gradle :core:test --configure-on-demand` | BUILD SUCCESSFUL |
| `gradle :desktop:compileKotlin --configure-on-demand` | BUILD SUCCESSFUL |
| `gradle :desktop:spikeCli` | `SPIKE OK` |
| 三者合并回归（test + compileKotlin + spikeCli） | `BUILD SUCCESSFUL in 14s`，`EXIT=0` |

## 已知缺口

1. **Cookie 登录未实测**：需要你的 `ipb_member_id` / `ipb_pass_hash` / `igneous`；CLI 已支持 `--cookie` 或 `EHV_COOKIE`，会请求 `favorites.php` 打印 HTTP 状态。
2. **Android 构建未验证**：本机没有 Android SDK；`:app` 未编译。下一步装 SDK 或接入 CI 后再跑 `:app:assembleDebug`。
3. **只迁移了纵向切片**：`client/parser`、`client/data` 全量迁移与 App 切换推迟到 Phase 1（原因：`Parcelable` + greenDAO 耦合）。
4. **控制台中文乱码**：Windows 控制台 GBK 与 UTF-8 输出不一致，仅影响显示，不影响解析。
5. **Compose 窗口未做人工视觉验证**：仅编译通过；Phase 0 可用 `gradle :desktop:run` 在本机打开窗口确认。

## 下一步（Phase 1 起点）

- 安装 Android SDK（platform 35 + build-tools），恢复 `:app:assembleDebug` 基线。
- `client/data` 去 `Parcelable`，Android 侧改用 `GlobalStuff` 句柄传参。
- `Settings`/`CookieStore` 接口化；`AsyncTask/Handler` → `TaskRunner/Scheduler`。
- 仓储接口 + 桌面 sqlite-jdbc 实现；导入 `eh.export.db`。
- 全量迁移 `client/parser`，跑通现有解析测试（19 个）。
