package com.hippo.ehviewer.core.platform;

public interface HttpEngine {

    /** 用于页面/API 请求。 */
    okhttp3.OkHttpClient client();

    /** 用于图片下载（独立超时、不自动跟随重定向）。 */
    okhttp3.OkHttpClient imageClient();
}
