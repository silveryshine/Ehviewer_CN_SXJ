package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.GalleryTags;

import java.util.List;

public interface TagCacheRepository {

    List<GalleryTags> getAll();

    GalleryTags get(long gid);

    void put(GalleryTags tags);

    void delete(long gid);
}
