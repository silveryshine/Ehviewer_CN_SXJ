package com.hippo.lib.yorozuya;

import java.util.regex.Pattern;

/**
 * core 侧 StringUtils 最小实现：XML 实体、trim、null-safe equals、按字符切分。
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

    public static String trim(String str) {
        return str == null ? null : str.trim();
    }

    public static boolean equals(String str1, String str2) {
        return str1 == null ? str2 == null : str1.equals(str2);
    }

    public static String[] split(String str, char separatorChar) {
        if (str == null) {
            return null;
        }
        if (str.isEmpty()) {
            return new String[0];
        }
        return str.split(Pattern.quote(String.valueOf(separatorChar)));
    }
}
