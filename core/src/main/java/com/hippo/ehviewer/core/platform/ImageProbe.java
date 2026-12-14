package com.hippo.ehviewer.core.platform;

public interface ImageProbe {

    final class Size {
        public final int width;
        public final int height;

        public Size(int width, int height) {
            this.width = width;
            this.height = height;
        }
    }

    /** 只读宽高，不解码像素；失败返回 null。 */
    Size probe(byte[] data);
}
