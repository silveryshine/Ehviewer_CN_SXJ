package com.hippo.ehviewer.dao;

import com.hippo.ehviewer.client.data.GalleryInfo;

/**
 * 下载记录（去 greenDAO 的 core 版本）。
 */
public class DownloadInfo extends GalleryInfo {

    public static final int STATE_INVALID = -1;
    public static final int STATE_NONE = 0;
    public static final int STATE_WAIT = 1;
    public static final int STATE_DOWNLOAD = 2;
    public static final int STATE_FINISH = 3;
    public static final int STATE_FAILED = 4;
    public static final int STATE_UPDATE = 5;
    public static final int GOTO_NEW = 6;
    public static final int STATE_PAUSED = 7;

    public static final int IMAGE_MODE_UNKNOWN = 0;
    public static final int IMAGE_MODE_NORMAL = 1;
    public static final int IMAGE_MODE_ORIGIN = 2;
    public static final int IMAGE_MODE_MIXED = 3;

    public int state;
    public int imageMode = IMAGE_MODE_UNKNOWN;
    /** Requested mode survives restart independently of the pages on disk. */
    public int requestedImageMode = IMAGE_MODE_UNKNOWN;
    public boolean replacePages;
    public int legacy;
    public long time;
    /** 最近一次完成下载的时间；0 表示未知（旧版本记录/未完成）。 */
    public long finishTime;
    public String label;
    public String archiveUri;
    public long speed;
    public long remaining;
    public int finished;
    public int downloaded;
    public int total;
    public long fileSize = -1;
    /** 等待队列中的顺序，越小越先下载。 */
    public int queueOrder;
    /** Mirrors LibraryItem.ignoreDamagedPages for the download page marker. */
    public boolean ignoreDamagedPages;

    public DownloadInfo() {
    }

    public DownloadInfo(long gid) {
        this.gid = gid;
    }
}
