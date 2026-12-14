package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.BookmarkInfo;

import java.util.List;

public interface BookmarkRepository {

    List<BookmarkInfo> getAll();

    void upsert(BookmarkInfo info);

    void delete(long gid, int page);
}
