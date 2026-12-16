# Phase 4 进展：7z 归档阅读

日期：2026-12-16

## 结论

桌面现在支持 7z 归档直接阅读，与 ZIP 共用同一套归档阅读器。

- 格式：ZIP、7z；
- 实现：Apache Commons Compress `SevenZFile`，纯 Java，不需要原生库；
- 依赖补充：
  - `org.apache.commons:commons-compress:1.26.2`
  - `commons-io:commons-io:2.16.1`
  - `org.tukaani:xz:1.10`（LZMA2 解码必需）
- 下载页按钮改为 **打开归档（ZIP / 7z）**。

## 验证

用 `7zr` 生成 3 页测试归档：

```
archive opened: path=...\eh-reader-test.7z, pages=3, index=0
reader page 0 decoded=true size=3
```

说明 7z 头解析、条目列表、条目读取、Skia 解码都正常。

## 实现

- 新增 `ArchiveHandle` 接口；
- `ZipArchiveHandle`：JDK `ZipFile`；
- `SevenZipArchiveHandle`：
  - `SevenZFile.builder().setFile(...).get()`；
  - `seven.entries` 过滤图片；
  - `seven.getInputStream(entry)` 按条目读取；
- 阅读器统一使用 `archiveHandle.read(entry)`；
- 读取时对 handle 加锁，避免 7z 内部状态并发问题。

## 已知限制

1. 7z solid 压缩下随机翻页可能较慢（需要解压前置数据）；
2. 没有加密/密码 7z 支持；
3. 条目按文件名排序，零填充没问题，非零填充可能顺序不对；
4. 归档进度只存桌面设置，不写 `.ehviewer`；
5. 归档下载仍按 ZIP 解压，未处理 7z 归档下载；
6. 没有归档目录/缩略图面板。

## 测试

- core 59 / desktop 11 通过；
- 真实 ZIP/7z 各 3 页阅读验证通过。
