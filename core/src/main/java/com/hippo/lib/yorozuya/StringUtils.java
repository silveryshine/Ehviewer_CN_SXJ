package com.hippo.lib.yorozuya;

/**
 * core 侧 StringUtils 最小实现（Phase 0 切片）：只保留解析器用到的 XML 实体还原。
 */
public final class StringUtils {

    private static final String[] ESCAPED = {
            "&amp;", "&lt;", "&gt;", "&quot;", "&#039;", "&times;", "&nbsp;"
    };

    private static final String[] UNESCAPED = {
            "&", "<", ">", "\"", "'", "×", " "
    };

    private StringUtils() {
    }

    public static String unescapeXml(String str) {
        if (str == null || str.isEmpty()) {
            return str;
        }
        String result = str;
        for (int i = 0; i < ESCAPED.length; i++) {
            result = result.replace(ESCAPED[i], UNESCAPED[i]);
        }
        return result;
    }
}
