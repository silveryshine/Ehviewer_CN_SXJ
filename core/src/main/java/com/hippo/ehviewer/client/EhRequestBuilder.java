package com.hippo.ehviewer.client;

import com.hippo.okhttp.ChromeRequestBuilder;

import java.util.Map;

public class EhRequestBuilder extends ChromeRequestBuilder {

    public EhRequestBuilder(String url) {
        this(url, null, null);
    }

    public EhRequestBuilder(String url, String referer) {
        this(url, referer, null);
    }

    public EhRequestBuilder(String url, String referer, String origin) {
        super(url);
        if (referer != null) {
            addHeader("Referer", referer);
        }
        if (origin != null) {
            addHeader("Origin", origin);
        }
    }

    public EhRequestBuilder(Map<String, String> headers, String url) {
        super(url);
        for (Map.Entry<String, String> header : headers.entrySet()) {
            addHeader(header.getKey(), header.getValue());
        }
    }
}
