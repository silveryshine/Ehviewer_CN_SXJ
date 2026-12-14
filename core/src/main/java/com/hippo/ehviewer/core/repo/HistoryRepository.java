package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.HistoryInfo;

import java.util.List;

public interface HistoryRepository {

    List<HistoryInfo> getAll();

    void upsert(HistoryInfo info);

    void delete(long gid);

    void clear();
}
