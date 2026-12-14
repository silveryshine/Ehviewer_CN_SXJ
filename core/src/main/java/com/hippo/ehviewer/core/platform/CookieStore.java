package com.hippo.ehviewer.core.platform;

import java.util.Map;

/**
 * 站点 Cookie 存储（ipb_member_id / ipb_pass_hash / igneous）。
 */
public interface CookieStore {

    String get(String domain, String name);

    void put(String domain, String name, String value);

    Map<String, String> getForDomain(String domain);

    void clear();
}
