package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.DownloadInfo;
import com.hippo.ehviewer.dao.DownloadLabel;

import java.util.List;

public interface DownloadRepository {

    List<DownloadInfo> getAll();

    DownloadInfo get(long gid);

    void upsert(DownloadInfo info);

    void delete(long gid);

    List<DownloadLabel> getLabels();

    void upsertLabel(DownloadLabel label);

    void deleteLabel(String label);

    String getDirname(long gid);

    void putDirname(long gid, String dirname);
}
