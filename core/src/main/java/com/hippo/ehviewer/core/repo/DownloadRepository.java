package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.DownloadInfo;
import com.hippo.ehviewer.dao.DownloadLabel;

import java.util.List;
import java.util.Map;

public interface DownloadRepository {

    List<DownloadInfo> getAll();

    DownloadInfo get(long gid);

    void upsert(DownloadInfo info);

    void delete(long gid);

    List<DownloadLabel> getLabels();

    void upsertLabel(DownloadLabel label);

    void deleteLabel(String label);

    /** Atomically change the label definition and references in downloads and the library. */
    void replaceLabel(String oldLabel, String newLabel);

    String getDirname(long gid);

    Map<Long, String> getDirnames();

    void putDirname(long gid, String dirname);
}
