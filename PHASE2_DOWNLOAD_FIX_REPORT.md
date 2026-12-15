# 下载失败修复：pToken 缺失（MPV + 新版详情页）

日期：2026-12-15
现象：首页打开画廊 → 点下载 → 下载页失败；“继续”仍失败。

## 根因

日志：

```
[spider-queen] WARN SpiderQueen - Can't get pToken from multi page viewer
ParseException: Parse pToken from MPV error
ParseException: No pToken for page 54
...
```

两条原因叠加：

1. **MPV 不可用**：`https://e-hentai.org/mpv/{gid}/{token}/` 返回 10 字节 `eeenope`，解析不到 `var imagelist`；
2. **新版详情页预览结构变化**：当前页面是：

```html
<div id="gdt" class="gt200">
  <a href="https://e-hentai.org/s/e930b05991/4404342-21">
    <div title="Page 21: ..." style="...url(...)"></div>
  </a>
</div>
```

旧解析器只匹配 `gdtm`/`gdtl`，拿不到 `/s/` 链接，导致 `pTokenMap` 为空，所有页都报 `No pToken`。

## 修复

1. **预览解析兜底**（`GalleryDetailParser.parsePageLinks`）：
   - 旧结构解析失败时，直接扫 `#gdt` 里的 `/s/{pToken}/{gid}-{page}` 链接；
   - 只填页码和 pageUrl，下载只需要 pToken；
2. **详情分页兜底**（`SpiderQueen.fillFromDetailPages`）：
   - MPV 失败或仍缺 pToken 时，依次请求 `?p=0..N`（每页 20 个预览）；
   - 合并 pToken 后写入 `.ehviewer`；
   - 最多 100 页，遇到无新增即停止；
3. `PageFetcher` 增加 `fetchDetail(url)`，保持可测试；
4. 新增新版详情页链接解析测试。

## 验证

真实回归（此前会失败的第 61 页）：

```
[download] page=60 file=00000061.webp size=92248 pages=447
```

- 先尝试 MPV（失败）→ 扫描详情分页 → 成功下载；
- 用时约 28 秒（首次兜底要拉多页详情；之后 `.ehviewer` 已缓存 pToken）。

测试：core **58**、desktop **11**，全部通过。

## 用户操作

在下载页对失败任务点 **“继续”** 即可。首次可能等 20–30 秒（补 pToken），之后会正常下载。

## 注意

- 兜底只解析 pToken，不解析预览缩略图（`imageUrl` 为空），因此详情页预览图仍可能空白；
- 如果详情页也拿不到 `/s/` 链接（例如需要登录/被限制），仍会失败。
