package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.EhUtils;
import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.core.repo.CoreRepositories;
import com.hippo.ehviewer.core.repo.Repositories;
import com.hippo.ehviewer.core.platform.Storage;
import com.hippo.ehviewer.core.platform.StorageRef;

import java.util.regex.Pattern;

/**
 * 画廊下载目录（core 版）：目录命名、图片文件查找、Storage 适配。
 * 只保留下载所需路径逻辑；Android 的阅读缓存/SAF 细节由适配器后续提供。
 */
public final class SpiderDen {

    private static final Pattern INVALID_FILENAME = Pattern.compile("[\\x00-\\x1f\\\\/:*?\"<>|]");
    private static final Pattern DEVICE_NAME = Pattern.compile(
            "(?i)^(?:CON|PRN|AUX|NUL|(?:COM|LPT)[1-9¹²³]) *(?:\\.|$)");

    // With dot，与 Android GalleryProvider2 保持一致
    public static final String[] SUPPORT_IMAGE_EXTENSIONS = {
            ".jpg", ".jpeg", ".png", ".gif", ".webp"
    };

    private final GalleryInfo mGalleryInfo;
    private final Storage mStorage;
    private StorageRef mDownloadDir;

    public SpiderDen(Storage storage, GalleryInfo galleryInfo) {
        mStorage = storage;
        mGalleryInfo = galleryInfo;
    }

    public static StorageRef getExistingGalleryDownloadDir(Storage storage, GalleryInfo info) {
        Repositories repos = CoreRepositories.get();
        if (repos == null) {
            return null;
        }
        String dirname = usableName(repos.downloads().getDirname(info.gid), storage, info.gid);
        return dirname == null ? null : storage.downloadDir().child(dirname);
    }

    public static StorageRef getGalleryDownloadDir(Storage storage, GalleryInfo info) {
        Repositories repos = CoreRepositories.get();
        String stored = repos == null ? null : repos.downloads().getDirname(info.gid);
        String dirname = usableName(stored, storage, info.gid);
        if (dirname == null) {
            dirname = sanitizeFilename(info.gid + "-" + EhUtils.getSuitableTitle(info), storage.galleryNameLimit());
        }
        if (repos != null && !dirname.equals(stored)) repos.downloads().putDirname(info.gid, dirname);
        StorageRef parent = storage.downloadDir();
        storage.ensureDirectory(parent);
        return parent.child(dirname);
    }

    // The old generator stored its name before Windows had accepted the path.
    // Keep legal legacy names even when they exceed today's conservative budget.
    private static String usableName(String name, Storage storage, long gid) {
        if (name != null && name.startsWith(gid + "-") && !name.contains("/") && !name.contains("\\")
                && (name.length() > 255 || name.endsWith(".") || name.endsWith(" ")
                || INVALID_FILENAME.matcher(name).find())) {
            return sanitizeFilename(name, storage.galleryNameLimit());
        }
        return name;
    }

    synchronized void stageIn(StorageRef directory) {
        mDownloadDir = directory;
    }

    public synchronized boolean prepareDownloadStorage() {
        if (mDownloadDir == null) {
            mDownloadDir = getGalleryDownloadDir(mStorage, mGalleryInfo);
        }
        return mDownloadDir != null && mStorage.ensureDirectory(mDownloadDir);
    }

    public synchronized StorageRef getDownloadDir() {
        if (mDownloadDir == null) {
            mDownloadDir = getGalleryDownloadDir(mStorage, mGalleryInfo);
        }
        return mDownloadDir;
    }

    public static String generateImageFilename(int index, String extension) {
        return String.format(java.util.Locale.US, "%08d%s", index + 1, extension);
    }

    public static StorageRef findImageFile(StorageRef dir, int index) {
        for (String extension : SUPPORT_IMAGE_EXTENSIONS) {
            StorageRef file = dir.child(generateImageFilename(index, extension));
            if (file.exists() && file.isCompleteImage()) {
                return file;
            }
        }
        return null;
    }

    public boolean contain(int index) {
        StorageRef dir = getDownloadDir();
        return dir != null && findImageFile(dir, index) != null;
    }

    public boolean isReady() {
        StorageRef dir = getDownloadDir();
        return dir != null && dir.isDirectory();
    }

    public static String fixExtension(String extension) {
        if (extension == null || extension.isEmpty()) {
            return SUPPORT_IMAGE_EXTENSIONS[0];
        }
        for (String supported : SUPPORT_IMAGE_EXTENSIONS) {
            if (supported.equalsIgnoreCase(extension)) {
                return supported;
            }
        }
        return SUPPORT_IMAGE_EXTENSIONS[0];
    }

    public static String sanitizeFilename(String name) {
        return sanitizeFilename(name, 120);
    }

    private static String sanitizeFilename(String name, int limit) {
        if (name == null) return "unknown";
        String sanitized = INVALID_FILENAME.matcher(name).replaceAll("_").trim();
        if (DEVICE_NAME.matcher(sanitized).find()) sanitized = "_" + sanitized;
        // Also respect a 255-byte component on UTF-8 volumes shared with Android.
        int end = 0;
        int bytes = 0;
        while (end < sanitized.length()) {
            int cp = sanitized.codePointAt(end);
            int next = end + Character.charCount(cp);
            bytes += cp < 128 ? 1 : cp < 2048 ? 2 : cp < 65536 ? 3 : 4;
            if (next > limit || bytes > 255) break;
            end = next;
        }
        while (end > 0 && (sanitized.charAt(end - 1) == '.' || sanitized.charAt(end - 1) == ' ')) end--;
        String result = sanitized.substring(0, end);
        return result.replace("_", "").isBlank() ? "unknown" : result;
    }
}
