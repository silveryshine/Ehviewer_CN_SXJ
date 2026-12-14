package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.LocalFavoriteInfo;

import java.util.List;

public interface FavoriteRepository {

    List<LocalFavoriteInfo> getAll();

    boolean contains(long gid);

    void add(LocalFavoriteInfo info);

    void remove(long gid);

    void clear();
}
