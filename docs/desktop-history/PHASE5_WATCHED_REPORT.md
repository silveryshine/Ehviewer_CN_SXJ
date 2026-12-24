# Phase 5：订阅 / Watched 标签

日期：2026-12-17

## 结论

桌面端新增订阅页面：

- 侧栏“订阅”；
- 管理 watched 标签；
- 查看订阅画廊；
- 支持添加、删除、切换关注/隐藏状态；
- 支持加载更多订阅画廊。

## Watched 标签

- 列表来自 `EhEngine.getWatchedList`（`mytags` 页面解析）；
- 新增标签：
  - `TagPushParam` + `EhEngine.addTag`；
  - 可勾选“关注 / 隐藏”；
- 修改标签：
  - 重新提交同名 tag，带当前关注/隐藏/颜色/权重；
- 删除标签：
  - `EhEngine.deleteWatchedTag`，使用 `UserTag.deleteParam()`；
- 请求 URL：`EhUrl.getMyTag()`。

## 订阅画廊

- 使用 `ListUrlBuilder.MODE_SUBSCRIPTION` 构建 watched 页面 URL；
- 通过 `GalleryListParser` 解析画廊列表；
- 支持 `nextHref` 加载更多；
- 点击画廊进入详情。

## UI

`WatchedPane`：

- 顶部“刷新”；
- 标签输入框 + 关注/隐藏复选框 + 添加；
- 每个标签：
  - 关注复选框；
  - 隐藏复选框；
  - 删除；
- 下面显示订阅画廊网格和“加载更多”。

## 验证

- 订阅页入口、路由与界面已接入；
- 尝试真实加载时遇到站点 SSL 握手失败（网络层），页面显示错误状态，未崩溃；
- 未实际添加/删除/切换 watched 标签，避免修改账号；
- 未实际验证 watched 画廊分页。

## 已知限制

1. 依赖 `CoreSettings.isLogin`，未登录直接提示；
2. 修改标签通过再次提交 addTag 实现，站点是否完整保留原颜色/权重需实际验证；
3. 订阅页没有标签搜索/过滤；
4. 添加标签的 `TagPushParam.addTagParam` 拼装沿用现有 core 实现；
5. 加载更多会重复请求完整 watched 页面；
6. SSL/站点网络失败时只显示错误状态，无重试按钮。
