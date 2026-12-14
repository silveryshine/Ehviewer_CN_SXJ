package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.BlackList;

import java.util.List;

public interface BlackListRepository {

    List<BlackList> getAll();

    boolean contains(String uploader);

    void add(BlackList item);

    void remove(long id);
}
