package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.EhUtils;
import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.core.repo.CoreRepositories;
import com.hippo.ehviewer.core.repo.Repositories;
import com.hippo.ehviewer.core.platform.Storage;
import com.hippo.ehviewer.core.platform.StorageRef;
import com.hippo.ehviewer.dao.LibraryItem;

import java.util.regex.Pattern;

/**
 * 画廊下载目录（core 版）：目录命名、图片文件查找、Storage 适配。
 * 只保留下载所需路径逻辑；Android 的阅读缓存/SAF 细节由适配器后续提供。
 */
public final class SpiderDen {

    private static final Pattern INVALID_FILENAME = Pattern.compile("[\\x00-\\x1f\\\\/:*?\"<>|]");
    private static final Pattern DEVICE_NAME = Pattern.compile(
            "(?i)^(?:CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|CLOCK\\$|(?:COM|LPT)[1-9¹²³]) *(?:\\.|$)");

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
        String name = resolveName(repos, info);
        return name == null ? null : checkedDirectory(storage, repos, info.gid, name);
    }

    public static StorageRef getGalleryDownloadDir(Storage storage, GalleryInfo info) {
        Repositories repos = CoreRepositories.get();
        String dirname = resolveName(repos, info);
        if (dirname == null) {
            dirname = sanitizeFilename(info.gid + "-" + EhUtils.getSuitableTitle(info), storage.galleryNameLimit());
        }
        StorageRef directory = checkedDirectory(storage, repos, info.gid, dirname);
        if (repos != null && !dirname.equals(repos.downloads().getDirname(info.gid))) {
            repos.downloads().putDirname(info.gid, dirname);
        }
        return directory;
    }

    public static boolean isValidDirectoryName(String name) {
        return name != null && !name.isBlank() && name.length() <= 255
                && !name.endsWith(".") && !name.endsWith(" ")
                && !INVALID_FILENAME.matcher(name).find() && !DEVICE_NAME.matcher(name).find();
    }

    private static String resolveName(Repositories repos, GalleryInfo info) {
        String fallback = null;
        if (info instanceof LibraryItem item && LibraryItem.SOURCE_DOWNLOAD.equals(item.sourceType)) {
            if (item.downloadDirname != null && item.sourcePath != null
                    && !item.downloadDirname.equalsIgnoreCase(item.sourcePath)) {
                throw new IllegalStateException("画廊目录记录不一致：" + info.gid);
            }
            fallback = item.downloadDirname != null ? item.downloadDirname : item.sourcePath;
        }
        return repos == null ? fallback : repos.downloads().resolveDirname(info.gid, fallback);
    }

    private static StorageRef checkedDirectory(Storage storage, Repositories repos, long gid, String name) {
        if (!isValidDirectoryName(name)) throw new IllegalStateException("无效的画廊目录：" + name);
        return storage.galleryDir(name, () -> {
            if (repos != null && !name.equalsIgnoreCase(repos.downloads().resolveDirname(gid, name))) {
                throw new IllegalStateException("画廊目录已变更：" + gid);
            }
        });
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
        if (dir == null) throw new IllegalStateException("画廊目录不可用");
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
