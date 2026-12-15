package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.client.parser.GalleryPageApiParser;
import com.hippo.ehviewer.client.parser.GalleryPageParser;

import java.util.List;

/**
 * 页请求/图片请求/MPV pToken 的可注入接口，便于并发、重试、换源测试。
 */
public interface PageFetcher {

    GalleryPageParser.Result fetchPage(String pageUrl, long gid, String galleryToken) throws Throwable;

    GalleryDetail fetchDetail(String detailUrl) throws Throwable;

    GalleryPageApiParser.Result fetchPageApi(long gid, int index, String pToken,
                                             String showKey, String previousPToken) throws Throwable;

    byte[] fetchImage(String imageUrl, String referer) throws Throwable;

    List<String> fetchPTokens(String url, String referer) throws Throwable;
}
