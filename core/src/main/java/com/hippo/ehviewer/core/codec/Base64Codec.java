package com.hippo.ehviewer.core.codec;

/**
 * Base64 编解码抽象：Android 侧用 android.util.Base64（API 23 可用），
 * 桌面侧用 java.util.Base64。
 */
public interface Base64Codec {

    byte[] decode(String str);

    String encodeToString(byte[] data);
}
