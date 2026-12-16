package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.LibraryItem;

import java.util.List;

public interface LibraryRepository {

    List<LibraryItem> getAll();

    LibraryItem get(long gid);

    void upsert(LibraryItem item);

    void delete(long gid);

    void clear();

    void updateProgress(long gid, int page, long time);
}
