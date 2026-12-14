package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.Filter;

import java.util.List;

public interface FilterRepository {

    List<Filter> getAll();

    void upsert(Filter filter);

    void delete(long id);
}
