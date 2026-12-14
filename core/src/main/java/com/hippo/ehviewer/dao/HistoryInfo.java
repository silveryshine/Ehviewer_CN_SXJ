package com.hippo.ehviewer.dao;

import com.hippo.ehviewer.client.data.GalleryInfo;

public class HistoryInfo extends GalleryInfo {

    public int mode;
    public long time;

    public HistoryInfo() {
    }

    public HistoryInfo(long gid) {
        this.gid = gid;
    }
}
