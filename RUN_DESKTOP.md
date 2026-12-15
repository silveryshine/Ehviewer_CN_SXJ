# 如何试用当前桌面版

本机已经具备便携 JDK 21 与 Gradle 9.6，不需要 Android SDK。

## 方式一：双击 / 一键启动（推荐）

在仓库根目录双击：

```
run-desktop.cmd
```

命令窗口会**立即关闭**，应用在后台启动（首次编译约十几秒后出现窗口）。

日志在：

```
%TEMP%\ehviewer-desktop\out.log
%TEMP%\ehviewer-desktop\err.log
```

如果需要前台调试（窗口一直挂着、方便看报错），用：

```powershell
.\run-desktop.ps1
```

脚本会自动使用：

- JDK：`%LOCALAPPDATA%\ehviewer-build\jdk21\jdk-21.0.13.1+2`
- Gradle：`%LOCALAPPDATA%\ehviewer-build\gradle\gradle-9.6.0\bin\gradle.bat`

如果你的路径不同，先设置环境变量 `EHV_JDK_HOME` / `EHV_GRADLE_BIN`。

第一次启动会编译 core/desktop（约十几秒到一分钟），之后窗口打开。

## 双击后没有窗口？

`run-desktop.cmd` 会立即关闭命令窗口，应用在后台启动。如果约 1 分钟后仍没有 `EhViewer Desktop` 窗口：

1. 查看日志：

```powershell
Get-Content "$env:TEMP\ehviewer-desktop\err.log" -Tail 50
Get-Content "$env:TEMP\ehviewer-desktop\out.log" -Tail 50
```

2. 或者前台运行，让错误直接显示：

```powershell
cd C:\AsD\github_repos\Ehviewer_CN_SXJ
.\run-desktop.ps1
```

## 方式二：手动命令

```powershell
cd C:\AsD\github_repos\Ehviewer_CN_SXJ
$env:JAVA_HOME = 'C:\Users\silver\AppData\Local\ehviewer-build\jdk21\jdk-21.0.13.1+2'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
& 'C:\Users\silver\AppData\Local\ehviewer-build\gradle\gradle-9.6.0\bin\gradle.bat' :desktop:run --configure-on-demand
```

`--configure-on-demand` 是为了跳过 Android 模块的配置（本机没有 Android SDK）。

## 登录 / Cookie

当前 UI 还没有登录页，桌面版直接读取本地 Cookie：

```
%APPDATA%\EhViewer\cookies.db
```

之前的联调已经写入过 Cookie，正常应该能直接看到登录态（收藏、里站等）。

如果需要重新写入 Cookie：

```powershell
cd C:\AsD\github_repos\Ehviewer_CN_SXJ
$env:JAVA_HOME = 'C:\Users\silver\AppData\Local\ehviewer-build\jdk21\jdk-21.0.13.1+2'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$env:EHV_COOKIE = 'ipb_member_id=...; ipb_pass_hash=...; igneous=...'
& 'C:\Users\silver\AppData\Local\ehviewer-build\gradle\gradle-9.6.0\bin\gradle.bat' :desktop:spikeCli --args="--save-cookie" --configure-on-demand
```

> `--save-cookie` 只写入 Cookie 并退出，不会请求站点。

## 当前能体验什么

- 侧栏：首页 / 热门 / 收藏 / 历史 / 下载 / 设置
- 首页/热门列表、封面缩略图、搜索框
- “加载更多”分页
- 点击画廊进入详情：标题、页数、上传者、评分、收藏/评论数、标签
- 收藏：云端（需登录）与本地（导入的数据）
- 历史：打开详情后自动记录，可清空
- 下载：详情页点“下载”入队；下载页可看进度、暂停/继续/删除
- 阅读：已下载画廊可点“阅读”，支持键盘翻页、滑杆和进度记忆
- 关闭窗口会隐藏到托盘并继续下载；托盘菜单可显示主窗口或退出
- 设置：站点、主题、下载目录、Cookie 状态、Android 数据导入
- 加载中/错误提示

暂不可用：

- 阅读器（按钮禁用）
- 真正的下载引擎（下载页只展示记录）
- 登录界面、标签翻译、过滤/黑名单 UI

## 数据位置

| 内容 | 路径 |
|---|---|
| 设置 | `%APPDATA%\EhViewer\settings.properties` |
| Cookie | `%APPDATA%\EhViewer\cookies.db` |
| 本地库（下载/收藏/历史等） | `%APPDATA%\EhViewer\ehviewer.db` |
| 导入备份 | `%APPDATA%\EhViewer\ehviewer-backup-*.db` |
| 默认下载目录 | `%USERPROFILE%\EhViewer\download`（尚未启用） |

## 注意事项

1. **网络**：程序自动使用 Windows 系统代理（当前是 `127.0.0.1:7897`）。若代理关闭，仍可直连尝试。
2. **限流**：e-hentai 对高频请求会临时封 IP；试用时不要连续狂点“刷新”。
3. **关闭**：直接关窗口，或终端里 Ctrl+C。
4. **打包成 exe**：`gradle :desktop:createDistributable` 会下载 WiX/构建运行时，较慢且当前网络下可能卡住；试用阶段建议直接用上面的运行方式。
