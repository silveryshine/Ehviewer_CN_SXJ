package com.hippo.ehviewer.core.http;

import com.hippo.ehviewer.core.platform.CookieStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;

/**
 * 把平台 CookieStore 桥接为 OkHttp CookieJar。
 * 只保留 name/value 与 host，E-Hentai 的登录只依赖 ipb_member_id / ipb_pass_hash / igneous。
 */
public final class OkHttpCookieJar implements CookieJar {

    private final CookieStore store;

    public OkHttpCookieJar(CookieStore store) {
        this.store = store;
    }

    @Override
    public void saveFromResponse(HttpUrl url, List<Cookie> cookies) {
        long now = System.currentTimeMillis();
        for (Cookie cookie : cookies) {
            if (cookie.expiresAt() <= now) {
                store.put(url.host(), cookie.name(), null);
                continue;
            }
            store.put(url.host(), cookie.name(), cookie.value());
        }
    }

    @Override
    public List<Cookie> loadForRequest(HttpUrl url) {
        String host = url.host();
        Map<String, String> values = store.getForDomain(host);
        List<Cookie> result = new ArrayList<>(values.size());
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            result.add(new Cookie.Builder()
                    .domain(host)
                    .path("/")
                    .name(entry.getKey())
                    .value(entry.getValue())
                    .build());
        }
        return result;
    }
}
