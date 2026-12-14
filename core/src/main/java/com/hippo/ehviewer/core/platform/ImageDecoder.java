package com.hippo.ehviewer.core.platform;

import java.io.IOException;

public interface ImageDecoder {

    /**
     * 解码为平台对象：Windows 为 org.jetbrains.skia.Image，Android 为 Bitmap/Drawable。
     */
    Object decode(byte[] data) throws IOException;
}
