package com.hippo.ehviewer.core.text;

public final class Strings {

    private Strings() {
    }

    public static boolean isEmpty(CharSequence str) {
        return str == null || str.length() == 0;
    }

    public static String trimToEmpty(String str) {
        return str == null ? "" : str.trim();
    }
}
