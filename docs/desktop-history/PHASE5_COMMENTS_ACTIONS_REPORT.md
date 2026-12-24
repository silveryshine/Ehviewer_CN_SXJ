# Phase 5：评论编辑、删除、投票、加载更多

日期：2026-12-17

## 已实现

### 编辑

- 仅对 `editable` 评论显示“编辑”；
- 调用 `EhEngine.getEditComment` 读取原始文本；
- 弹出编辑对话框，保存时调用：
  - `EhEngine.commentGallery(url, text, commentId)`
- 成功后用返回的评论列表更新详情。

### 投票

- 根据 `voteUpAble / voteDownAble` 显示“赞 / 踩”；
- 已投票时显示“取消赞 / 取消踩”；
- 调用 `EhEngine.voteComment`；
- 成功后更新：
  - `comment.score`
  - `voteUpEd / voteDownEd`

### 加载更多

- 评论列表 `hasMore=true` 时显示“加载更多评论”；
- 请求：
  - `EhUrl.getGalleryDetailUrl(gid, token, 0, true)`（`hc=1`）
- 用返回的全部评论替换当前列表。

### 删除

**站点/core 没有可用的“删除评论”接口**（Android 端菜单也没有服务端删除）。

当前实现：

- 仅对可编辑（自己的）评论显示“删除”；
- 从当前详情页评论数组移除；
- 不调用服务端，刷新详情后会恢复；
- 页面提示“已从当前列表移除（刷新后会恢复）”。

## 验证

- 详情页评论操作区真实启动；
- 未实际提交编辑/投票，避免修改账号数据；
- core / desktop 测试通过。

## 已知限制

1. 删除不是服务端删除，只是本地隐藏；
2. 编辑依赖 `apiUid/apiKey`，缺失会提示；
3. 加载更多会重新请求完整详情页；
4. 评论投票状态未被持久化到本地，刷新后以服务端为准；
5. 评论正文仍以纯文本展示（HTML 标签已去除显示）。
