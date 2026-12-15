# Phase 2 进展：CBOR 头兼容

日期：2026-12-15
范围：新版 Android 写出的 CBOR `.ehviewer`。

## 结论

**完成。** 新增 Java 版 `CborSpiderHeader`，core 可以读取 CBOR map 形式的 `.ehviewer` 头，拿到 `gid`/`token`。

- 新增 `core/.../spider/CborSpiderHeader.java`；
- `SpiderInfo` 增加 `readCborHeader(StorageRef)` / `readCborHeader(InputStream)`；
- core **52** 个测试通过（新增 3 个 CBOR 用例），desktop 11 个通过。

## 实现要点

- 只读顶层 map 的 `gid` 与 `token`，`pTokenMap` 等嵌套值只跳过，不进内存；
- 与 Android 版一致的限制：
  - 最大 32MB；
  - token 128 字符、key 64 字符；
  - 最大嵌套深度 16；
  - 支持定长/不定长 map、整数/负数、文本分块；
- 非 map、缺 gid/token、整数溢出、超深嵌套均返回 `null`，不抛到 UI；
- 测试覆盖：正常 map、非 CBOR 文本、缺 token。

## 兼容性说明

- 文本 `VERSION2` 格式仍然支持；
- CBOR 只取 header 的 `gid`/`token`，**没有解析 pTokenMap**（与 Android 的 `readCborHeader` 一致）；
- 如果桌面需要完整 pToken 列表，后续可再补 CBOR map 中的 pToken 解析；当前下载器可结合 detail/preview 页获取。

## 下一步

进入 `SpiderQueen` 本体迁移：

1. 去掉阅读器耦合（`Image`/`GalleryPageView`/`GalleryProvider`）；
2. `Handler/AsyncTask/Process` → `Scheduler/Executor`；
3. `UniFile` → `Storage`；
4. `BitmapFactory/MimeTypeMap` → `ImageProbe/MimeTypes`；
5. 保留 509/重试/换源状态机，补并发测试。
