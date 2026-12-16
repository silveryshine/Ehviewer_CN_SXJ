# Phase 4 进展：在线阅读磁盘缓存 + 下载复用

日期：2026-12-16

## 结论

按方案 B 实现：

- 在线阅读页面写入独立缓存目录，**不创建下载记录**；
- 再次阅读直接读缓存；
- 下载时若缓存存在且档位一致，直接复用，不再请求图片；
- 缓存目录与正式下载目录分离，可单独清空。

## 目录与 key

```
%APPDATA%\EhViewer\read_cache\<gid>\<index>_<normal|origin>.img
```

- key 包含档位，避免 1280 和原图混用；
- 上限约 **1GB**；
- 命中时更新文件修改时间，淘汰按最旧优先；
- 写入使用临时文件 + 原子 move。

## 读取/复用逻辑

- 阅读器在线取页：
  1. `ReadPageCache.get(gid,index,origin)`；
  2. 命中直接解码；
  3. 未命中走 `SpiderQueen.fetchPageBytes`；
  4. 解码成功后 `ReadPageCache.put`。
- 下载任务：
  - `DownloadEngine` 注入 `ReadPageCache`（core `PageCacheReader`）；
  - `SpiderQueen.fetchPageBytes` 在取 pToken/网络前先查缓存；
  - 同 gid / 页 / 档位命中则直接使用字节，跳过网络。

## 验证

第一次在线阅读：

```
read_cache\4404342\2_normal.img  115,120 字节
```

第二次打开同一页：

```
read cache hit: gid=4404342, index=2
reader page 2 decoded=true
```

core 测试 `SpiderQueenCacheTest`：
- 缓存命中时，假 `PageFetcher` 的网络方法一个都不会被调用。

## 设置页

新增“阅读缓存”：

- 显示占用大小；
- 一键清空。

## 已知限制

1. 上限固定 1GB，暂不可配置；
2. 在线读和下载档位不一致时不会复用；
3. 缓存按文件最旧时间淘汰，不是严格 LRU；
4. 缓存只存页字节，不存 pToken 之外的元数据；
5. 在线阅读命中缓存时不再校验远程是否更新（画廊页一般不变）。

## 测试

- core 59 / desktop 11 通过。
- 真实缓存写入、二次命中验证通过。
