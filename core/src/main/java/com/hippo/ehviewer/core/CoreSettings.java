package com.hippo.ehviewer.core;

/**
 * core 侧的最小配置开关，由平台在启动时注入；Phase 1 先覆盖解析器需要的两项。
 */
public final class CoreSettings {

    private static volatile boolean fixThumbUrl = false;          // 对齐 Android 默认值
    private static volatile boolean showTagTranslations = true;   // 对齐 Android 默认值
    private static volatile int thumbResolution = 0;              // 0=原始，1=250，2=300
    private static volatile int gallerySite = 0;                 // 0=e-hentai，1=exhentai

    private CoreSettings() {
    }

    public static boolean getFixThumbUrl() {
        return fixThumbUrl;
    }

    public static void setFixThumbUrl(boolean value) {
        fixThumbUrl = value;
    }

    public static boolean getShowTagTranslations() {
        return showTagTranslations;
    }

    public static void setShowTagTranslations(boolean value) {
        showTagTranslations = value;
    }

    public static int getThumbResolution() {
        return thumbResolution;
    }

    public static void setThumbResolution(int value) {
        thumbResolution = value;
    }

    public static int getGallerySite() {
        return gallerySite;
    }

    public static void setGallerySite(int value) {
        gallerySite = value;
    }
}
