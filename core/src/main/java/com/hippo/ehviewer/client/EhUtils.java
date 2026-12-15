package com.hippo.ehviewer.client;

import com.hippo.ehviewer.core.CoreSettings;

/**
 * core 侧的 EhUtils 最小实现（Phase 1 切片）。
 * 仅保留解析器需要且不依赖 Android 的部分。
 */
public final class EhUtils {

    public static final int NONE = -1;
    public static final int UNKNOWN = 0x400;
    public static final int ALL_CATEGORY = UNKNOWN - 1;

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

    public static String handleThumbUrlResolution(String url) {
        return handleThumbUrlResolution(url, CoreSettings.getThumbResolution());
    }

    public static String getSuitableTitle(com.hippo.ehviewer.client.data.GalleryInfo info) {
        return info.titleJpn != null && !info.titleJpn.isEmpty() ? info.titleJpn : info.title;
    }

    public static String handleThumbUrlResolution(String url, int resolutionSetting) {
        if (url == null) {
            return null;
        }
        final String resolution;
        switch (resolutionSetting) {
            case 0:
                return url;
            case 1:
                resolution = "250";
                break;
            case 2:
                resolution = "300";
                break;
            default:
                return url;
        }
        int index1 = url.lastIndexOf('_');
        int index2 = url.lastIndexOf('.');
        if (index1 >= 0 && index2 >= 0 && index1 < index2) {
            return url.substring(0, index1 + 1) + resolution + url.substring(index2);
        }
        return url;
    }
}
