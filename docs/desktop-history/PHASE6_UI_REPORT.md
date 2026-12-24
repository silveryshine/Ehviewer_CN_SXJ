# Phase 6：UI 美化（Android 风格）

日期：2026-12-17

## 目标

在保留全部功能的前提下，让桌面端视觉更接近 Android EhViewer：

- Android 青绿主色（`teal_500`）；
- Android 紫色次级强调色（`purple_a200`）；
- 浅色白底、深色灰色背景；
- 圆角卡片、搜索栏、侧栏导航；
- 减少“工具面板”感。

## 主题

新增 `Theme.kt`：

- `EhTeal = #009688`
- `EhTealDark = #00796B`
- `EhPurple = #E040FB`
- 浅色：白色 surface、`#FAFAFA` background；
- 深色：`#323232` surface/background；
- Material 3 圆角形状：
  - small 8dp
  - medium 12dp
  - large 16dp
  - extraLarge 24dp

## 侧栏

- 宽度从 190dp 增加到 220dp；
- 顶部 150dp 青绿渐变头部：
  - 圆形 E 标识；
  - EhViewer；
  - CN SXJ；
- 导航项增加图标并改为圆角选中胶囊；
- 移除“Phase 3 · 只读浏览”；
- 底部显示 v0.2.0 和浅色/深色快捷切换；
- 主题切换直接调用现有 `updateDarkTheme`。

## 顶部搜索栏

- 改为 surface + 阴影的工具栏；
- 左侧 EhViewer 品牌色标题；
- 搜索框圆角 24dp；
- 搜索按钮保持主按钮，高级/标签/刷新改为 TextButton；
- 底部增加分隔线。

## 画廊卡片

- ElevatedCard，圆角 10dp，轻阴影；
- 封面右下显示页数徽标；
- 标题使用 titleSmall；
- 上传者单独一行并降低对比度；
- 收藏管理入口保留。

## 设置页

- 每个 SettingsSection 改为圆角卡片：
  - 白色/深色 surface；
  - 1dp 阴影；
  - 16dp 内边距；
  - 标题使用主色。

## 自定义标题栏（去掉原生白条）

- `Window` 使用 `undecorated = true`，不再显示系统白色标题栏；
- 新增 `WindowChrome.kt`：
  - 36dp 自绘标题栏；
  - 浅色使用深青色、深色使用表面色；
  - 左侧 `EhViewer Desktop`；
  - 右侧最小化 / 最大化 / 关闭按钮；
  - `WindowDraggableArea` 支持拖动窗口；
  - 最小化/最大化使用 `WindowState`；
  - 关闭按钮沿用“隐藏到托盘”的现有行为。
- 保留无边框窗口的边缘缩放能力；
- 去除“Phase 3 · 只读浏览”状态文字。

## 验证

- desktop 编译通过；
- 实际启动新界面，设置页正常打开并写日志；
- 无边框标题栏验证：
  - 窗口 style 无 `WS_CAPTION`；
  - 最小化成功；
  - 最大化/还原成功；
  - 标题栏拖动成功；
  - 关闭按钮可隐藏到托盘；
  - 窗口边缘可缩放；
- core **66** / desktop **21** 测试通过；
- 发布包重新生成，包含新 UI。

## 后续可继续

1. 详情页头部改为 Android 风格大封面/标题区域；
2. 下载页/本地库页顶部操作栏统一为圆角工具栏；
3. 增加真正的 Material 图标（当前使用字符图标）；
4. 底部/顶部操作按钮进一步图标化；
5. Android 三种主题（浅色/深色/纯黑）和主题色选择。
