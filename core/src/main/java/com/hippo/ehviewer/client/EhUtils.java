package com.hippo.ehviewer.client;

/**
 * core 侧的 EhUtils 最小实现（Phase 0 切片）。
 * 仅保留解析器需要且不依赖 Android 的部分。
 */
public final class EhUtils {

    public static final int UNKNOWN = 0x400;

    private static final int[] CATEGORY_VALUES = {
            0x1, 0x2, 0x4, 0x8, 0x10, 0x20, 0x40, 0x80, 0x100, 0x200, UNKNOWN
    };

    private static final String[][] CATEGORY_STRINGS = {
            {"misc"},
            {"doujinshi"},
            {"manga"},
            {"artistcg", "Artist CG Sets", "Artist CG"},
            {"gamecg", "Game CG Sets", "Game CG"},
            {"imageset", "Image Sets", "Image Set"},
            {"cosplay"},
            {"asianporn", "Asian Porn"},
            {"non-h"},
            {"western"},
            {"unknown"}
    };

    private EhUtils() {
    }

    public static int getCategory(String type) {
        int i = 0;
        while (i < CATEGORY_STRINGS.length - 1) {
            for (String str : CATEGORY_STRINGS[i]) {
                if (str.equalsIgnoreCase(type)) {
                    return CATEGORY_VALUES[i];
                }
            }
            i++;
        }
        return CATEGORY_VALUES[i];
    }

    public static String getCategory(int type) {
        int i = 0;
        while (i < CATEGORY_VALUES.length - 1) {
            if (CATEGORY_VALUES[i] == type) {
                break;
            }
            i++;
        }
        return CATEGORY_STRINGS[i][0];
    }

    /**
     * Phase 0 不读取 Settings 的缩略图分辨率偏好，原样返回；Phase 1 改为显式参数。
     */
    public static String handleThumbUrlResolution(String url) {
        return url;
    }
}
