# Phase 4 进展：失败重试 + 进度写回

日期：2026-12-16

## 失败重试

- 单页/双页/连续三种模式都支持页级重试：
  - 单页：错误提示 + “重试”按钮；
  - 双页：哪一页失败就在哪一页显示重试；
  - 连续：该页显示错误与重试按钮，不再一直转圈。
- 错误信息分类：
  - `Image509Exception` → “图片服务器 509（配额限制），请稍后重试”；
  - `SocketTimeoutException` → “网络超时，请重试”；
  - `IOException` → 网络错误信息；
  - 其他 → 异常消息/类型。
- 重试会清除该页的内存缓存/错误，再重新取图。

## 进度写回 `.ehviewer`

- 阅读进度同时写：
  - `settings.properties` 的 `reader_progress_<gid>`（立即）；
  - `.ehviewer` 的 `startPage`（300ms 防抖）。
- 打开阅读器时：
  - 优先读 `.ehviewer` 的 `startPage`（Android 互通）；
  - `startPage` 为 0 或无效时回退到桌面设置。
- 写回时读取现有 `.ehviewer`，保留 pTokenMap，只改 `startPage`；
- 写失败不影响阅读。

验证：artist 项翻页后：

```
before: VERSION2 / 00000000
after : VERSION2 / 00000001
settings: reader_progress_4406681=1
```

## 已知限制

1. `.ehviewer` 写回有 300ms 防抖，极短时间内退出可能丢最后一次；
2. 在线阅读若还没有 `.ehviewer` 文件，进度只存桌面设置；
3. 失败重试没有自动退避/重试次数策略，需用户点；
4. 509 只是提示，不会自动等待配额恢复。

## 测试

- `:core:test` 58
- `:desktop:test` 11
- 进度写回真实文件验证通过
