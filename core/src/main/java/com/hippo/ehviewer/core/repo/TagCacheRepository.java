package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.GalleryTags;

public interface TagCacheRepository {

    GalleryTags get(long gid);

    void put(GalleryTags tags);

    void delete(long gid);
}
