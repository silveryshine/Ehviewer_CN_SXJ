# Phase 5：EhTagDatabase + 标签自动补全

日期：2026-12-16

## 结论

标签翻译数据库已迁入 core，搜索框支持中文/英文标签自动补全。

## 核心数据库

新增 `core`：

- `com.hippo.ehviewer.client.EhTagDatabase`
- 兼容 Android 数据格式：
  - 4 字节大端长度 + 正文；
  - 每行 `english\rbase64(chinese)`；
  - 命名空间前缀映射（`a:`、`f:`、`g:`、`p:` 等）；
  - 英文标签规范化为 `namespace:tag`。

接口：

- `suggest(keyword)`：英文/中文子串匹配，最多 40 条，返回 `(中文, 英文)`；
- `getTranslation(englishTag)`；
- `getTranslation(namespace, tag)`；
- `getTagList()`；
- `namespaceToPrefix()`。

## 桌面缓存与更新

新增 `TagTranslationStore`：

- 缓存目录：`%APPDATA%\EhViewer\tag-translations`；
- 数据源与 Android `tag_translation_metadata` 一致：
  - `Mapaler/EhViewer` 的 `tag-translations-zh-rCN`；
- 更新流程：
  1. 下载 `.sha1`（20 字节原始 SHA1）；
  2. 校验本地数据；
  3. 不一致才下载数据；
  4. 校验后原子替换；
  5. 解析并加载。
- 启动时后台加载缓存；无缓存时尝试下载；
- 设置页新增“标签翻译”：
  - 显示状态/条目数；
  - “更新标签翻译”按钮。

## 自动补全

新增 `TagSearchField`，用于：

- 顶栏搜索框；
- 高级搜索的关键词输入框。

行为：

- 输入中文或英文关键词；
- 下拉展示最多 40 条中文/英文候选；
- 点击候选后填入规范英文标签；
- 数据库未就绪时不影响正常输入/搜索。

## 验证

- 真实数据源下载成功：
  - SHA1 响应 20 字节；
  - 数据 1,153,997 字节；
  - 头部长度 `1,153,993` 与文件一致。
- 真实 zh-rCN 数据库解析：**35,587 条**；
- `suggest("female")` 返回 40 条；
- 应用启动日志：
  ```
  tag database loaded: entries=35587
  ```
- core 新增测试：
  - 命名空间解析；
  - 中文/英文补全；
  - 40 条上限。
- core **61** / desktop **19** 测试通过。

## 补全弹层修复

- 补全不再使用可获焦的 `DropdownMenu`，改为 `PopupProperties(focusable = false)` 的自定义 `Popup`；
- 通过 `PopupPositionProvider` 固定在输入框下方（空间不足才放上方）；
- 弹层高度限制 320dp，内部 `LazyColumn` 滚动；
- 修复输入一个字母后焦点被抢走、以及候选项过多时下拉盖住输入框的问题；
- 已真机验证连续输入 `f/e/m` 时焦点保持，输入框内容为 `fem`。

## 已知限制

1. 仅迁移数据库和搜索补全，详情页标签中文翻译显示未接；
2. 没有 TagSelector 标签选择器；
3. 首次使用需要访问 GitHub raw 下载数据；
4. 补全为线性扫描 + 40 条上限，标签库更大时可改索引；
5. 未做数据源语言切换，仅 `zh-rCN`；
6. 设置页没有删除翻译缓存按钮。
