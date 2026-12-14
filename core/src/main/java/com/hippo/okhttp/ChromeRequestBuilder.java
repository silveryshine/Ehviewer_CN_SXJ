package com.hippo.okhttp;

import okhttp3.Request;

/**
 * 带 Chrome 头与 Host 覆盖的请求构造器（域名前置在桌面端默认不启用，但保留头）。
 */
public class ChromeRequestBuilder extends Request.Builder {

    private static final String CHROME_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/118.0.0.0 Safari/537.36";

    private static final String CHROME_ACCEPT =
            "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8";

    private static final String CHROME_ACCEPT_LANGUAGE =
            "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7";

    public ChromeRequestBuilder(String url) {
        String host = url.split("/")[2];
        url(url);
        addHeader("Host", host);
        addHeader("User-Agent", CHROME_USER_AGENT);
        addHeader("Accept", CHROME_ACCEPT);
        addHeader("Accept-Language", CHROME_ACCEPT_LANGUAGE);
    }
}
