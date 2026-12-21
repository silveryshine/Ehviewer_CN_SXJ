# EhViewer Desktop Windows 发布说明

## 版本

- 版本：0.2.0
- 平台：Windows 11 x64
- 运行环境：便携包自带 JRE，无需另装 Java

## 使用便携包

1. 解压 `EhViewer-0.2.0-windows-x64.zip`；
2. 运行目录中的 `EhViewer.exe`；
3. 首次使用在“设置 → 账号”中：
   - 表单登录，或
   - 粘贴 Cookie；
4. 退出：关闭窗口会隐藏到托盘并继续后台下载，需在托盘菜单选择“退出”。

## 数据位置

- 设置/数据库/Cookie：`%APPDATA%\EhViewer`
- 下载目录：`%USERPROFILE%\EhViewer\download`
- 标签翻译缓存：`%APPDATA%\EhViewer\tag-translations`
- 日志：`%APPDATA%\EhViewer\logs\ehviewer.log`

如果上述目录不可写，程序会自动回退到解压目录下的 `data`：

- 设置/数据库/Cookie：`data`
- 下载目录：`data\download`
- 日志：`data\logs\ehviewer.log`

设置页会显示当前实际使用的数据目录。

设置页提供“打开数据目录”和“打开日志目录”。

## 更改应用数据目录

在“设置 → 应用数据目录”中点击“更改应用数据目录”：

- 选择了已有 `ehviewer.db` 的目录：重启后直接使用该目录的数据，不覆盖数据库；
- 选择了空目录：会把当前数据库、Cookie、设置和标签翻译复制过去；
- 切换后会弹出确认框，默认**保持当前旧下载目录**，避免旧下载变成缺页；
- 也可以在确认框里选择新的下载目录；
- 设置完成后需要从托盘菜单“退出”程序，再重新启动才会生效。

也可以用下面的方式指定数据目录（优先级从高到低）：

1. 命令行：`EhViewer.exe --data-dir="D:\EhViewerData"`
2. 环境变量：`EHV_DATA_DIR=D:\EhViewerData`
3. 程序目录下的 `data-dir.txt`，内容为一行数据目录的绝对路径

数据目录需要有正常的创建、写入和删除文件权限；SQLite 写入时会在该目录创建并删除事务日志。

## 检查更新

“设置 → 关于 → 检查更新”会读取仓库的 GitHub Releases 最新发布：

`https://api.github.com/repos/silveryshine/Ehviewer_CN_SXJ/releases/latest`

发现新版本后显示版本号和发布页按钮；只做检查，不会自动下载或替换文件。
需要在 GitHub 上发布 Release（tag 使用 `v0.2.1` 这类格式）才能被检测到。

## 主要功能

- 首页/热门/搜索/高级搜索/快捷搜索
- 收藏分类与收藏管理
- 订阅（Watched 标签与订阅画廊）
- 下载队列、排序、全局限速、下载标签
- 本地库、批量操作、画廊标签搜索
- 本地/在线/双页/连续阅读，双页缩放平移
- ZIP/7z 本地归档阅读
- E-Hentai 归档下载（原档/重采样，暂停/续传）
- 评论展示/发表/编辑/投票
- Android `eh.export.db` 导入与导出

## 构建

在仓库根目录执行：

```powershell
.\gradlew.bat :desktop:packageRelease --configure-on-demand --console=plain
```

产物：

```
desktop\build\distributions\EhViewer-0.2.0-windows-x64.zip
desktop\build\distributions\EhViewer-0.2.0-windows-x64.zip.sha256
```

`packageRelease` 会先运行 desktop 测试，再调用 Compose `createDistributable`，
最后生成便携 ZIP 和 SHA-256 校验文件。

## MSI

当前默认只生成便携 ZIP，不依赖 WiX。若需要 MSI：

```powershell
.\gradlew.bat :desktop:packageMsi -PwithMsi --configure-on-demand --console=plain
```

`-PwithMsi` 会启用 `TargetFormat.Msi`，`packageMsi` 需要安装 WiX Toolset 3.x；本机没有 WiX 时该任务会失败。

## 已知限制

- 仅支持 Windows；Linux 未验证；
- 不支持种子、JCEF、多语言；
- 不支持加密 ZIP/7z；
- 评论服务端删除没有可用接口，目前只做本地隐藏；
- 自动更新检查只读取 GitHub Releases，不自动安装；
- 个人自用，不分发签名/商店版本。
