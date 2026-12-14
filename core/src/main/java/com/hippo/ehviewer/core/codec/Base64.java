package com.hippo.ehviewer.core.codec;

import okio.ByteString;

/**
 * android.util.Base64 的 core 替身，底层用 okio（Android/JVM 都可用）。
 */
public final class Base64 {

    public static final int DEFAULT = 0;
    public static final int NO_WRAP = 2;

    private Base64() {
    }

    public static byte[] decode(String str, int flags) {
        if (str == null) {
            return new byte[0];
        }
        ByteString data = ByteString.decodeBase64(str);
        return data == null ? new byte[0] : data.toByteArray();
    }

    public static String encodeToString(byte[] input, int flags) {
        return ByteString.of(input).base64();
    }
}
