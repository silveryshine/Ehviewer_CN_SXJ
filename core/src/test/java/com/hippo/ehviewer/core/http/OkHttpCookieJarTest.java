package com.hippo.ehviewer.core.http;

import com.hippo.ehviewer.core.platform.CookieStore;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Cookie;
import okhttp3.HttpUrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class OkHttpCookieJarTest {

    private static final HttpUrl URL = HttpUrl.parse("https://e-hentai.org/");
    private static final HttpUrl EX_URL = HttpUrl.parse("https://exhentai.org/");

    private static final class MemoryCookieStore implements CookieStore {
        private final Map<String, Map<String, String>> data = new LinkedHashMap<>();

        @Override
        public String get(String domain, String name) {
            return data.getOrDefault(domain, Collections.emptyMap()).get(name);
        }

        @Override
        public void put(String domain, String name, String value) {
            Map<String, String> map = data.computeIfAbsent(domain, k -> new LinkedHashMap<>());
            if (value == null) {
                map.remove(name);
            } else {
                map.put(name, value);
            }
        }

        @Override
        public Map<String, String> getForDomain(String domain) {
            return new LinkedHashMap<>(data.getOrDefault(domain, Collections.emptyMap()));
        }

        @Override
        public void clear() {
            data.clear();
        }
    }

    @Test
    public void savesAndLoadsCookies() {
        MemoryCookieStore store = new MemoryCookieStore();
        OkHttpCookieJar jar = new OkHttpCookieJar(store);

        List<Cookie> cookies = new ArrayList<>();
        cookies.add(Cookie.parse(URL, "ipb_member_id=1234567"));
        cookies.add(Cookie.parse(URL, "ipb_pass_hash=abc"));
        jar.saveFromResponse(URL, cookies);

        assertEquals("1234567", store.get("e-hentai.org", "ipb_member_id"));
        assertEquals(2, store.getForDomain("e-hentai.org").size());

        List<Cookie> loaded = jar.loadForRequest(URL);
        assertEquals(2, loaded.size());
        assertTrue(loaded.stream().anyMatch(c -> c.name().equals("ipb_member_id")));
        assertTrue(jar.loadForRequest(EX_URL).isEmpty());
    }

    @Test
    public void removesExpiredCookie() {
        MemoryCookieStore store = new MemoryCookieStore();
        OkHttpCookieJar jar = new OkHttpCookieJar(store);
        store.put("e-hentai.org", "old", "value");

        Cookie expired = Cookie.parse(URL, "old=value; expires=Thu, 01 Jan 1970 00:00:00 GMT");
        jar.saveFromResponse(URL, Collections.singletonList(expired));

        assertEquals(null, store.get("e-hentai.org", "old"));
    }
}
