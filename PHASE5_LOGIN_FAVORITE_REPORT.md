# Phase 5：登录界面 + 详情页收藏/评分

日期：2026-12-16

## 登录界面

设置 → 账号新增：

### 表单登录

- 用户名 / 密码；
- 调用 `EhEngine.signIn`；
- 登录成功后把 `forums.e-hentai.org` 的
  `ipb_member_id / ipb_pass_hash / igneous`
  复制到：
  - `e-hentai.org`
  - `exhentai.org`
  - `forums.e-hentai.org`
- 密码输入使用掩码；
- 成功后清空密码输入框。

### Cookie 登录

- 支持粘贴：
  - `name=value; ...`
  - 每行 `name: value`
  - 带 `Cookie:` 前缀
- 只接受 `ipb_member_id / ipb_pass_hash / igneous`；
- 支持“读取剪贴板”；
- 保存到三个域；
- 保存后用 `getFavorites` 校验，显示收藏数量或错误。

### 账号状态

- 登录状态、清除 Cookie、打开数据目录；
- 删除后同步更新 UI 状态。

## 详情页动作

### 云端收藏

- 未收藏 → “收藏”（默认分类 0）；
- 已收藏 → “取消收藏”；
- 调用 `EhEngine.addFavorites`，成功后重新拉取详情并更新
  `isFavorited / favoriteCount`。

### 本地收藏

- “本地收藏 / 取消本地收藏”；
- 写入/删除 `LOCAL_FAVORITES`；
- 详情页记录 `detailLocalFavorite` 状态。

### 评分

- 1★–5★；
- 调用 `EhEngine.rateGallery`；
- 使用详情里的 `apiUid / apiKey`；
- 成功后更新平均分和评分人数，并提示。

## 验证

- 新增 `LoginCookieParserTest`：
  - 分号 header、冒号换行、空值过滤；
- 设置页登录界面真实启动；
- 详情页收藏/评分按钮真实渲染（打开真实画廊详情）；
- core **59** / desktop **17** 测试通过。

## 已知限制

1. 云端收藏固定分类 0，暂不能选分类/写备注；
2. 没有二次确认，点击即提交；
3. 评分会直接提交，不能撤销；
4. 评论、投票仍未实现；
5. 表单登录后假设 Cookie 落在 `forums.e-hentai.org` 并复制三域；
6. Cookie 校验依赖站点可访问，校验失败不一定代表 Cookie 无效；
7. 密码框使用已弃用的 `PasswordVisualTransformation`，后续可换 SecureTextField。
