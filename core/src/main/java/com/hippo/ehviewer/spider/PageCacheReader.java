package com.hippo.ehviewer.spider;

/**
 * 阅读缓存读取接口：下载时优先复用在线阅读落盘的页字节。
 * 只读，写入由阅读器侧负责，避免下载任务把正式下载再复制一份到缓存。
 */
public interface PageCacheReader {

    byte[] get(long gid, int index, boolean originImage);
}
