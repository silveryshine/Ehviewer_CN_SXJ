# Phase 6：Windows 打包发布

日期：2026-12-17

## 结论

已生成可直接分发的 Windows x64 便携包：

```
desktop\build\distributions\EhViewer-0.2.0-windows-x64.zip
desktop\build\distributions\EhViewer-0.2.0-windows-x64.zip.sha256
```

便携包结构：

```
EhViewer-0.2.0-windows-x64\
  EhViewer.exe
  app\          （应用 JAR）
  runtime\      （裁剪后的 JRE 21）
  WINDOWS_RELEASE.md
```

## 构建

```powershell
.\gradlew.bat :desktop:packageRelease --configure-on-demand --console=plain
```

`packageRelease`：

1. 运行 `:core:test` 和 `:desktop:test`；
2. 调用 Compose `createDistributable` 生成 app-image；
3. 生成便携 ZIP；
4. 生成 SHA-256 文件。

## 运行时

- Compose 自动生成运行时镜像；
- 额外模块：
  - `java.instrument`
  - `java.sql`
  - `jdk.unsupported`
- 已验证运行时包含：
  - `java.base`
  - `java.desktop`
  - `java.sql`
  - `java.instrument`
  - `jdk.unsupported`
  - `java.logging` 等。
- 便携包内置 JRE 21.0.13.1。

## WiX / MSI

- 默认不依赖 WiX；
- root build 在未传 `-PwithMsi` 时禁用 `downloadWix` 和 `unzipWix`；
- 仍创建 `build/wix311` 占位目录，满足 Compose 任务输入校验；
- 需要 MSI 时使用：

```powershell
.\gradlew.bat :desktop:packageMsi -PwithMsi --configure-on-demand --console=plain
```

并安装 WiX Toolset 3.x。

## 日志

- 启动时设置 slf4j-simple 输出到：
  `%APPDATA%\EhViewer\logs\ehviewer.log`
- 设置页新增“打开日志目录”。

## 更新检查

- 设置 → 关于 → 检查更新；
- 请求 GitHub Releases API：
  `silveryshine/Ehviewer_CN_SXJ` 最新 release；
- 比较 tag 版本；
- 发现新版本显示版本、发布页按钮和 notes；
- 不自动下载/安装。

## 验证

- 便携 ZIP 生成成功；
- SHA-256 与 `.sha256` 文件一致；
- ZIP 内含 `EhViewer.exe`、`runtime`、`app`、`WINDOWS_RELEASE.md`；
- 解压后用打包出的 JAR 集合 + JDK 21 启动，设置页和日志文件正常；
- 由于本机 Application Control 策略阻止直接运行未签名 `EhViewer.exe`，
  未能在当前环境直接验证 exe 启动；
- 打包运行时模块清单已确认包含 SQLite/Compose 所需模块；
- desktop 测试增加 `UpdateCheckerTest`。

## 已知限制

1. 当前环境无法直接运行打包 exe（系统策略阻止未签名程序）；
2. 没有 MSI 签名/安装测试；
3. 检查更新依赖 GitHub Releases API，且只提示、不自动安装；
4. 未做代码签名；
5. 未配置 CI 自动发布。
