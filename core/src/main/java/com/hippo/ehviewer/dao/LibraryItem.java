package com.hippo.ehviewer.dao;

import com.hippo.ehviewer.client.data.GalleryInfo;

/**
 * 本地库条目：与下载任务分离，长期存在。
 */
public class LibraryItem extends GalleryInfo implements Cloneable {

    public static final String SOURCE_DOWNLOAD = "download";
    public static final String SOURCE_ZIP = "zip";
    public static final String SOURCE_SEVEN_ZIP = "7z";

    /** 来源类型。 */
    public String sourceType = SOURCE_DOWNLOAD;

    /** 文件夹下载为目录名；归档为归档绝对路径。 */
    public String sourcePath;

    /** 下载目录名，Android 导出 DOWNLOAD_DIRNAME 用。 */
    public String downloadDirname;

    public String label;
    public String archiveUri;

    public long addedTime;
    public long lastReadTime;
    public int lastPage;
    public int total;
    public long sizeBytes = -1L;
    public int width;
    public int height;
    public int imageMode;
    /** User accepts damaged/missing pages for this local gallery. */
    public boolean ignoreDamagedPages;

    public LibraryItem() {
    }

    public LibraryItem(long gid) {
        this.gid = gid;
    }

    /** Shallow copy for publishing a change to scalar fields without mutating a displayed row. */
    public LibraryItem shallowCopy() {
        try {
            return (LibraryItem) super.clone();
        } catch (CloneNotSupportedException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
