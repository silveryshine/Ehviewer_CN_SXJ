# Phase 4 进展：ZIP 归档阅读

日期：2026-12-16

## 结论

本地 ZIP 归档可以直接阅读，不需要解压：

- 下载页新增“打开 ZIP”；
- 选择 `.zip` 后按条目在阅读器打开；
- 阅读器顶部显示“归档”；
- 条目按名称排序，过滤图片扩展名和 `__MACOSX`。

验证：

```
archive opened: pages=3, index=0
reader page 0 decoded=true size=3
```

## 实现

- 使用 JDK `java.util.zip.ZipFile` 随机读取；
- `ReaderPage` 增加 `archiveEntry`：
  - 本地目录页：`file`；
  - 在线页：两者都空，走 SpiderQueen；
  - 归档页：`archiveEntry`。
- `openArchive(path)`：
  - 打开 ZipFile；
  - 过滤图片条目；
  - 生成页列表；
  - 进度记录在 `archive_progress_<path hash>`。
- 解码时同步读取 entry 字节，再走统一 Skia 解码/降采样；
- 关闭阅读器时关闭 ZipFile。

## 支持范围

- ZIP：已支持；
- 7z：未接（需要 `sevenzipjbinding`）；
- 加密/密码 ZIP：未支持；
- E-Hentai 归档下载（archiver.php）：未做，目前只能读本地 ZIP。

## 已知限制

1. 归档页码按文件名排序，没有自然数字排序优化（零填充文件名没问题）；
2. 不支持分卷/加密 ZIP；
3. 归档阅读不写 `.ehviewer`，进度只存桌面设置；
4. 归档条目不支持阅读缓存（本身已在本地）；
5. 没有归档缩略图/目录面板。

## 下一步

1. 7z 支持；
2. E-Hentai 归档下载（archiver.php）；
3. 归档阅读的进度互通/目录面板。
