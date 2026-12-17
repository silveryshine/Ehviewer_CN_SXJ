package com.hippo.ehviewer.core;

import com.hippo.ehviewer.core.platform.KeyValueStore;

/**
 * core 侧设置门面：解析器/下载器只依赖这里的 getter。
 * 有 KeyValueStore 时读平台存储；否则退回进程内默认值（CLI、单元测试）。
 */
public final class CoreSettings {

    public static final String KEY_FIX_THUMB_URL = "fix_thumb_url";
    public static final String KEY_SHOW_TAG_TRANSLATIONS = "show_tag_translations";
    public static final String KEY_THUMB_RESOLUTION = "thumb_resolution";
    public static final String KEY_GALLERY_SITE = "gallery_site";
    public static final String KEY_SHOW_GALLERY_PAGES = "show_gallery_pages";
    public static final String KEY_SAVE_PARSE_ERROR_BODY = "save_parse_error_body";
    public static final String KEY_DARK_THEME = "dark_theme";
    public static final String KEY_DOWNLOAD_ORIGIN_IMAGE = "download_origin_image";
    public static final String KEY_DOWNLOAD_SPEED_LIMIT = "download_speed_limit";

    private static final boolean DEFAULT_FIX_THUMB_URL = false;
    private static final boolean DEFAULT_SHOW_TAG_TRANSLATIONS = true;
    private static final int DEFAULT_THUMB_RESOLUTION = 0;
    private static final int DEFAULT_GALLERY_SITE = 0;

    private static volatile KeyValueStore store;

    private static volatile boolean fixThumbUrl = DEFAULT_FIX_THUMB_URL;
    private static volatile boolean showTagTranslations = DEFAULT_SHOW_TAG_TRANSLATIONS;
    private static volatile int thumbResolution = DEFAULT_THUMB_RESOLUTION;
    private static volatile int gallerySite = DEFAULT_GALLERY_SITE;

    private static volatile boolean login;
    private static volatile boolean showGalleryPages = false;
    private static volatile boolean saveParseErrorBody = false;
    private static volatile boolean darkTheme = false;
    private static volatile boolean downloadOriginImage = true;
    private static volatile long downloadSpeedLimit = 0L;
    private static volatile EventPaneListener eventPaneListener;

    public interface EventPaneListener {
        void onEventPane(String html);
    }

    private CoreSettings() {
    }

    public static void init(KeyValueStore keyValueStore) {
        store = keyValueStore;
    }

    public static boolean getFixThumbUrl() {
        KeyValueStore s = store;
        return s == null ? fixThumbUrl : s.getBoolean(KEY_FIX_THUMB_URL, DEFAULT_FIX_THUMB_URL);
    }

    public static void setFixThumbUrl(boolean value) {
        KeyValueStore s = store;
        if (s != null) {
            s.putBoolean(KEY_FIX_THUMB_URL, value);
        } else {
            fixThumbUrl = value;
        }
    }

    public static boolean getShowTagTranslations() {        KeyValueStore s = store;
        return s == null ? showTagTranslations
                : s.getBoolean(KEY_SHOW_TAG_TRANSLATIONS, DEFAULT_SHOW_TAG_TRANSLATIONS);
    }

    public static void setShowTagTranslations(boolean value) {
        KeyValueStore s = store;
        if (s != null) {
            s.putBoolean(KEY_SHOW_TAG_TRANSLATIONS, value);
        } else {
            showTagTranslations = value;
        }
    }

    public static int getThumbResolution() {
        KeyValueStore s = store;
        return s == null ? thumbResolution
                : s.getInt(KEY_THUMB_RESOLUTION, DEFAULT_THUMB_RESOLUTION);
    }

    public static void setThumbResolution(int value) {
        KeyValueStore s = store;
        if (s != null) {
            s.putInt(KEY_THUMB_RESOLUTION, value);
        } else {
            thumbResolution = value;
        }
    }

    public static int getGallerySite() {
        KeyValueStore s = store;
        return s == null ? gallerySite : s.getInt(KEY_GALLERY_SITE, DEFAULT_GALLERY_SITE);
    }

    public static void setGallerySite(int value) {
        KeyValueStore s = store;
        if (s != null) {
            s.putInt(KEY_GALLERY_SITE, value);
        } else {
            gallerySite = value;
        }
    }

    public static boolean isLogin() {
        return login;
    }

    public static void setLogin(boolean value) {
        login = value;
    }

    public static boolean getShowGalleryPages() {
        KeyValueStore s = store;
        return s == null ? showGalleryPages : s.getBoolean(KEY_SHOW_GALLERY_PAGES, false);
    }

    public static void setShowGalleryPages(boolean value) {
        KeyValueStore s = store;
        if (s != null) {
            s.putBoolean(KEY_SHOW_GALLERY_PAGES, value);
        } else {
            showGalleryPages = value;
        }
    }

    public static boolean getSaveParseErrorBody() {
        KeyValueStore s = store;
        return s == null ? saveParseErrorBody : s.getBoolean(KEY_SAVE_PARSE_ERROR_BODY, false);
    }

    public static void setSaveParseErrorBody(boolean value) {
        KeyValueStore s = store;
        if (s != null) {
            s.putBoolean(KEY_SAVE_PARSE_ERROR_BODY, value);
        } else {
            saveParseErrorBody = value;
        }
    }

    public static void setEventPaneListener(EventPaneListener listener) {
        eventPaneListener = listener;
    }

    public static void showEventPane(String html) {
        EventPaneListener listener = eventPaneListener;
        if (listener != null && html != null) {
            listener.onEventPane(html);
        }
    }

    public static void onParseError(Throwable t) {
        // 预留：桌面端可接日志/Sentry；当前不落盘。
    }

    public static boolean getDarkTheme() {
        KeyValueStore s = store;
        return s == null ? darkTheme : s.getBoolean(KEY_DARK_THEME, false);
    }

    public static void setDarkTheme(boolean value) {
        KeyValueStore s = store;
        if (s != null) {
            s.putBoolean(KEY_DARK_THEME, value);
        } else {
            darkTheme = value;
        }
    }

    public static boolean getDownloadOriginImage() {
        KeyValueStore s = store;
        return s == null ? downloadOriginImage : s.getBoolean(KEY_DOWNLOAD_ORIGIN_IMAGE, true);
    }

    public static void setDownloadOriginImage(boolean value) {
        KeyValueStore s = store;
        if (s != null) {
            s.putBoolean(KEY_DOWNLOAD_ORIGIN_IMAGE, value);
        } else {
            downloadOriginImage = value;
        }
    }

    /** 全局下载限速，单位字节/秒；0 表示不限速。 */
    public static long getDownloadSpeedLimit() {
        KeyValueStore s = store;
        return s == null ? downloadSpeedLimit : s.getLong(KEY_DOWNLOAD_SPEED_LIMIT, 0L);
    }

    public static void setDownloadSpeedLimit(long bytesPerSecond) {
        long value = Math.max(0L, bytesPerSecond);
        KeyValueStore s = store;
        if (s != null) {
            s.putLong(KEY_DOWNLOAD_SPEED_LIMIT, value);
        } else {
            downloadSpeedLimit = value;
        }
    }
}
