package com.hippo.ehviewer.dao;

import com.hippo.ehviewer.client.data.GalleryInfo;

public class LocalFavoriteInfo extends GalleryInfo {

    public long time;

    public LocalFavoriteInfo() {
    }

    public LocalFavoriteInfo(long gid) {
        this.gid = gid;
    }
}
